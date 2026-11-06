package com.techmap.aiservice.service.nodechat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.aiservice.dto.request.*;
import com.techmap.aiservice.dto.response.*;
import com.techmap.aiservice.entity.chat.*;
import com.techmap.aiservice.enums.*;
import com.techmap.aiservice.exception.*;
import com.techmap.aiservice.mapper.ChatMessageMapper;
import com.techmap.aiservice.repository.ai.*;
import com.techmap.aiservice.service.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.*;

@Service
@RequiredArgsConstructor
public class NodeChatService {
    private final NodeChatSourceClient sources;
    private final NodeChatRagFactory rag;
    private final AIChatExecutor executor;
    private final PromptTemplateFactory prompts;
    private final ChatSessionRepository sessions;
    private final ChatMessageRepository messages;
    private final ChatMessageMapper mapper;
    private final ObjectMapper json;

    public AIResponse chat(AIRequest request) {
        NodeChatOptionsRequest options;
        try { options = json.convertValue(request == null ? null : request.getOptions(), NodeChatOptionsRequest.class); }
        catch (IllegalArgumentException invalid) { throw new AppException(ErrorCode.INVALID_REQUEST); }
        if (request == null || request.getScope() != EAIScope.NODE || request.getMode() != EAIMode.CHAT || request.getUserPrompt() == null || request.getUserPrompt().isBlank() || request.getUserPrompt().length() > 8000
                || options == null || options.getSessionId() == null || options.getNodeId() == null || options.getNodeId().isBlank()
                || options.getRoadmapId() == null || options.getRoadmapId().isBlank()) throw new AppException(ErrorCode.INVALID_REQUEST);
        var user = NodeChatAuth.jwt().getSubject();
        var session = sessions.findById(options.getSessionId()).orElseThrow(() -> new AppException(ErrorCode.NODE_CHAT_FORBIDDEN));
        if (!Objects.equals(session.getUserId(), user) || session.getScope() != EAIScope.NODE
                || session.getSessionStatus() != EChatSessionStatus.ACTIVE || !Objects.equals(session.getContextId(), options.getNodeId()))
            throw new AppException(ErrorCode.NODE_CHAT_FORBIDDEN);
        var source = sources.load(options.getRoadmapId(), options.getNodeId());
        String answer;
        if (source.plainText().isBlank()) answer = "Node chưa có nội dung để trả lời.";
        else {
            // History only resolves follow-up references; it is never lesson evidence. The answering policy lives in the node prompt.
            String system = prompts.buildNodeSystemPrompt() + "\nLịch sử hội thoại chỉ giúp hiểu câu hỏi nối tiếp, không phải nội dung bài học. "
                    + "Nếu không rõ câu trước đang chỉ điều gì, hỏi lại người dùng.";
            try { answer = executor.executeMemoryChat(memoryKey(user, options.getSessionId(), source), system, request.getUserPrompt(), rag.build(source)); }
            catch (AppException safe) { throw safe; }
            catch (RuntimeException failure) { throw new AppException(ErrorCode.NODE_CHAT_UNAVAILABLE); }
            if (answer == null || answer.isBlank()) throw new AppException(ErrorCode.NODE_CHAT_UNAVAILABLE);
        }
        var current = sources.load(options.getRoadmapId(), options.getNodeId());
        // Only the lesson identity/text decides staleness; orientation fields (names, neighbours) may legitimately differ.
        if (!source.sameLesson(current)) throw new AppException(ErrorCode.NODE_CHAT_SOURCE_CHANGED);
        // Existing persistence, delayed until the request succeeds. Never save raw source or provider exceptions.
        messages.save(ChatMessage.builder().chatSession(session).role(EMessageRole.USER).content(request.getUserPrompt()).build());
        var saved = messages.save(ChatMessage.builder().chatSession(session).role(EMessageRole.ASSISTANT).content(answer).build());
        return AIResponse.builder().scope(EAIScope.NODE).mode(EAIMode.CHAT).data(NodeChatResponse.builder()
                .roadmapId(options.getRoadmapId()).nodeId(options.getNodeId()).userPrompt(request.getUserPrompt())
                .messageResponse(mapper.toResponse(saved)).build()).build();
    }
    static String memoryKey(String user, UUID session, NodeChatSourceClient.Source source) {
        try {
            String binding = new ObjectMapper().writeValueAsString(List.of("node-chat-v1", user, source.roadmapId(), source.nodeId(), session.toString(), source.revision()));
            var hash = MessageDigest.getInstance("SHA-256").digest(binding.getBytes(StandardCharsets.UTF_8));
            var bits = java.nio.ByteBuffer.wrap(hash);
            // JDBC memory schema is VARCHAR(36): retain 128 hash bits in UUID text without changing the schema.
            return new UUID(bits.getLong(), bits.getLong()).toString();
        } catch (Exception impossible) { throw new IllegalStateException(impossible); }
    }
}
