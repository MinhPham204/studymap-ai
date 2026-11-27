package com.techmap.aiservice.service.credit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.util.Map;

/** Service-to-service calls to payment-service credit endpoints, authenticated with the internal API key only. */
@Component
public class PaymentCreditClient {
    private static final Logger log = LoggerFactory.getLogger(PaymentCreditClient.class);
    private static final String CONSUME = "/api/v1/internal/credits/consume";
    private static final String REFUND = "/api/v1/internal/credits/refund";
    /** payment-service error codes that make a refund final. */
    private static final int NOTHING_TO_REFUND = 7004;
    private static final int ALREADY_REFUNDED = 7002;

    private final com.fasterxml.jackson.databind.ObjectMapper json = new com.fasterxml.jackson.databind.ObjectMapper();
    private final RestTemplate rest;
    private final String base;
    private final String key;

    @Autowired
    public PaymentCreditClient(RestTemplateBuilder builder,
            @Value("${app.payment-service.url:http://localhost:8087/payment}") String base,
            @Value("${app.payment-service.internal-api-key:}") String key) {
        this(builder.connectTimeout(Duration.ofSeconds(2)).readTimeout(Duration.ofSeconds(5)).build(), base, key);
    }

    public PaymentCreditClient(RestTemplate rest, String base, String key) {
        this.rest = rest;
        this.base = base.replaceAll("/+$", "");
        this.key = key == null ? "" : key;
    }

    /** Debits amount; returns normally only when payment-service confirmed the debit. */
    public void consume(String userId, String featureType, long amount, String referenceId, String description) {
        if (key.isBlank()) throw new PaymentCreditException(PaymentCreditException.Kind.REJECTED,
                "payment-service internal key is not configured", null);
        try {
            rest.exchange(base + CONSUME, HttpMethod.POST, entity(Map.of("userId", userId, "featureType", featureType,
                    "amount", amount, "referenceId", referenceId, "description", description)), Map.class);
        } catch (RestClientResponseException failure) {
            int status = failure.getStatusCode().value();
            if (status == 402) throw new PaymentCreditException(PaymentCreditException.Kind.INSUFFICIENT, "insufficient credits", failure);
            if (status == 409) throw new PaymentCreditException(PaymentCreditException.Kind.CONFLICT, "reference conflict", failure);
            // 5xx can happen after the debit committed; any other 4xx means payment refused before debiting.
            throw new PaymentCreditException(status >= 500 ? PaymentCreditException.Kind.AMBIGUOUS
                    : PaymentCreditException.Kind.REJECTED, "payment-service answered " + status, failure);
        } catch (RestClientException failure) {
            throw new PaymentCreditException(PaymentCreditException.Kind.AMBIGUOUS, "payment-service unreachable", failure);
        }
    }

    /**
     * Returns true when the refund reached a final state (done, nothing to refund, or already refunded) and false when
     * it must be retried later.
     */
    public boolean refund(String userId, String originalReferenceId, String refundReferenceId, String reason) {
        if (key.isBlank()) return false;
        try {
            rest.exchange(base + REFUND, HttpMethod.POST, entity(Map.of("userId", userId,
                    "originalReferenceId", originalReferenceId, "refundReferenceId", refundReferenceId,
                    "reason", reason)), Map.class);
            return true;
        } catch (RestClientResponseException failure) {
            int status = failure.getStatusCode().value();
            // Only payment-service's own answers are final. A bare 404 or 409 (wrong URL, an older payment-service
            // without this endpoint, a key conflict) must keep the refund pending or the credit would be lost.
            int code = errorCode(failure);
            if ((status == 404 && code == NOTHING_TO_REFUND) || (status == 409 && code == ALREADY_REFUNDED)) return true;
            log.warn("Credit refund {} not accepted yet: payment-service answered {} code {}", refundReferenceId, status, code);
            return false;
        } catch (RestClientException failure) {
            log.warn("Credit refund {} not accepted yet: payment-service unreachable", refundReferenceId);
            return false;
        }
    }

    private int errorCode(RestClientResponseException failure) {
        try {
            return json.readTree(failure.getResponseBodyAsByteArray()).path("code").asInt(-1);
        } catch (java.io.IOException | RuntimeException unreadable) {
            return -1;
        }
    }

    private HttpEntity<Map<String, Object>> entity(Map<String, Object> body) {
        var headers = new HttpHeaders();
        headers.set("X-Internal-Api-Key", key);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(body, headers);
    }
}
