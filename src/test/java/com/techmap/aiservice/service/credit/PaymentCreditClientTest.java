package com.techmap.aiservice.service.credit;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class PaymentCreditClientTest {
    private static final String CONSUME = "http://payment/payment/api/v1/internal/credits/consume";
    private static final String REFUND = "http://payment/payment/api/v1/internal/credits/refund";

    private final RestTemplate rest = new RestTemplate();
    private final MockRestServiceServer server = MockRestServiceServer.createServer(rest);
    private final PaymentCreditClient client = new PaymentCreditClient(rest, "http://payment/payment/", "test-key");

    @Test
    void consumeSendsTheDebitWithTheInternalKey() {
        server.expect(requestTo(CONSUME)).andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Internal-Api-Key", "test-key"))
                .andExpect(jsonPath("$.userId").value("user-1"))
                .andExpect(jsonPath("$.featureType").value("AI_GENERATION"))
                .andExpect(jsonPath("$.amount").value(5))
                .andExpect(jsonPath("$.referenceId").value("ai:ref-1"))
                .andRespond(withSuccess("{\"code\":1000,\"data\":{\"newBalance\":95,\"transactionId\":\"t\"}}",
                        MediaType.APPLICATION_JSON));

        client.consume("user-1", "AI_GENERATION", 5, "ai:ref-1", "AI test");

        server.verify();
    }

    @Test
    void consumeMapsEveryFailureToAKindThatSaysWhetherCreditMayHaveMoved() {
        assertKind(HttpStatus.PAYMENT_REQUIRED, PaymentCreditException.Kind.INSUFFICIENT);
        assertKind(HttpStatus.CONFLICT, PaymentCreditException.Kind.CONFLICT);
        assertKind(HttpStatus.BAD_REQUEST, PaymentCreditException.Kind.REJECTED);
        assertKind(HttpStatus.UNAUTHORIZED, PaymentCreditException.Kind.REJECTED);
        assertKind(HttpStatus.INTERNAL_SERVER_ERROR, PaymentCreditException.Kind.AMBIGUOUS);
        assertKind(HttpStatus.SERVICE_UNAVAILABLE, PaymentCreditException.Kind.AMBIGUOUS);
    }

    @Test
    void anUnreachableServiceIsAmbiguousBecauseTheDebitMayHaveCommitted() {
        server.expect(requestTo(CONSUME)).andRespond(request -> { throw new IOException("timeout"); });

        assertThatThrownBy(() -> client.consume("user-1", "QUIZ", 3, "ai:ref-2", "AI test"))
                .isInstanceOfSatisfying(PaymentCreditException.class,
                        e -> assertThat(e.kind()).isEqualTo(PaymentCreditException.Kind.AMBIGUOUS));
    }

    @Test
    void consumeWithoutAConfiguredKeyIsRejectedBeforeAnyCall() {
        var unconfigured = new PaymentCreditClient(rest, "http://payment/payment", "");

        assertThatThrownBy(() -> unconfigured.consume("user-1", "QUIZ", 3, "ai:ref-3", "AI test"))
                .isInstanceOfSatisfying(PaymentCreditException.class,
                        e -> assertThat(e.kind()).isEqualTo(PaymentCreditException.Kind.REJECTED));
        server.verify();
    }

    @Test
    void refundIsFinalOnSuccessNotFoundAndAlreadyRefunded() {
        server.expect(requestTo(REFUND)).andExpect(header("X-Internal-Api-Key", "test-key"))
                .andExpect(jsonPath("$.originalReferenceId").value("ai:ref-1"))
                .andExpect(jsonPath("$.refundReferenceId").value("refund:ai:ref-1"))
                .andRespond(withSuccess("{\"code\":1000}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(REFUND)).andRespond(withStatus(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_JSON).body("{\"code\":7004}"));
        server.expect(requestTo(REFUND)).andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_JSON).body("{\"code\":7002}"));

        assertThat(client.refund("user-1", "ai:ref-1", "refund:ai:ref-1", "failed")).isTrue();
        assertThat(client.refund("user-1", "ai:ref-2", "refund:ai:ref-2", "failed")).isTrue();
        assertThat(client.refund("user-1", "ai:ref-3", "refund:ai:ref-3", "failed")).isTrue();
        server.verify();
    }

    @Test
    void aNotFoundOrConflictThatIsNotPaymentsOwnAnswerKeepsTheRefundPending() {
        // An older payment-service or a wrong base URL answers 404 without the ledger error code.
        server.expect(requestTo(REFUND)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo(REFUND)).andRespond(withStatus(HttpStatus.NOT_FOUND)
                .contentType(MediaType.TEXT_HTML).body("<html>Not Found</html>"));
        server.expect(requestTo(REFUND)).andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_JSON).body("{\"code\":7003}"));
        server.expect(requestTo(REFUND)).andRespond(withStatus(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_JSON).body("{\"code\":7002}"));

        for (String reference : new String[]{"a", "b", "c", "d"}) {
            assertThat(client.refund("user-1", reference, "refund:" + reference, "failed")).as(reference).isFalse();
        }
        server.verify();
    }

    @Test
    void refundMustBeRetriedOnServerErrorsAuthErrorsAndNetworkFailures() {
        server.expect(requestTo(REFUND)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(requestTo(REFUND)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        server.expect(requestTo(REFUND)).andRespond(request -> { throw new IOException("down"); });

        assertThat(client.refund("user-1", "a", "refund:a", "failed")).isFalse();
        assertThat(client.refund("user-1", "b", "refund:b", "failed")).isFalse();
        assertThat(client.refund("user-1", "c", "refund:c", "failed")).isFalse();
    }

    private void assertKind(HttpStatus status, PaymentCreditException.Kind expected) {
        server.reset();
        server.expect(requestTo(CONSUME)).andRespond(withStatus(status));
        assertThatThrownBy(() -> client.consume("user-1", "AI_GENERATION", 5, "ai:ref", "AI test"))
                .isInstanceOfSatisfying(PaymentCreditException.class, e -> assertThat(e.kind()).isEqualTo(expected));
    }
}
