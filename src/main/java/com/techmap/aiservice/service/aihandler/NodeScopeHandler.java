package com.techmap.aiservice.service.aihandler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.aiservice.dto.request.AIRequest;
import com.techmap.aiservice.dto.request.GenContentNodeOptionsRequest;
import com.techmap.aiservice.dto.request.NodeChatOptionsRequest;
import com.techmap.aiservice.dto.response.AIResponse;
import com.techmap.aiservice.dto.response.ChatMessageResponse;
import com.techmap.aiservice.dto.response.NodeChatResponse;
import com.techmap.aiservice.entity.chat.ChatMessage;
import com.techmap.aiservice.entity.chat.ChatSession;
import com.techmap.aiservice.entity.roadmap.Node;
import com.techmap.aiservice.entity.roadmap.RoadMap;
import com.techmap.aiservice.enums.EAIMode;
import com.techmap.aiservice.enums.EAIScope;
import com.techmap.aiservice.enums.EMessageRole;
import com.techmap.aiservice.exception.AppException;
import com.techmap.aiservice.exception.ErrorCode;
import com.techmap.aiservice.dto.rabbitmq.IngestNodeMessage;
import com.techmap.aiservice.mapper.ChatMessageMapper;
import com.techmap.aiservice.messaging.publisher.IngestNodePublisher;
import com.techmap.aiservice.rag.DocumentIngestFactory;
import com.techmap.aiservice.rag.RagAdvisorFactory;
import com.techmap.aiservice.repository.ai.ChatMessageRepository;
import com.techmap.aiservice.repository.ai.ChatSessionRepository;
import com.techmap.aiservice.service.*;
import io.swagger.v3.core.util.Json;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class NodeScopeHandler implements AIScopeHandler {
    com.techmap.aiservice.service.nodechat.NodeChatService nodeChatService;
    RoadMapService roadMapService;
    DocumentIngestFactory documentIngest;
    AIChatExecutor aiChatExecutor;
    PromptTemplateFactory promptTemplateFactory;
    RagAdvisorFactory ragAdvisorFactory;
    ChatMessageRepository chatMessageRepository;
    ChatSessionRepository chatSessionRepository;
    ObjectMapper objectMapper;
    ChatMessageMapper  chatMessageMapper;
    IngestNodePublisher ingestNodePublisher;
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
        String roadmapId = options.getRoadmapId();
        String nodeId = options.getNodeId();

        if(roadmapId == null || nodeId == null){
            throw new AppException(ErrorCode.UNCATEGORIZED_EXCEPTION);
        }
        // get roadmap ny id
        RoadMap roadmap = roadMapService.getRoadmapById(roadmapId).orElseThrow( () ->
               new AppException(ErrorCode.UNCATEGORIZED_EXCEPTION)
        );

        // Get node from roadmap
        Node node = roadmap.getNodes().stream()
                .filter(n -> n.getNodeId().equals(nodeId))
                .findFirst()
                .orElseThrow(() -> new RuntimeException("Node not found"));
        // user prompt
        String userPrompt = String.format(
                "%s. Based on the language of this request, generate learning content for the node \"%s\" in the roadmap \"%s\". Description: %s.",
                request.getUserPrompt(),
                node.getLabel(),
                roadmap.getName(),
                roadmap.getDescription()
        );

        log.info("Generating content node");
        String systemPrompt = promptTemplateFactory.buildGenContentNodePrompt();

        // Credit is debited before the LLM call and returned if it fails.
        String result = creditGate.run(com.techmap.aiservice.service.credit.AiCreditOperation.NODE_GENERATE, 1,
                () -> aiChatExecutor.executeForText(systemPrompt, userPrompt));

        log.info("Generated result for content node");

        // ingest generated content into vector store so node chat (RAG) can retrieve it
        node.setContent(result);
        ingestNodePublisher.sendIngestNodeEvent(IngestNodeMessage.builder()
                .roadmapId(roadmapId)
                .node(node)
                .build());

        return AIResponse.builder()
                .scope(request.getScope())
                .mode(request.getMode())
                .data(result)
                .build();
    }
}
