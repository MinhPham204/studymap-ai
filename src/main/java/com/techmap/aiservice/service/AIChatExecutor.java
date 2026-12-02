package com.techmap.aiservice.service;

import org.springframework.ai.chat.client.advisor.api.Advisor;

import java.util.UUID;

public interface AIChatExecutor {
    <T> T executeForEntity(String systemPrompt, String userPrompt, Class<T> responseType);

    /** Free-form text answer (for example HTML), returned as written. Fails when the model answers with nothing. */
    String executeForText(String systemPrompt, String userPrompt);

    String executeMemoryChat(String conversationId, String systemPrompt, String userPrompt, Advisor advisor);

    String executeMemoryChat(UUID conversationId,
                             String systemPrompt,
                             String userPrompt,
                             Advisor advisor);
}
