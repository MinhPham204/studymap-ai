package com.techmap.aiservice.service.nodechat;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.aiservice.dto.request.*;
import com.techmap.aiservice.entity.chat.*;
import com.techmap.aiservice.enums.*;
import com.techmap.aiservice.exception.*;
import com.techmap.aiservice.mapper.ChatMessageMapper;
import com.techmap.aiservice.repository.ai.*;
import com.techmap.aiservice.service.*;
import org.junit.jupiter.api.*;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.assertj.core.api.Assertions.*;

class NodeChatServiceTest {
    final UUID sessionId = UUID.randomUUID();
    final NodeChatSourceClient source = mock(NodeChatSourceClient.class);
    final NodeChatRagFactory rag = mock(NodeChatRagFactory.class);
    final AIChatExecutor executor = mock(AIChatExecutor.class);
    final PromptTemplateFactory prompts = mock(PromptTemplateFactory.class);
    final ChatSessionRepository sessions = mock(ChatSessionRepository.class);
    final ChatMessageRepository messages = mock(ChatMessageRepository.class);
    final ChatMessageMapper mapper = mock(ChatMessageMapper.class);
    static ChatDailyLimiter unlimited() {
        var off = new ChatLimitProperties();
        off.setEnabled(false);
        return new ChatDailyLimiter(null, off);
    }
    final NodeChatService service = new NodeChatService(source, rag, executor, prompts, sessions, messages, mapper, new ObjectMapper(), unlimited());
    final NodeChatSourceClient.Source snapshot = new NodeChatSourceClient.Source("r", "n", "rev1", "HashMap stores keys and values.");
    ChatSession session;
    AIRequest request() { return AIRequest.builder().scope(EAIScope.NODE).mode(EAIMode.CHAT).userPrompt("HashMap là gì?")
            .options(NodeChatOptionsRequest.builder().sessionId(sessionId).roadmapId("r").nodeId("n").build()).build(); }
    @BeforeEach void setup() {
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(Jwt.withTokenValue("fake").header("alg", "none").subject("u").build(), List.of()));
        session = ChatSession.builder().id(sessionId).userId("u").contextId("n").scope(EAIScope.NODE).sessionStatus(EChatSessionStatus.ACTIVE).build();
        when(sessions.findById(sessionId)).thenReturn(Optional.of(session));
        when(source.load("r", "n")).thenReturn(snapshot);
        when(rag.build(snapshot)).thenReturn(mock(Advisor.class));
        when(prompts.buildNodeSystemPrompt()).thenReturn("Use current node documents only.");
        when(executor.executeMemoryChat(anyString(), anyString(), anyString(), any())).thenReturn("HashMap stores keys and values.");
        when(messages.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }
    @Test void nodeChatDispatcherDoesNotReadLegacyMongo() {
        var chat = mock(NodeChatService.class);
        var req = request();
        var expected = com.techmap.aiservice.dto.response.AIResponse.builder().scope(EAIScope.NODE).build();
        when(chat.chat(req)).thenReturn(expected);
        var handler = new com.techmap.aiservice.service.aihandler.NodeScopeHandler(chat, null, null, null, null, null, null, null, null, null, null, null);
        assertThat(handler.handle(req)).isSameAs(expected);
    }
    @Test void chatUsesApiRechecksSourceAndOnlyWritesAfterSuccessfulModel() {
        assertThat(service.chat(request()).getScope()).isEqualTo(EAIScope.NODE);
        var order = inOrder(source, executor, messages);
        order.verify(source).load("r", "n"); order.verify(executor).executeMemoryChat(anyString(), anyString(), eq("HashMap là gì?"), any());
        order.verify(source).load("r", "n"); order.verify(messages, times(2)).save(any());
    }
    @Test void systemPromptKeepsTheNodePolicyAndOnlyAddsTheHistoryDisclaimer() {
        service.chat(request());
        var system = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(executor).executeMemoryChat(anyString(), system.capture(), anyString(), any());
        assertThat(system.getValue()).startsWith("Use current node documents only.")
                .contains("không phải nội dung bài học")
                .doesNotContain("Chỉ khẳng định kiến thức được tài liệu node hiện hành hỗ trợ");
    }
    @Test void foreignInactiveWrongScopeAndWrongNodeSessionsAreRejectedBeforeSourceModelOrWrites() {
        session.setUserId("other"); forbidden(); session.setUserId("u");
        session.setContextId("other-node"); forbidden(); session.setContextId("n");
        session.setScope(EAIScope.ROADMAP); forbidden(); session.setScope(EAIScope.NODE);
        session.setSessionStatus(null); forbidden();
        verifyNoInteractions(source, executor, messages);
    }
    void forbidden() { assertThatThrownBy(() -> service.chat(request())).isInstanceOfSatisfying(AppException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NODE_CHAT_FORBIDDEN)); }
    @Test void forbiddenOrUnavailableApiAndProviderFailureNeverSaveChatPair() {
        when(source.load("r", "n")).thenThrow(new AppException(ErrorCode.NODE_CHAT_FORBIDDEN));
        forbidden(); verifyNoInteractions(executor, messages);
        doReturn(snapshot).when(source).load("r", "n");
        when(executor.executeMemoryChat(anyString(), anyString(), anyString(), any())).thenThrow(new RuntimeException("private provider body"));
        assertThatThrownBy(() -> service.chat(request())).hasMessage(ErrorCode.NODE_CHAT_UNAVAILABLE.getMessage());
        verifyNoInteractions(messages);
    }
    @Test void renamedRoadmapOrNeighboursDuringModelDoNotCountAsALessonChange() {
        var renamed = new NodeChatSourceClient.Source("r", "n", "rev1", snapshot.plainText(), "Tên mới", "Nhãn mới",
                List.of(new NodeChatSourceClient.Neighbor("a", "x", "PREVIOUS", "y")));
        when(source.load("r", "n")).thenReturn(snapshot, renamed);
        assertThat(service.chat(request()).getScope()).isEqualTo(EAIScope.NODE);
        verify(messages, times(2)).save(any());
    }
    @Test void revisionChangedOrPermissionLostDuringModelDoesNotReturnOrPersistAnswer() {
        when(source.load("r", "n")).thenReturn(snapshot, new NodeChatSourceClient.Source("r", "n", "rev2", snapshot.plainText()));
        assertThatThrownBy(() -> service.chat(request())).hasMessage(ErrorCode.NODE_CHAT_SOURCE_CHANGED.getMessage());
        verifyNoInteractions(messages);
        when(source.load("r", "n")).thenReturn(snapshot).thenThrow(new AppException(ErrorCode.NODE_CHAT_FORBIDDEN));
        forbidden(); verifyNoInteractions(messages);
    }
    @Test void emptyNodeDoesNotCallAiAndMemoryKeysIsolateAllContexts() {
        when(source.load("r", "n")).thenReturn(new NodeChatSourceClient.Source("r", "n", "rev1", ""));
        service.chat(request()); verifyNoInteractions(executor);
        var key = NodeChatService.memoryKey("u", sessionId, snapshot);
        assertThat(key).hasSize(36); // Spring AI 1.1 JDBC conversation_id VARCHAR(36), no migration required
        assertThat(UUID.fromString(key).toString()).isEqualTo(key);
        assertThat(NodeChatService.memoryKey("u", sessionId, snapshot)).isEqualTo(key);
        assertThat(NodeChatService.memoryKey("v", sessionId, snapshot)).isNotEqualTo(key);
        assertThat(NodeChatService.memoryKey("u", UUID.randomUUID(), snapshot)).isNotEqualTo(key);
        for (var other : List.of(new NodeChatSourceClient.Source("r2", "n", "rev1", ""),
                new NodeChatSourceClient.Source("r", "n2", "rev1", ""), new NodeChatSourceClient.Source("r", "n", "rev2", "")))
            assertThat(NodeChatService.memoryKey("u", sessionId, other)).isNotEqualTo(key);
    }
}
