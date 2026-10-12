package com.techmap.aiservice.service;

import com.techmap.aiservice.dto.request.AIRequest;
import com.techmap.aiservice.dto.response.AIResponse;
import com.techmap.aiservice.enums.EAIScope;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

// context
@Service
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class AIOrchestrator {
    Map<EAIScope, AIScopeHandler> handlerMap;


    public AIOrchestrator(List<AIScopeHandler> handlers) {
        this.handlerMap = handlers.stream()
                .collect(Collectors.toMap(AIScopeHandler::getScope, handler -> handler));
    }

    public AIResponse process(AIRequest request) {
        validate(request);

        AIScopeHandler handler = handlerMap.get(request.getScope());
        if (handler == null) {
            throw new IllegalArgumentException("Unknown scope " + request.getScope());
        }
        return handler.handle(request);
    }

    private void validate(AIRequest request) {
        log.info("scope: {}", request.getScope());
        log.info("mode: {}", request.getMode());

        if(!request.getScope().supports(request.getMode())){
            throw new IllegalArgumentException("Mode not supported for scope");
        }
    }
}
