package com.techmap.aiservice.service.nodechat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.stream.Stream;

/**
 * Daily question budget per user across every node and chat session. The budget is counted in Redis and the day is
 * the Vietnamese calendar day. A broken counter never blocks learning: the question is answered and a warning logged.
 */
@Component
public class ChatDailyLimiter {
    private static final Logger log = LoggerFactory.getLogger(ChatDailyLimiter.class);
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;
    private static final Duration KEY_TTL = Duration.ofHours(48);

    /** What the user can still do today. remaining is -1 when it is not known (limit off or counter unavailable). */
    public record Quota(long limit, long remaining, Instant resetAt) {}

    /** A held question. key is null when nothing was counted, so release has nothing to give back. */
    public record Permit(String key, Quota quota) {
        public static final Permit NONE = new Permit(null, new Quota(-1, -1, null));
    }

    private final StringRedisTemplate redis;
    private final ChatLimitProperties properties;

    public ChatDailyLimiter(StringRedisTemplate redis, ChatLimitProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    /** Holds one question for the user or throws ChatLimitExceededException when today's budget is spent. */
    public Permit acquire(String userId, Collection<? extends GrantedAuthority> authorities) {
        if (!properties.isEnabled()) return Permit.NONE;
        long limit = limitFor(authorities);
        Instant resetAt = nextReset();
        String key = key(userId, LocalDate.now(ZONE));
        Long used;
        try {
            used = redis.opsForValue().increment(key);
            redis.expire(key, KEY_TTL);
        } catch (RuntimeException failure) {
            log.warn("Chat quota counter unavailable for user {}: {}", userId, failure.getClass().getSimpleName());
            return Permit.NONE;
        }
        if (used == null) return Permit.NONE;
        if (used > limit) {
            giveBack(key, userId);
            throw new ChatLimitExceededException(limit, resetAt);
        }
        return new Permit(key, new Quota(limit, limit - used, resetAt));
    }

    /** Returns a held question that did not end in an answer. Safe with {@link Permit#NONE}. */
    public void release(Permit permit) {
        if (permit == null || permit.key() == null) return;
        giveBack(permit.key(), "?");
    }

    /** Reads today's quota without spending anything. */
    public Quota peek(String userId, Collection<? extends GrantedAuthority> authorities) {
        long limit = limitFor(authorities);
        Instant resetAt = nextReset();
        if (!properties.isEnabled()) return new Quota(-1, -1, resetAt);
        try {
            String value = redis.opsForValue().get(key(userId, LocalDate.now(ZONE)));
            long used = value == null ? 0 : Long.parseLong(value);
            return new Quota(limit, Math.max(0, limit - used), resetAt);
        } catch (RuntimeException failure) {
            log.warn("Chat quota counter unavailable for user {}: {}", userId, failure.getClass().getSimpleName());
            return new Quota(limit, limit, resetAt);
        }
    }

    private long limitFor(Collection<? extends GrantedAuthority> authorities) {
        // A user holding several roles gets the larger budget; anyone else gets the student one.
        return Stream.of(
                        hasRole(authorities, "ROLE_STUDENT") ? properties.getStudent() : null,
                        hasRole(authorities, "ROLE_TEACHER") ? properties.getTeacher() : null)
                .filter(java.util.Objects::nonNull).max(Long::compare).orElse(properties.getStudent());
    }

    private boolean hasRole(Collection<? extends GrantedAuthority> authorities, String role) {
        return authorities != null && authorities.stream().anyMatch(a -> role.equals(a.getAuthority()));
    }

    private void giveBack(String key, String userId) {
        try {
            redis.opsForValue().decrement(key);
        } catch (RuntimeException failure) {
            log.warn("Could not return a chat question for user {}: {}", userId, failure.getClass().getSimpleName());
        }
    }

    private String key(String userId, LocalDate day) {
        return "ai:chat:quota:" + userId + ":" + DAY.format(day);
    }

    private Instant nextReset() {
        return LocalDate.now(ZONE).plusDays(1).atStartOfDay(ZONE).toInstant();
    }
}
