package com.techmap.aiservice.service;

import com.techmap.aiservice.dto.request.ChatSessionRequest;
import com.techmap.aiservice.dto.response.ChatSessionResponse;
import com.techmap.aiservice.entity.chat.ChatSession;
import com.techmap.aiservice.enums.EAIScope;

public interface ChatSessionService {
    ChatSessionResponse getChatSession(ChatSessionRequest request);
}
