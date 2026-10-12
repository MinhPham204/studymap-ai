package com.techmap.aiservice.service;

import com.techmap.aiservice.dto.request.AIRequest;
import com.techmap.aiservice.dto.response.AIResponse;
import com.techmap.aiservice.enums.EAIScope;

// strategy
public interface AIScopeHandler {
    EAIScope getScope();
    AIResponse handle(AIRequest request);
}
