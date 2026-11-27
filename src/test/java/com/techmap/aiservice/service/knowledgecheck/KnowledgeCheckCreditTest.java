package com.techmap.aiservice.service.knowledgecheck;

import static com.techmap.aiservice.service.knowledgecheck.KnowledgeCheckContent.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.aiservice.entity.AiCreditCharge;
import com.techmap.aiservice.exception.AppException;
import com.techmap.aiservice.exception.ErrorCode;
import com.techmap.aiservice.repository.AiCreditChargeRepository;
import com.techmap.aiservice.service.AIChatExecutor;
import com.techmap.aiservice.service.credit.AiCreditGate;
import com.techmap.aiservice.service.credit.AiCreditProperties;
import com.techmap.aiservice.service.credit.PaymentCreditClient;
import com.techmap.aiservice.service.credit.PaymentCreditException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** The internal knowledge-check endpoint bills the forwarded teacher before the provider call. */
class KnowledgeCheckCreditTest {
    private final AIChatExecutor executor = mock(AIChatExecutor.class);
    private final AiCreditChargeRepository repository = mock(AiCreditChargeRepository.class);
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final PaymentCreditClient payment = mock(PaymentCreditClient.class);
    private final AiCreditProperties properties = new AiCreditProperties();
    private final Request request = new Request(new Source("roadmap", "node", "r1", "Lesson"),
            Set.of(Type.SHORT_ANSWER), Difficulty.EASY);
    private KnowledgeCheckInternalController controller;

    @BeforeEach void setup() {
        var jwt = new Jwt("token", Instant.now(), Instant.now().plusSeconds(60), Map.of("alg", "none"),
                Map.of("sub", "teacher-1"));
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of()));
        controller = new KnowledgeCheckInternalController(executor, new ObjectMapper(), "test-only-key",
                new AiCreditGate(repository, mongo, payment, properties));
    }

    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }

    @Test void successfulGenerationIsDebitedBeforeTheProviderAndKept() {
        when(executor.executeForEntity(anyString(), anyString(), eq(Payload.class)))
                .thenReturn(new Payload(List.of(new Item(Type.SHORT_ANSWER, "Q", "A", "Why", List.of()))));

        var response = controller.generate("test-only-key", request);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        var order = inOrder(payment, executor);
        order.verify(payment).consume(eq("teacher-1"), eq("QUIZ"), eq(3L), startsWith("ai:knowledge-check:"), anyString());
        order.verify(executor).executeForEntity(anyString(), anyString(), eq(Payload.class));
        verify(payment, never()).refund(anyString(), anyString(), anyString(), anyString());
    }

    @Test void priceCanFollowTheNumberOfRequestedItems() {
        properties.getCost().setKnowledgeCheck(1);
        properties.getCost().setKnowledgeCheckPerItem(2);
        var five = new Request(request.source(), Set.of(Type.SHORT_ANSWER, Type.FLASHCARD), Difficulty.EASY,
                Map.of(Type.SHORT_ANSWER, 3, Type.FLASHCARD, 2));
        when(executor.executeForEntity(anyString(), anyString(), eq(Payload.class))).thenReturn(new Payload(List.of(
                new Item(Type.SHORT_ANSWER, "Q1", "A", "W", List.of()), new Item(Type.SHORT_ANSWER, "Q2", "A", "W", List.of()),
                new Item(Type.SHORT_ANSWER, "Q3", "A", "W", List.of()), new Item(Type.FLASHCARD, "F1", "B", "W", List.of()),
                new Item(Type.FLASHCARD, "F2", "B", "W", List.of()))));

        controller.generate("test-only-key", five);

        verify(payment).consume(eq("teacher-1"), eq("QUIZ"), eq(11L), anyString(), anyString());
    }

    @Test void providerFailureReturnsTheCredit() {
        when(executor.executeForEntity(anyString(), anyString(), eq(Payload.class)))
                .thenThrow(new RuntimeException("timeout"));
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(AiCreditCharge.class))).thenAnswer(call -> AiCreditCharge.builder().referenceId("ref")
                .userId("teacher-1").operation("knowledge-check").amount(3).build());
        when(payment.refund(anyString(), anyString(), anyString(), anyString())).thenReturn(true);

        assertThatThrownBy(() -> controller.generate("test-only-key", request)).isInstanceOf(RuntimeException.class);

        verify(payment).refund(eq("teacher-1"), anyString(), anyString(), anyString());
    }

    @Test void invalidOutputFromTheProviderAlsoReturnsTheCredit() {
        when(executor.executeForEntity(anyString(), anyString(), eq(Payload.class)))
                .thenReturn(new Payload(List.of()));
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(AiCreditCharge.class))).thenAnswer(call -> AiCreditCharge.builder().referenceId("ref")
                .userId("teacher-1").operation("knowledge-check").amount(3).build());
        when(payment.refund(anyString(), anyString(), anyString(), anyString())).thenReturn(true);

        assertThatThrownBy(() -> controller.generate("test-only-key", request))
                .isInstanceOf(KnowledgeCheckContent.GenerationException.class);

        verify(payment).refund(eq("teacher-1"), anyString(), anyString(), anyString());
    }

    @Test void withoutCreditTheProviderIsNeverCalled() {
        doThrow(new PaymentCreditException(PaymentCreditException.Kind.INSUFFICIENT, "no", null))
                .when(payment).consume(anyString(), anyString(), anyLong(), anyString(), anyString());

        assertThatThrownBy(() -> controller.generate("test-only-key", request)).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.AI_INSUFFICIENT_CREDITS));

        verifyNoInteractions(executor);
    }

    @Test void aMalformedRequestIsRejectedBeforeAnyCharge() {
        var tooMany = new Request(request.source(), Set.of(Type.SHORT_ANSWER), Difficulty.EASY,
                Map.of(Type.SHORT_ANSWER, 11));

        assertThatThrownBy(() -> controller.generate("test-only-key", tooMany))
                .isInstanceOf(KnowledgeCheckContent.GenerationException.class);

        verifyNoInteractions(payment, executor);
    }

    @Test void aWrongServiceKeyNeverTouchesCredit() {
        assertThat(controller.generate("wrong", request).getStatusCode().value()).isEqualTo(403);

        verifyNoInteractions(payment, executor);
    }
}
