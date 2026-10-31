package com.techmap.aiservice.messaging;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class EmbeddingRetryPolicyTest {
    private final EmbeddingRetryPolicy policy = new EmbeddingRetryPolicy(4, Duration.ofSeconds(2), Duration.ofMinutes(1));
    private final Instant now = Instant.parse("2026-01-01T00:00:00Z");
    @Test void exponentialBackoffAndBoundedAttemptsUseVirtualTime() {
        assertThat(policy.decide(1, null, null, now).delay()).isEqualTo(Duration.ofSeconds(2));
        assertThat(policy.decide(2, 503, null, now).delay()).isEqualTo(Duration.ofSeconds(4));
        assertThat(policy.decide(3, 500, null, now).delay()).isEqualTo(Duration.ofSeconds(8));
        assertThat(policy.decide(4, 429, null, now).retry()).isFalse();
    }
    @Test void honorsRetryAfterAndDoesNotRetryPermanentFailures() {
        assertThat(policy.decide(1, 429, "30", now).delay()).isEqualTo(Duration.ofSeconds(30));
        assertThat(policy.decide(1, 429, "Thu, 1 Jan 2026 00:00:20 GMT", now).delay()).isEqualTo(Duration.ofSeconds(20));
        assertThat(policy.decide(1, 429, "120", now).code()).isEqualTo("RETRY_AFTER_TOO_LONG");
        assertThat(policy.decide(1, 403, null, now).retry()).isFalse();
        assertThat(policy.decide(1, 400, null, now).retry()).isFalse();
    }
}
