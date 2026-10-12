package com.techmap.aiservice.service.impl;

import com.techmap.aiservice.dto.request.ChatSessionRequest;
import com.techmap.aiservice.dto.response.ChatSessionResponse;
import com.techmap.aiservice.entity.chat.ChatMessage;
import com.techmap.aiservice.entity.chat.ChatSession;
import com.techmap.aiservice.enums.EAIScope;
import com.techmap.aiservice.enums.EChatSessionStatus;
import com.techmap.aiservice.enums.EMessageRole;
import com.techmap.aiservice.mapper.ChatSessionMapper;
import com.techmap.aiservice.repository.ai.ChatSessionRepository;
import com.techmap.aiservice.service.ChatSessionService;
import com.techmap.aiservice.utils.SecurityUtils;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Slf4j
public class ChatSessionServiceImpl implements ChatSessionService {
    ChatSessionRepository chatSessionRepository;
    SecurityUtils securityUtils;
    ChatSessionMapper chatSessionMapper;

    @Override
    public ChatSessionResponse getChatSession(ChatSessionRequest request) {
        log.info("Get chat session");
        String userId = securityUtils.getCurrentUserId();
        log.info("User id: {}", userId);
        log.info("Context id: {}", request.getContextId());
        // if no session create new session
        ChatSession chatSession = chatSessionRepository
                .findByUserIdAndContextIdAndScopeAndSessionStatus(
                        userId,
                        request.getContextId(),
                        request.getScope(),
                        EChatSessionStatus.ACTIVE
                )
                .orElseGet(() -> {
                    ChatSession initChatSession = ChatSession.builder()
                            .userId(userId)
                            .contextId(request.getContextId())
                            .scope(request.getScope())
                            .sessionStatus(EChatSessionStatus.ACTIVE)
                            .build();

                    ChatMessage initChatMessage = ChatMessage.builder()
                            .role(EMessageRole.ASSISTANT)
                            .chatSession(initChatSession)
                            .content("Hello! I'm Memap Assistant, your AI-powered learning companion. What can I help you with today?")
                            .build();

                    initChatSession.getMessages().add(initChatMessage);

                    return chatSessionRepository.save(initChatSession);
                });
        log.info("chat session id: {}", chatSession.getId());
        ChatSessionResponse response = chatSessionMapper.toResponse(chatSession);
        log.info("chat session response: {}", response);
        return response;
    }
}
