package com.techmap.aiservice.controller;

import com.techmap.aiservice.exception.GlobalExceptionHandler;
import com.techmap.aiservice.service.nodechat.ChatDailyLimiter;
import com.techmap.aiservice.service.nodechat.ChatLimitExceededException;
import com.techmap.aiservice.service.nodechat.ChatLimitProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ChatQuotaControllerTest {
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);

    @RestController
    static class ThrowsLimit {
        @GetMapping("/limit")
        String limit() { throw new ChatLimitExceededException(20, Instant.parse("2026-11-25T17:00:00Z")); }
    }

    private MockMvc mvc;

    @BeforeEach
    void setup() {
        var properties = new ChatLimitProperties();
        properties.setStudent(3);
        when(redis.opsForValue()).thenReturn(values);
        mvc = MockMvcBuilders.standaloneSetup(new ChatQuotaController(new ChatDailyLimiter(redis, properties)),
                new ThrowsLimit()).setControllerAdvice(new GlobalExceptionHandler()).build();
        var jwt = Jwt.withTokenValue("fake").header("alg", "none").subject("u").build();
        SecurityContextHolder.getContext().setAuthentication(
                new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_STUDENT"))));
    }

    @AfterEach
    void cleanup() { SecurityContextHolder.clearContext(); }

    @Test
    void readingTheQuotaShowsTheRemainingQuestionsAndSpendsNone() throws Exception {
        when(values.get(anyString())).thenReturn("1");

        mvc.perform(get("/chat/quota")).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.limit").value(3))
                .andExpect(jsonPath("$.result.remaining").value(2))
                .andExpect(jsonPath("$.result.resetAt").exists());
        verify(values, never()).increment(anyString());
    }

    @Test
    void anAnonymousCallerIsRefused() throws Exception {
        SecurityContextHolder.clearContext();

        mvc.perform(get("/chat/quota")).andExpect(status().isForbidden());
    }

    @Test
    void outOfQuestionsAnswers429WithWhatTheUiNeeds() throws Exception {
        mvc.perform(get("/limit")).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value(4030))
                .andExpect(jsonPath("$.result.limit").value(20))
                .andExpect(jsonPath("$.result.remaining").value(0))
                .andExpect(jsonPath("$.result.resetAt").value("2026-11-25T17:00:00Z"));
    }
}
