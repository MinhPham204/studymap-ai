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
        NodeChatOptionsRequest options =
                objectMapper.convertValue(
                        request.getOptions(),
                        NodeChatOptionsRequest.class
                );
        String roadmapId = options.getRoadmapId();
        String nodeId = options.getNodeId();
        if (options.getSessionId() == null) {
            log.error("Missing sessionId for node chat. roadmapId={}, nodeId={}", roadmapId, nodeId);
            throw new AppException(ErrorCode.INVALID_REQUEST);
        }
        ChatSession session = chatSessionRepository.findById(options.getSessionId())
                .orElseThrow(() -> {
                    log.error("Chat session not found. sessionId={}", options.getSessionId());
                    return new AppException(ErrorCode.INVALID_REQUEST);
                });

        // save user prompt
        chatMessageRepository.save(ChatMessage.builder()
                        .chatSession(session)
                        .role(EMessageRole.USER)
                        .content(request.getUserPrompt())
                .build());
        log.info("Save user chat message for chat session id: {}", session.getId());

        // Get node from roadmap
        Node node = roadMapService.getNodeById(roadmapId, nodeId)
                .orElseThrow(() -> {
                    log.error("Node not found. roadmapId={}, nodeId={}", roadmapId, nodeId);
                    return new RuntimeException("Node not found with id: " + nodeId
                        + " in roadmap: " + roadmapId);
                });

        String content = node.getContent();

        ChatMessage assistantMessage = ChatMessage.builder()
                .chatSession(session)
                .role(EMessageRole.ASSISTANT)
                .build();

        // Check if content is empty
        if (content == null || content.isBlank()) {
            assistantMessage.setContent("Node has no content");
        } else {
            // retrieval
            Advisor advisor = ragAdvisorFactory.buildNodeAdvisor(node.getNodeId());

            // get systemPrompt
            String systemPrompt = promptTemplateFactory.buildNodeSystemPrompt();

            // get result content
            String resultContent = aiChatExecutor.executeMemoryChat(options.getSessionId(),
                    systemPrompt,
                    request.getUserPrompt(), advisor);

            assistantMessage.setContent(resultContent);
        }
        // save chat message
        ChatMessage chatMessage = chatMessageRepository.save(assistantMessage);
        log.info("Save assistant chat message for chat session id: {}", session.getId());
        ChatMessageResponse messageResponse = chatMessageMapper.toResponse(chatMessage);
        log.info("Assistant response: {}", messageResponse);
        return AIResponse.builder()
                .scope(request.getScope())
                .mode(request.getMode())
                .data(NodeChatResponse
                        .builder()
                        .roadmapId(roadmapId)
                        .nodeId(nodeId)
                        .userPrompt(request.getUserPrompt())
                        .messageResponse(messageResponse)
                        .build())
                .build();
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

        String result = aiChatExecutor.executeForEntity(systemPrompt, userPrompt, String.class);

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
