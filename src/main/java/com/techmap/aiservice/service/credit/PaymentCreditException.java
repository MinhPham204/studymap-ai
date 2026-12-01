package com.techmap.aiservice.service.credit;

/** Outcome of a consume call that did not succeed. AMBIGUOUS means the debit may or may not have happened. */
public class PaymentCreditException extends RuntimeException {
    public enum Kind { INSUFFICIENT, CONFLICT, REJECTED, AMBIGUOUS }

    private final Kind kind;

    public PaymentCreditException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    public Kind kind() { return kind; }
}
