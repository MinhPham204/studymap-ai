package com.techmap.aiservice.service.nodechat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.aiservice.dto.request.AIRequest;
import com.techmap.aiservice.dto.request.NodeChatOptionsRequest;
import com.techmap.aiservice.dto.response.NodeChatResponse;
import com.techmap.aiservice.entity.chat.ChatSession;
import com.techmap.aiservice.enums.EAIMode;
import com.techmap.aiservice.enums.EAIScope;
import com.techmap.aiservice.enums.EChatSessionStatus;
import com.techmap.aiservice.exception.AppException;
import com.techmap.aiservice.exception.ErrorCode;
import com.techmap.aiservice.mapper.ChatMessageMapper;
import com.techmap.aiservice.repository.ai.ChatMessageRepository;
import com.techmap.aiservice.repository.ai.ChatSessionRepository;
import com.techmap.aiservice.service.AIChatExecutor;
import com.techmap.aiservice.service.PromptTemplateFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.*;

/** The node chatbot spends one of the user's daily questions per answer, never for a request that gets no answer. */
class NodeChatDailyLimitTest {
    private final UUID sessionId = UUID.randomUUID();
    private final NodeChatSourceClient source = mock(NodeChatSourceClient.class);
    private final NodeChatRagFactory rag = mock(NodeChatRagFactory.class);
    private final AIChatExecutor executor = mock(AIChatExecutor.class);
    private final PromptTemplateFactory prompts = mock(PromptTemplateFactory.class);
    private final ChatSessionRepository sessions = mock(ChatSessionRepository.class);
    private final ChatMessageRepository messages = mock(ChatMessageRepository.class);
    private final ChatMessageMapper mapper = mock(ChatMessageMapper.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final NodeChatSourceClient.Source snapshot = new NodeChatSourceClient.Source("r", "n", "rev1", "HashMap stores keys.");
    private ChatSession session;
    private NodeChatService service;

    @BeforeEach
    void setup() {
        var properties = new ChatLimitProperties();
        properties.setStudent(3);
        when(redis.opsForValue()).thenReturn(values);
        service = new NodeChatService(source, rag, executor, prompts, sessions, messages, mapper, new ObjectMapper(),
                new ChatDailyLimiter(redis, properties));
        var jwt = Jwt.withTokenValue("fake").header("alg", "none").subject("u").build();
        SecurityContextHolder.getContext().setAuthentication(
                new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_STUDENT"))));
        session = ChatSession.builder().id(sessionId).userId("u").contextId("n").scope(EAIScope.NODE)
                .sessionStatus(EChatSessionStatus.ACTIVE).build();
        when(sessions.findById(sessionId)).thenReturn(Optional.of(session));
        when(source.load("r", "n")).thenReturn(snapshot);
        when(rag.build(snapshot)).thenReturn(mock(Advisor.class));
        when(prompts.buildNodeSystemPrompt()).thenReturn("policy");
        when(executor.executeMemoryChat(anyString(), anyString(), anyString(), any())).thenReturn("answer");
        when(values.increment(startsWith("ai:chat:quota:u:"))).thenReturn(1L);
    }

    @AfterEach
    void cleanup() { SecurityContextHolder.clearContext(); }

    private AIRequest request() {
        return AIRequest.builder().scope(EAIScope.NODE).mode(EAIMode.CHAT).userPrompt("What is HashMap?")
                .options(NodeChatOptionsRequest.builder().sessionId(sessionId).roadmapId("r").nodeId("n").build()).build();
    }

    @Test
    void anAnswerSpendsOneQuestionAndReportsTheRest() {
        var data = (NodeChatResponse) service.chat(request()).getData();

        assertThat(data.getQuota().limit()).isEqualTo(3);
        assertThat(data.getQuota().remaining()).isEqualTo(2);
        assertThat(data.getQuota().resetAt()).isNotNull();
        verify(values, never()).decrement(anyString());
    }

    @Test
    void withNoQuestionsLeftTheModelIsNeverCalledAndNothingIsSaved() {
        when(values.increment(startsWith("ai:chat:quota:u:"))).thenReturn(4L);

        assertThatThrownBy(() -> service.chat(request())).isInstanceOfSatisfying(ChatLimitExceededException.class, e -> {
            assertThat(e.getErrorCode()).isEqualTo(ErrorCode.AI_CHAT_DAILY_LIMIT);
            assertThat(e.getLimit()).isEqualTo(3);
        });

        verifyNoInteractions(executor, messages);
        verify(values).decrement(startsWith("ai:chat:quota:u:"));
    }

    @Test
    void aModelFailureGivesTheQuestionBack() {
        when(executor.executeMemoryChat(anyString(), anyString(), anyString(), any()))
                .thenThrow(new RuntimeException("provider"));

        assertThatThrownBy(() -> service.chat(request())).hasMessage(ErrorCode.NODE_CHAT_UNAVAILABLE.getMessage());

        verify(values).decrement(startsWith("ai:chat:quota:u:"));
    }

    @Test
    void aChangedLessonGivesTheQuestionBack() {
        when(source.load("r", "n")).thenReturn(snapshot,
                new NodeChatSourceClient.Source("r", "n", "rev2", snapshot.plainText()));

        assertThatThrownBy(() -> service.chat(request())).hasMessage(ErrorCode.NODE_CHAT_SOURCE_CHANGED.getMessage());

        verify(values).decrement(startsWith("ai:chat:quota:u:"));
        verifyNoInteractions(messages);
    }

    @Test
    void aRequestWithoutAccessIsNotCounted() {
        session.setUserId("someone-else");

        assertThatThrownBy(() -> service.chat(request())).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NODE_CHAT_FORBIDDEN));

        verify(values, never()).increment(anyString());
    }

    @Test
    void anEmptyNodeCostsNoQuestionButStillShowsTheRemainingBudget() {
        when(source.load("r", "n")).thenReturn(new NodeChatSourceClient.Source("r", "n", "rev1", ""));
        when(values.get(startsWith("ai:chat:quota:u:"))).thenReturn("1");

        var data = (NodeChatResponse) service.chat(request()).getData();

        verifyNoInteractions(executor);
        verify(values, never()).increment(anyString());
        assertThat(data.getQuota().remaining()).isEqualTo(2);
    }

    @Test
    void aBrokenCounterStillAnswersAndReportsNoQuota() {
        when(values.increment(anyString())).thenThrow(new IllegalStateException("redis down"));

        var data = (NodeChatResponse) service.chat(request()).getData();

        assertThat(data.getQuota()).isNull();
        verify(executor).executeMemoryChat(anyString(), anyString(), anyString(), any());
    }
}
