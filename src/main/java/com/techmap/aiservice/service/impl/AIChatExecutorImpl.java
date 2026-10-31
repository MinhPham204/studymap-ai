package com.techmap.aiservice.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.aiservice.service.AIChatExecutor;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class AIChatExecutorImpl implements AIChatExecutor {
    ChatClient chatClient;
    ObjectMapper objectMapper;

    public AIChatExecutorImpl(ChatClient chatClient, ObjectMapper objectMapper) {
        this.chatClient = chatClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public <T> T executeForEntity(String systemPrompt, String userPrompt, Class<T> responseType) {
        int maxAttempts = 3;
        Exception lastException = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            String raw = chatClient.prompt()
                    .system(systemPrompt)
                    .user(userPrompt)
                    .call()
                    .content();
            String json = extractJson(raw);
            log.debug("executeForEntity attempt={}, type={}", attempt, responseType.getSimpleName());
            try {
                return objectMapper.readValue(json, responseType);
            } catch (Exception e) {
                lastException = e;
                log.warn("executeForEntity attempt={}/{} parse failed for {}", attempt, maxAttempts, responseType.getSimpleName());
            }
        }
        throw new RuntimeException(
                "AI response could not be parsed into " + responseType.getSimpleName() + " after " + maxAttempts + " attempts",
                lastException);
    }

    // Strips markdown code fences and extracts the first {...} block from the AI response.
    private String extractJson(String raw) {
        if (raw == null) return "{}";
        String s = raw.strip();
        // Strip ```json ... ``` or ``` ... ``` wrappers
        if (s.startsWith("```")) {
            int firstNewline = s.indexOf('\n');
            int lastFence = s.lastIndexOf("```");
            if (firstNewline != -1 && lastFence > firstNewline) {
                s = s.substring(firstNewline + 1, lastFence).strip();
            }
        }
        // Extract the outermost { ... } block in case there is stray text
        int start = s.indexOf('{');
        int end = s.lastIndexOf('}');
        if (start != -1 && end > start) {
            s = s.substring(start, end + 1);
        }
        return s;
    }

    @Override
    public String executeMemoryChat(UUID conversationId, String systemPrompt, String question, Advisor advisor) {
        return executeMemoryChat(conversationId.toString(), systemPrompt, question, advisor);
    }

    @Override
    public String executeMemoryChat(String conversationId, String systemPrompt, String question, Advisor advisor) {
        return chatClient.prompt()
                .system(systemPrompt)
                .user(question)
                .advisors(advisor)
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId))
                .call()
                .content();
    }
}
