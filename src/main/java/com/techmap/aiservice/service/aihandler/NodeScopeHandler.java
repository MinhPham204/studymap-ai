package com.techmap.aiservice.service.aihandler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.aiservice.dto.request.AIRequest;
import com.techmap.aiservice.dto.request.GenContentNodeOptionsRequest;
import com.techmap.aiservice.dto.response.AIResponse;
import com.techmap.aiservice.enums.EAIMode;
import com.techmap.aiservice.enums.EAIScope;
import com.techmap.aiservice.exception.AppException;
import com.techmap.aiservice.exception.ErrorCode;
import com.techmap.aiservice.service.*;
import com.techmap.aiservice.service.nodechat.NodeAuthoringContextClient;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Objects;

@Component
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class NodeScopeHandler implements AIScopeHandler {
    com.techmap.aiservice.service.nodechat.NodeChatService nodeChatService;
    NodeAuthoringContextClient authoringContexts;
    AIChatExecutor aiChatExecutor;
    PromptTemplateFactory promptTemplateFactory;
    ObjectMapper objectMapper;
    com.techmap.aiservice.service.credit.AiCreditGate creditGate;

    @Override
    public EAIScope getScope() {
        return EAIScope.NODE;
    }

    @Override
    public AIResponse handle(AIRequest request) {
        if(request.getMode() == EAIMode.CHAT){
            return nodeChatHandler(request);
        }
        else if(request.getMode() == EAIMode.GENERATE){
            return genContentNodeHandler(request);
        }
        return null;
    }

    private AIResponse nodeChatHandler(AIRequest request) {
        return nodeChatService.chat(request);
    }

    private AIResponse genContentNodeHandler(AIRequest request) {

        GenContentNodeOptionsRequest options =
                objectMapper.convertValue(
                        request.getOptions(),
                        GenContentNodeOptionsRequest.class
                );
        if (options == null) {
            throw new AppException(ErrorCode.INVALID_REQUEST);
        }

        // roadmap-service proves edit permission (and rejects blank ids) before any credit or model call.
        var node = authoringContexts.load(options.getRoadmapId(), options.getNodeId());
        // user prompt
        String userPrompt = String.format(
                "%s. Based on the language of this request, generate learning content for the node \"%s\" in the roadmap \"%s\". Description: %s.",
                request.getUserPrompt(),
                Objects.toString(node.nodeLabel(), ""),
                Objects.toString(node.roadmapName(), ""),
                Objects.toString(node.roadmapDescription(), "")
        );

        log.info("Generating content node");
        String systemPrompt = promptTemplateFactory.buildGenContentNodePrompt();

        // Credit is debited before the LLM call and returned if it fails.
        String result = creditGate.run(com.techmap.aiservice.service.credit.AiCreditOperation.NODE_GENERATE, 1,
                () -> aiChatExecutor.executeForText(systemPrompt, userPrompt));

        log.info("Generated result for content node");

        // The draft only goes back to the author. Nothing unsaved is written to the retrieval index.
        return AIResponse.builder()
                .scope(request.getScope())
                .mode(request.getMode())
                .data(result)
                .build();
    }
}
