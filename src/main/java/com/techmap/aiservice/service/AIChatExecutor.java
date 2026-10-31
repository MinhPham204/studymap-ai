package com.techmap.aiservice.service;

import org.springframework.ai.chat.client.advisor.api.Advisor;

import java.util.UUID;

public interface AIChatExecutor {
    <T> T executeForEntity(String systemPrompt, String userPrompt, Class<T> responseType);

    String executeMemoryChat(String conversationId, String systemPrompt, String userPrompt, Advisor advisor);

    String executeMemoryChat(UUID conversationId,
                             String systemPrompt,
                             String userPrompt,
                             Advisor advisor);
}
