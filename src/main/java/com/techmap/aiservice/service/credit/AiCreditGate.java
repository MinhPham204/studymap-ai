package com.techmap.aiservice.service.credit;

import com.techmap.aiservice.entity.AiCreditCharge;
import com.techmap.aiservice.entity.AiCreditCharge.Status;
import com.techmap.aiservice.exception.AppException;
import com.techmap.aiservice.exception.ErrorCode;
import com.techmap.aiservice.repository.AiCreditChargeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Single choke point for AI tasks that cost credit: debit first, call the LLM, refund when the task fails.
 * Debiting first means nobody gets a result they cannot pay for and parallel tasks cannot overspend a balance.
 */
@Service
public class AiCreditGate {
    private static final Logger log = LoggerFactory.getLogger(AiCreditGate.class);
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9_.:-]{1,100}");
    private static final Duration LEASE = Duration.ofMinutes(2);
    private static final Duration FIRST_RETRY = Duration.ofSeconds(30);
    private static final Duration MAX_BACKOFF = Duration.ofHours(1);

    /** referenceId is null when nothing was debited (credit metering off or a free task). */
    public record Charge(String referenceId, long amount) {
        public static final Charge NONE = new Charge(null, 0);
        public boolean charged() { return referenceId != null; }
    }

    private final AiCreditChargeRepository repository;
    private final MongoTemplate mongo;
    private final PaymentCreditClient payment;
    private final AiCreditProperties properties;

    public AiCreditGate(AiCreditChargeRepository repository, MongoTemplate mongo, PaymentCreditClient payment,
                        AiCreditProperties properties) {
        this.repository = repository;
        this.mongo = mongo;
        this.payment = payment;
        this.properties = properties;
    }

    public boolean enabled() { return properties.isEnabled(); }

    public long cost(AiCreditOperation operation, long units) { return properties.costOf(operation, units); }

    /** Runs a synchronous task for the signed-in user: debit, run, settle, or refund when it throws. */
    public <T> T run(AiCreditOperation operation, long units, Supplier<T> task) {
        if (!properties.isEnabled()) return task.get();
        String userId = currentUserId();
        Charge charge = charge(userId, operation, units, newReference(operation, userId));
        try {
            T result = task.get();
            settle(charge.referenceId());
            return result;
        } catch (RuntimeException | Error failure) {
            refund(charge.referenceId());
            throw failure;
        }
    }

    /** Debits the cost of one run. Throws AppException when the run must not start. */
    public Charge charge(String userId, AiCreditOperation operation, long units, String referenceId) {
        if (!properties.isEnabled()) return Charge.NONE;
        long amount = properties.costOf(operation, units);
        if (amount <= 0) return Charge.NONE;
        Instant now = Instant.now();
        try {
            repository.insert(AiCreditCharge.builder().referenceId(referenceId).userId(userId)
                    .operation(operation.key()).amount(amount).status(Status.CHARGING)
                    .createdAt(now).updatedAt(now).build());
        } catch (DuplicateKeyException duplicate) {
            // A reused key must never turn into a free run, so the second use is refused.
            throw new AppException(ErrorCode.AI_CREDIT_CONFLICT);
        }
        try {
            payment.consume(userId, operation.featureType(), amount, referenceId, "AI " + operation.key());
        } catch (PaymentCreditException failure) {
            switch (failure.kind()) {
                case INSUFFICIENT -> {
                    discard(referenceId);
                    throw new AppException(ErrorCode.AI_INSUFFICIENT_CREDITS);
                }
                case CONFLICT -> {
                    discard(referenceId);
                    throw new AppException(ErrorCode.AI_CREDIT_CONFLICT);
                }
                case REJECTED -> {
                    log.error("payment-service rejected the credit debit {}: {}", referenceId, failure.getMessage());
                    discard(referenceId);
                    throw new AppException(ErrorCode.AI_CREDIT_UNAVAILABLE);
                }
                default -> {
                    // The debit may have committed before the answer was lost; let the refund job resolve it.
                    log.warn("Credit debit {} has an unknown outcome: {}", referenceId, failure.getMessage());
                    transition(referenceId, Status.CHARGING, Status.REFUND_PENDING, Instant.now().plus(FIRST_RETRY));
                    throw new AppException(ErrorCode.AI_CREDIT_UNAVAILABLE);
                }
            }
        }
        transition(referenceId, Status.CHARGING, Status.CHARGED, null);
        return new Charge(referenceId, amount);
    }

    /** The task delivered its result, so the debit stands. Safe to call with null or twice. */
    public void settle(String referenceId) {
        if (referenceId == null) return;
        transition(referenceId, Status.CHARGED, Status.SETTLED, null);
    }

    /** Returns the credit of a failed task, exactly once. Safe to call with null or repeatedly. */
    public void refund(String referenceId) {
        if (referenceId == null) return;
        AiCreditCharge claimed = claim(new Criteria("referenceId").is(referenceId).and("status").is(Status.CHARGED),
                Status.REFUND_PENDING);
        if (claimed != null) attemptRefund(claimed);
    }

    /** Debits still open (never settled nor refunded) that have not moved since the given instant, oldest first. */
    public java.util.List<AiCreditCharge> unfinished(Instant before, int limit) {
        Query query = Query.query(Criteria.where("status").in(Status.CHARGING, Status.CHARGED)
                        .and("updatedAt").lte(before))
                .with(org.springframework.data.domain.Sort.by("updatedAt")).limit(limit);
        return mongo.find(query, AiCreditCharge.class);
    }

    /** Refunds a debit that will never finish. Does nothing if it moved after the given instant. */
    public void abandon(String referenceId, Instant before) {
        AiCreditCharge claimed = claim(new Criteria("referenceId").is(referenceId)
                .and("status").in(Status.CHARGING, Status.CHARGED).and("updatedAt").lte(before), Status.REFUND_PENDING);
        if (claimed != null) attemptRefund(claimed);
    }

    /** Retries refunds that payment-service has not accepted yet. */
    @Scheduled(fixedDelayString = "${ai.credit.refund-retry-ms:60000}")
    public void retryPendingRefunds() {
        for (int i = 0; i < 50; i++) {
            AiCreditCharge due = claim(new Criteria("status").is(Status.REFUND_PENDING)
                    .and("nextRefundAt").lte(Instant.now()), Status.REFUND_PENDING);
            if (due == null) return;
            attemptRefund(due);
        }
    }

    /** New unique reference for one run; honours an Idempotency-Key header so a client retry is not charged twice. */
    public String newReference(AiCreditOperation operation, String userId) {
        String key = idempotencyKey();
        return key == null ? "ai:" + operation.key() + ":" + UUID.randomUUID()
                : "ai:" + operation.key() + ":" + userId + ":" + key;
    }

    public String currentUserId() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof Jwt jwt)
                || jwt.getSubject() == null || jwt.getSubject().isBlank()) throw new AppException(ErrorCode.ACCESS_DENIED);
        return jwt.getSubject();
    }

    private void attemptRefund(AiCreditCharge charge) {
        boolean done;
        try {
            done = payment.refund(charge.getUserId(), charge.getReferenceId(), "refund:" + charge.getReferenceId(),
                    "AI task failed: " + charge.getOperation());
        } catch (RuntimeException unexpected) {
            log.warn("Credit refund {} failed unexpectedly: {}", charge.getReferenceId(), unexpected.toString());
            done = false;
        }
        if (done) {
            transition(charge.getReferenceId(), Status.REFUND_PENDING, Status.REFUNDED, null);
            return;
        }
        int attempts = charge.getRefundAttempts();
        Duration backoff = FIRST_RETRY.multipliedBy(1L << Math.min(attempts, 7));
        if (backoff.compareTo(MAX_BACKOFF) > 0) backoff = MAX_BACKOFF;
        if (attempts >= 10) log.error("Credit refund {} still pending after {} attempts", charge.getReferenceId(), attempts + 1);
        mongo.updateFirst(Query.query(Criteria.where("referenceId").is(charge.getReferenceId())
                        .and("status").is(Status.REFUND_PENDING)),
                new Update().inc("refundAttempts", 1).set("nextRefundAt", Instant.now().plus(backoff))
                        .set("updatedAt", Instant.now()), AiCreditCharge.class);
    }

    private AiCreditCharge claim(Criteria criteria, Status to) {
        return mongo.findAndModify(Query.query(criteria),
                new Update().set("status", to).set("nextRefundAt", Instant.now().plus(LEASE))
                        .set("updatedAt", Instant.now()),
                FindAndModifyOptions.options().returnNew(true), AiCreditCharge.class);
    }

    private void transition(String referenceId, Status from, Status to, Instant nextRefundAt) {
        Update update = new Update().set("status", to).set("updatedAt", Instant.now());
        if (nextRefundAt != null) update.set("nextRefundAt", nextRefundAt);
        mongo.updateFirst(Query.query(Criteria.where("referenceId").is(referenceId).and("status").is(from)),
                update, AiCreditCharge.class);
    }

    private void discard(String referenceId) {
        mongo.remove(Query.query(Criteria.where("referenceId").is(referenceId).and("status").is(Status.CHARGING)),
                AiCreditCharge.class);
    }

    private String idempotencyKey() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) return null;
        String key = attributes.getRequest().getHeader("Idempotency-Key");
        return key != null && IDEMPOTENCY_KEY.matcher(key).matches() ? key : null;
    }
}
