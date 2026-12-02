package com.techmap.aiservice.service.nodechat;

import com.techmap.aiservice.exception.AppException;
import com.techmap.aiservice.exception.ErrorCode;

import java.time.Instant;

/** The user used up today's chatbot questions; carries what the UI needs to show when asking is possible again. */
public class ChatLimitExceededException extends AppException {
    private final long limit;
    private final Instant resetAt;

    public ChatLimitExceededException(long limit, Instant resetAt) {
        super(ErrorCode.AI_CHAT_DAILY_LIMIT);
        this.limit = limit;
        this.resetAt = resetAt;
    }

    public long getLimit() { return limit; }
    public Instant getResetAt() { return resetAt; }
}
