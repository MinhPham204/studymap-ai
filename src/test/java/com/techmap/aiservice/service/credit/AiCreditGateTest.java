package com.techmap.aiservice.service.credit;

import com.techmap.aiservice.entity.AiCreditCharge;
import com.techmap.aiservice.entity.AiCreditCharge.Status;
import com.techmap.aiservice.exception.AppException;
import com.techmap.aiservice.exception.ErrorCode;
import com.techmap.aiservice.repository.AiCreditChargeRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AiCreditGateTest {
    @Mock AiCreditChargeRepository repository;
    @Mock MongoTemplate mongo;
    @Mock PaymentCreditClient payment;
    private final AiCreditProperties properties = new AiCreditProperties();
    private AiCreditGate gate;

    @BeforeEach
    void setup() {
        gate = new AiCreditGate(repository, mongo, payment, properties);
        var jwt = new Jwt("token", Instant.now(), Instant.now().plusSeconds(60), Map.of("alg", "none"),
                Map.of("sub", "user-1"));
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of()));
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void debitsBeforeTheTaskRunsAndSettlesWhenItSucceeds() {
        var result = gate.run(AiCreditOperation.NODE_GENERATE, 1, () -> "content");

        assertThat(result).isEqualTo("content");
        InOrder order = inOrder(repository, payment, mongo);
        order.verify(repository).insert(any(AiCreditCharge.class));
        order.verify(payment).consume(eq("user-1"), eq("AI_GENERATION"), eq(2L), startsWith("ai:node-generate:"), anyString());
        assertThat(updates()).anyMatch(u -> u.contains("CHARGED")).anyMatch(u -> u.contains("SETTLED"));
        verify(payment, never()).refund(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void doesNotRunTheTaskWhenCreditIsInsufficient() {
        doThrow(new PaymentCreditException(PaymentCreditException.Kind.INSUFFICIENT, "no", null))
                .when(payment).consume(anyString(), anyString(), anyLong(), anyString(), anyString());
        var ran = new AtomicBoolean();

        assertThatThrownBy(() -> gate.run(AiCreditOperation.NODE_GENERATE, 1, () -> ran.getAndSet(true)))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.AI_INSUFFICIENT_CREDITS));
        assertThat(ran).isFalse();
        verify(mongo).remove(any(Query.class), eq(AiCreditCharge.class));
    }

    @Test
    void refusesTheTaskWhenPaymentIsDownAndKeepsTheDebitForResolution() {
        doThrow(new PaymentCreditException(PaymentCreditException.Kind.AMBIGUOUS, "down", null))
                .when(payment).consume(anyString(), anyString(), anyLong(), anyString(), anyString());
        var ran = new AtomicBoolean();

        assertThatThrownBy(() -> gate.run(AiCreditOperation.NODE_SUMMARY, 1, () -> ran.getAndSet(true)))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.AI_CREDIT_UNAVAILABLE));
        assertThat(ran).isFalse();
        assertThat(updates()).anyMatch(u -> u.contains("REFUND_PENDING"));
        verify(mongo, never()).remove(any(Query.class), eq(AiCreditCharge.class));
    }

    @Test
    void aRejectedDebitFailsClosedWithoutKeepingARecord() {
        doThrow(new PaymentCreditException(PaymentCreditException.Kind.REJECTED, "bad key", null))
                .when(payment).consume(anyString(), anyString(), anyLong(), anyString(), anyString());

        assertThatThrownBy(() -> gate.run(AiCreditOperation.NODE_SUMMARY, 1, () -> "x"))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.AI_CREDIT_UNAVAILABLE));
        verify(mongo).remove(any(Query.class), eq(AiCreditCharge.class));
    }

    @Test
    void refundsTheDebitWhenTheTaskFails() {
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(AiCreditCharge.class))).thenAnswer(call -> claimed(Status.REFUND_PENDING));
        when(payment.refund(eq("user-1"), anyString(), anyString(), anyString())).thenReturn(true);

        assertThatThrownBy(() -> gate.run(AiCreditOperation.NODE_GENERATE, 1,
                () -> { throw new IllegalStateException("LLM down"); }))
                .isInstanceOf(IllegalStateException.class).hasMessage("LLM down");

        ArgumentCaptor<String> original = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> refundKey = ArgumentCaptor.forClass(String.class);
        verify(payment).refund(eq("user-1"), original.capture(), refundKey.capture(), anyString());
        assertThat(refundKey.getValue()).isEqualTo("refund:" + original.getValue());
        assertThat(updates()).anyMatch(u -> u.contains("REFUNDED"));
    }

    @Test
    void refundsOnlyOnceWhenCalledAgain() {
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(AiCreditCharge.class))).thenReturn(claimed(Status.REFUND_PENDING), (AiCreditCharge) null);
        when(payment.refund(anyString(), anyString(), anyString(), anyString())).thenReturn(true);

        gate.refund("ai:job:1");
        gate.refund("ai:job:1");

        verify(payment, times(1)).refund(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void keepsTheRefundPendingWithBackoffWhenPaymentCannotAcceptItYet() {
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(AiCreditCharge.class))).thenAnswer(call -> claimed(Status.REFUND_PENDING));
        when(payment.refund(anyString(), anyString(), anyString(), anyString())).thenReturn(false);

        gate.refund("ai:job:1");

        assertThat(updates()).anyMatch(u -> u.contains("refundAttempts") && u.contains("nextRefundAt"))
                .noneMatch(u -> u.contains("REFUNDED"));
    }

    @Test
    void theScheduledRetryReusesTheSameRefundKeyUntilItSucceeds() {
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(AiCreditCharge.class))).thenReturn(claimed(Status.REFUND_PENDING), (AiCreditCharge) null);
        when(payment.refund(anyString(), anyString(), anyString(), anyString())).thenReturn(true);

        gate.retryPendingRefunds();

        verify(payment).refund("user-1", "ai:job:1", "refund:ai:job:1", "AI task failed: node-generate");
        assertThat(updates()).anyMatch(u -> u.contains("REFUNDED"));
    }

    @Test
    void aReusedKeyIsRefusedInsteadOfBecomingAFreeRun() {
        doThrow(new DuplicateKeyException("dup")).when(repository).insert(any(AiCreditCharge.class));

        assertThatThrownBy(() -> gate.run(AiCreditOperation.NODE_GENERATE, 1, () -> "x"))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.AI_CREDIT_CONFLICT));
        verify(payment, never()).consume(anyString(), anyString(), anyLong(), anyString(), anyString());
    }

    @Test
    void theIdempotencyKeyHeaderMakesTheReferenceStable() {
        var request = new MockHttpServletRequest();
        request.addHeader("Idempotency-Key", "abc-123");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        assertThat(gate.newReference(AiCreditOperation.KNOWLEDGE_CHECK, "user-1"))
                .isEqualTo("ai:knowledge-check:user-1:abc-123");
    }

    @Test
    void anInvalidIdempotencyKeyIsIgnored() {
        var request = new MockHttpServletRequest();
        request.addHeader("Idempotency-Key", "bad key with spaces");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        assertThat(gate.newReference(AiCreditOperation.KNOWLEDGE_CHECK, "user-1"))
                .startsWith("ai:knowledge-check:").doesNotContain("bad key");
    }

    @Test
    void rejectsARequestWithoutAUserBeforeCallingPayment() {
        SecurityContextHolder.clearContext();

        assertThatThrownBy(() -> gate.run(AiCreditOperation.NODE_GENERATE, 1, () -> "x"))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.ACCESS_DENIED));
        verifyNoInteractions(payment, repository);
    }

    @Test
    void doesNothingWhenMeteringIsOffOrTheTaskIsFree() {
        properties.setEnabled(false);
        assertThat(gate.run(AiCreditOperation.NODE_GENERATE, 1, () -> "x")).isEqualTo("x");

        properties.setEnabled(true);
        properties.getCost().setNodeSummary(0);
        assertThat(gate.charge("user-1", AiCreditOperation.NODE_SUMMARY, 1, "ai:free").charged()).isFalse();

        verifyNoInteractions(payment, repository);
    }

    @Test
    void knowledgeCheckCostCanFollowTheNumberOfItems() {
        properties.getCost().setKnowledgeCheck(3);
        properties.getCost().setKnowledgeCheckPerItem(1);

        assertThat(gate.cost(AiCreditOperation.KNOWLEDGE_CHECK, 5)).isEqualTo(8);
        assertThat(gate.cost(AiCreditOperation.NODE_GENERATE, 5)).isEqualTo(2);
    }

    @Test
    void abandoningAStaleDebitRefundsItOnlyIfItIsStillOpen() {
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(AiCreditCharge.class))).thenReturn(claimed(Status.REFUND_PENDING), (AiCreditCharge) null);
        when(payment.refund(anyString(), anyString(), anyString(), anyString())).thenReturn(true);
        Instant before = Instant.now().minusSeconds(900);

        gate.abandon("ai:job:1", before);
        gate.abandon("ai:job:1", before);

        var query = ArgumentCaptor.forClass(Query.class);
        verify(mongo, times(2)).findAndModify(query.capture(), any(Update.class), any(FindAndModifyOptions.class),
                eq(AiCreditCharge.class));
        // The claim itself re-checks status and age, so a task that just moved on is not refunded.
        assertThat(query.getValue().getQueryObject().toString()).contains("CHARGING", "CHARGED", "updatedAt");
        verify(payment, times(1)).refund(anyString(), anyString(), anyString(), anyString());
    }

    private AiCreditCharge claimed(Status status) {
        return AiCreditCharge.builder().referenceId("ai:job:1").userId("user-1").operation("node-generate")
                .amount(2).status(status).build();
    }

    private List<String> updates() {
        ArgumentCaptor<Update> captor = ArgumentCaptor.forClass(Update.class);
        verify(mongo, atLeast(0)).updateFirst(any(Query.class), captor.capture(), eq(AiCreditCharge.class));
        return captor.getAllValues().stream().map(update -> update.getUpdateObject().toString()).toList();
    }
}
