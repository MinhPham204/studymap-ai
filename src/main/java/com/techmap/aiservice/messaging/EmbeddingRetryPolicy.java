package com.techmap.aiservice.messaging;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/** Pure retry decision; caller persists attempts and schedules delivery, never logs response bodies. */
public final class EmbeddingRetryPolicy {
    public record Decision(boolean retry, Duration delay, String code) {}
    private final int maxAttempts;
    private final Duration base;
    private final Duration maximum;
    public EmbeddingRetryPolicy(int maxAttempts, Duration base, Duration maximum) {
        if (maxAttempts < 1 || base == null || maximum == null || base.toMillis() < 1
                || maximum.compareTo(base) < 0) throw new IllegalArgumentException("Invalid retry limits");
        this.maxAttempts = maxAttempts; this.base = base; this.maximum = maximum;
    }
    /** status=null denotes a transport timeout/unavailable error. */
    public Decision decide(int failures, Integer status, String retryAfter, Instant now) {
        if (failures < 1 || now == null) throw new IllegalArgumentException("Invalid failure count or clock");
        boolean transientFailure = status == null || status == 408 || status == 429 || status >= 500 && status <= 599;
        if (!transientFailure) return new Decision(false, Duration.ZERO, "PERMANENT_FAILURE");
        if (failures >= maxAttempts) return new Decision(false, Duration.ZERO, "RETRY_EXHAUSTED");
        long millis = base.toMillis();
        long cap = maximum.toMillis();
        for (int i = 1; i < failures && millis < cap; i++) millis = millis > cap / 2 ? cap : millis * 2;
        Duration requested = parseRetryAfter(retryAfter, now);
        if (requested.compareTo(maximum) > 0) return new Decision(false, Duration.ZERO, "RETRY_AFTER_TOO_LONG");
        return new Decision(true, Duration.ofMillis(Math.max(millis, requested.toMillis())), "TRANSIENT_FAILURE");
    }
    private static Duration parseRetryAfter(String header, Instant now) {
        if (header == null || header.isBlank()) return Duration.ZERO;
        try {
            long seconds = Long.parseLong(header.strip());
            return seconds <= 0 ? Duration.ZERO : Duration.ofSeconds(seconds);
        } catch (NumberFormatException | ArithmeticException ignored) {
            try {
                Instant requested = ZonedDateTime.parse(header.strip(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                return requested.isAfter(now) ? Duration.between(now, requested) : Duration.ZERO;
            } catch (DateTimeParseException invalid) { return Duration.ZERO; }
        }
    }
}
