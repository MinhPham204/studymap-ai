package com.techmap.aiservice.controller;

import com.techmap.aiservice.dto.ApiResponse;
import com.techmap.aiservice.exception.AppException;
import com.techmap.aiservice.exception.ErrorCode;
import com.techmap.aiservice.service.nodechat.ChatDailyLimiter;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/** Lets the chat panel show today's remaining questions without asking one. Reading never spends a question. */
@RestController
@RequestMapping("/chat")
public class ChatQuotaController {
    /** limit and remaining are -1 when the daily limit is switched off. */
    public record ChatQuotaResponse(long limit, long remaining, Instant resetAt) {}

    private final ChatDailyLimiter limiter;

    public ChatQuotaController(ChatDailyLimiter limiter) {
        this.limiter = limiter;
    }

    @GetMapping("/quota")
    public ApiResponse<ChatQuotaResponse> quota() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof Jwt jwt)
                || jwt.getSubject() == null || jwt.getSubject().isBlank()) throw new AppException(ErrorCode.ACCESS_DENIED);
        var quota = limiter.peek(jwt.getSubject(), auth.getAuthorities());
        return ApiResponse.<ChatQuotaResponse>builder()
                .result(new ChatQuotaResponse(quota.limit(), quota.remaining(), quota.resetAt())).build();
    }
}
