package com.techmap.aiservice.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Local record of one credit debit so a failed task can be refunded exactly once, even after a restart or while
 * payment-service is down. The reference id is the idempotency key shared with payment-service.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "ai_credit_charges")
@CompoundIndex(name = "status_next_refund_idx", def = "{'status': 1, 'nextRefundAt': 1}")
public class AiCreditCharge {
    public enum Status {
        /** Written before calling payment so an unanswered debit can still be found and refunded. */
        CHARGING,
        CHARGED,
        /** The task delivered its result; the debit stands. */
        SETTLED,
        /** The task failed (or the debit outcome is unknown); the refund still has to reach payment-service. */
        REFUND_PENDING,
        REFUNDED
    }

    @Id
    private String id;

    @Indexed(unique = true)
    private String referenceId;

    @Indexed
    private String userId;

    private String operation;
    private long amount;
    private Status status;
    private int refundAttempts;
    private Instant nextRefundAt;
    private Instant createdAt;
    private Instant updatedAt;
}
