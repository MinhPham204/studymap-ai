package com.techmap.aiservice.service.nodechat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ChatDailyLimiterTest {
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final ChatLimitProperties properties = new ChatLimitProperties();
    private ChatDailyLimiter limiter;

    private final List<SimpleGrantedAuthority> student = List.of(new SimpleGrantedAuthority("ROLE_STUDENT"));
    private final List<SimpleGrantedAuthority> teacher = List.of(new SimpleGrantedAuthority("ROLE_TEACHER"));

    @BeforeEach
    void setup() {
        properties.setStudent(3);
        properties.setTeacher(10);
        when(redis.opsForValue()).thenReturn(values);
        limiter = new ChatDailyLimiter(redis, properties);
    }

    @Test
    void countsTheQuestionAgainstTheUsersDayInVietnamTime() {
        when(values.increment(anyString())).thenReturn(1L);

        var permit = limiter.acquire("user-1", student);

        String today = DateTimeFormatter.BASIC_ISO_DATE.format(LocalDate.now(VN));
        assertThat(permit.key()).isEqualTo("ai:chat:quota:user-1:" + today);
        assertThat(permit.quota().limit()).isEqualTo(3);
        assertThat(permit.quota().remaining()).isEqualTo(2);
        assertThat(permit.quota().resetAt()).isEqualTo(LocalDate.now(VN).plusDays(1).atStartOfDay(VN).toInstant());
        verify(redis).expire(eq(permit.key()), any());
    }

    @Test
    void theLastQuestionOfTheDayIsStillAllowed() {
        when(values.increment(anyString())).thenReturn(3L);

        assertThat(limiter.acquire("user-1", student).quota().remaining()).isZero();
    }

    @Test
    void refusesWhenTheBudgetIsSpentAndGivesTheQuestionBack() {
        when(values.increment(anyString())).thenReturn(4L);

        assertThatThrownBy(() -> limiter.acquire("user-1", student)).isInstanceOfSatisfying(
                ChatLimitExceededException.class, e -> {
                    assertThat(e.getLimit()).isEqualTo(3);
                    assertThat(e.getResetAt()).isNotNull();
                });
        verify(values).decrement(startsWith("ai:chat:quota:user-1:"));
    }

    @Test
    void theBudgetBelongsToTheUserNotToANodeOrSession() {
        when(values.increment(anyString())).thenReturn(1L);

        var first = limiter.acquire("user-1", student);
        var second = limiter.acquire("user-1", student);

        assertThat(first.key()).isEqualTo(second.key());
    }

    @Test
    void roleDecidesTheLimit() {
        when(values.increment(anyString())).thenReturn(1L);

        assertThat(limiter.acquire("u", teacher).quota().limit()).isEqualTo(10);
        assertThat(limiter.acquire("u", student).quota().limit()).isEqualTo(3);
        assertThat(limiter.acquire("u", List.of(new SimpleGrantedAuthority("ROLE_STUDENT"),
                new SimpleGrantedAuthority("ROLE_TEACHER"))).quota().limit()).isEqualTo(10);
        assertThat(limiter.acquire("u", List.of()).quota().limit()).isEqualTo(3);
        assertThat(limiter.acquire("u", null).quota().limit()).isEqualTo(3);
    }

    @Test
    void releaseReturnsTheHeldQuestion() {
        when(values.increment(anyString())).thenReturn(1L);
        var permit = limiter.acquire("user-1", student);

        limiter.release(permit);

        verify(values).decrement(permit.key());
    }

    @Test
    void releasingNothingDoesNothing() {
        limiter.release(ChatDailyLimiter.Permit.NONE);
        limiter.release(null);

        verify(values, never()).decrement(anyString());
    }

    @Test
    void aBrokenCounterNeverBlocksTheQuestion() {
        when(values.increment(anyString())).thenThrow(new IllegalStateException("redis down"));

        var permit = limiter.acquire("user-1", student);

        assertThat(permit).isSameAs(ChatDailyLimiter.Permit.NONE);
        limiter.release(permit);
        verify(values, never()).decrement(anyString());
    }

    @Test
    void whenTurnedOffNothingIsCounted() {
        properties.setEnabled(false);

        assertThat(limiter.acquire("user-1", student)).isSameAs(ChatDailyLimiter.Permit.NONE);
        verifyNoInteractions(redis);
    }

    @Test
    void peekReadsWithoutSpending() {
        when(values.get(anyString())).thenReturn("2");

        var quota = limiter.peek("user-1", student);

        assertThat(quota.limit()).isEqualTo(3);
        assertThat(quota.remaining()).isEqualTo(1);
        verify(values, never()).increment(anyString());
    }

    @Test
    void peekShowsTheFullBudgetBeforeTheFirstQuestionAndWhenRedisFails() {
        when(values.get(anyString())).thenReturn(null);
        assertThat(limiter.peek("user-1", student).remaining()).isEqualTo(3);

        when(values.get(anyString())).thenThrow(new IllegalStateException("redis down"));
        assertThat(limiter.peek("user-1", student).remaining()).isEqualTo(3);
    }

    private static String startsWith(String prefix) {
        return org.mockito.ArgumentMatchers.startsWith(prefix);
    }

    private static String eq(String value) {
        return org.mockito.ArgumentMatchers.eq(value);
    }
}
