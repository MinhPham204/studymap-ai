package com.techmap.aiservice.service.credit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.aiservice.dto.request.AIRequest;
import com.techmap.aiservice.dto.request.NodeSummaryRequest;
import com.techmap.aiservice.entity.AiCreditCharge;
import com.techmap.aiservice.entity.roadmap.Node;
import com.techmap.aiservice.entity.roadmap.RoadMap;
import com.techmap.aiservice.entity.quiz.QuestionList;
import com.techmap.aiservice.enums.EAIMode;
import com.techmap.aiservice.enums.EAIScope;
import com.techmap.aiservice.exception.AppException;
import com.techmap.aiservice.exception.ErrorCode;
import com.techmap.aiservice.repository.AiCreditChargeRepository;
import com.techmap.aiservice.service.AIChatExecutor;
import com.techmap.aiservice.service.NodeSummaryService;
import com.techmap.aiservice.service.PromptTemplateFactory;
import com.techmap.aiservice.service.RoadMapService;
import com.techmap.aiservice.service.aihandler.NodeScopeHandler;
import com.techmap.aiservice.service.aihandler.RoadmapScopeHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Content-creating tasks debit before the LLM call, never call it when the debit fails, and refund when it fails. */
@ExtendWith(MockitoExtension.class)
class AiCreditMeteredTasksTest {
    @Mock AiCreditChargeRepository repository;
    @Mock MongoTemplate mongo;
    @Mock PaymentCreditClient payment;
    @Mock AIChatExecutor executor;
    @Mock RoadMapService roadMapService;
    @Mock PromptTemplateFactory prompts;
    @Mock(answer = Answers.RETURNS_DEEP_STUBS) ChatClient.Builder chatBuilder;

    private AiCreditGate gate;
    private final java.util.concurrent.atomic.AtomicReference<String> debitedReference = new java.util.concurrent.atomic.AtomicReference<>();

    @BeforeEach
    void setup() {
        gate = new AiCreditGate(repository, mongo, payment, new AiCreditProperties());
        var jwt = new Jwt("token", Instant.now(), Instant.now().plusSeconds(60), Map.of("alg", "none"),
                Map.of("sub", "teacher-1"));
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of()));
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
    }

    // ---- node content generation ----

    @Test
    void nodeGenerationDebitsThenCallsTheModel() {
        stubNode();
        when(executor.executeForText(any(), any())).thenReturn("lesson");

        var response = nodeHandler().handle(nodeGenerateRequest());

        assertThat(response.getData()).isEqualTo("lesson");
        var order = inOrder(payment, executor);
        order.verify(payment).consume(eq("teacher-1"), eq("AI_GENERATION"), eq(2L), startsWith("ai:node-generate:"), anyString());
        order.verify(executor).executeForText(any(), any());
        verify(payment, never()).refund(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void nodeGenerationRefundsWhenTheModelFails() {
        stubNode();
        when(executor.executeForText(any(), any())).thenThrow(new IllegalStateException("LLM down"));
        claimAnyRefund();
        when(payment.refund(anyString(), anyString(), anyString(), anyString())).thenReturn(true);

        assertThatThrownBy(() -> nodeHandler().handle(nodeGenerateRequest())).isInstanceOf(IllegalStateException.class);

        verify(payment).refund(eq("teacher-1"), startsWith("ai:node-generate:"), startsWith("refund:ai:node-generate:"), anyString());
    }

    @Test
    void nodeGenerationNeverCallsTheModelWithoutCredit() {
        stubNode();
        doThrow(new PaymentCreditException(PaymentCreditException.Kind.INSUFFICIENT, "no", null))
                .when(payment).consume(anyString(), anyString(), anyLong(), anyString(), anyString());

        assertThatThrownBy(() -> nodeHandler().handle(nodeGenerateRequest()))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.AI_INSUFFICIENT_CREDITS));
        verifyNoInteractions(executor);
    }

    @Test
    void nodeGenerationDoesNotChargeForAnUnknownNode() {
        when(roadMapService.getRoadmapById("r1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> nodeHandler().handle(nodeGenerateRequest())).isInstanceOf(AppException.class);
        verifyNoInteractions(payment, executor);
    }

    // ---- roadmap quiz ----

    @Test
    void roadmapQuizDebitsThenRefundsWhenTheModelFails() {
        when(prompts.buildGenRoadmapQuizPrompt()).thenReturn("system");
        when(executor.executeForEntity(any(), any(), eq(QuestionList.class))).thenThrow(new IllegalStateException("bad"));
        claimAnyRefund();
        when(payment.refund(anyString(), anyString(), anyString(), anyString())).thenReturn(true);
        var handler = roadmapHandler();
        var request = AIRequest.builder().scope(EAIScope.ROADMAP).mode(EAIMode.QUIZ)
                .options(Map.of("roadmapId", "r1", "title", "Java")).build();

        assertThatThrownBy(() -> handler.handle(request)).isInstanceOf(IllegalStateException.class);

        verify(payment).consume(eq("teacher-1"), eq("QUIZ"), eq(3L), startsWith("ai:roadmap-quiz:"), anyString());
        verify(payment).refund(eq("teacher-1"), startsWith("ai:roadmap-quiz:"), anyString(), anyString());
    }

    // ---- node summary ----

    @Test
    void summaryOfAnEmptyNodeCostsNothing() {
        var node = Node.builder().nodeId("n1").label("Empty").content("  ").build();
        when(roadMapService.getNodeById("r1", "n1")).thenReturn(Optional.of(node));

        var response = new NodeSummaryService(chatBuilder, roadMapService, gate)
                .summarizeNodeContent(NodeSummaryRequest.builder().roadmapId("r1").nodeId("n1").build());

        assertThat(response.getSummary()).contains("không có nội dung");
        verifyNoInteractions(payment, repository);
    }

    @Test
    void summaryDebitsBeforeCallingTheModel() {
        var node = Node.builder().nodeId("n1").label("Java").content("Classes and objects").build();
        when(roadMapService.getNodeById("r1", "n1")).thenReturn(Optional.of(node));
        when(chatBuilder.build().prompt(any(org.springframework.ai.chat.prompt.Prompt.class)).call().content())
                .thenReturn("- summary");

        var response = new NodeSummaryService(chatBuilder, roadMapService, gate)
                .summarizeNodeContent(NodeSummaryRequest.builder().roadmapId("r1").nodeId("n1").build());

        assertThat(response.getSummary()).isEqualTo("- summary");
        verify(payment).consume(eq("teacher-1"), eq("AI_GENERATION"), eq(1L), startsWith("ai:node-summary:"), anyString());
    }

    // ---- helpers ----

    private void stubNode() {
        var node = Node.builder().nodeId("n1").label("Java").build();
        var roadmap = RoadMap.builder().name("Backend").description("desc").nodes(List.of(node)).build();
        when(roadMapService.getRoadmapById("r1")).thenReturn(Optional.of(roadmap));
        lenient().when(prompts.buildGenContentNodePrompt()).thenReturn("system");
    }

    private AIRequest nodeGenerateRequest() {
        return AIRequest.builder().scope(EAIScope.NODE).mode(EAIMode.GENERATE).userPrompt("write")
                .options(Map.of("roadmapId", "r1", "nodeId", "n1")).build();
    }

    /** The refund claims the record written for the debit, so it must carry the debited reference. */
    private void claimAnyRefund() {
        doAnswer(call -> { debitedReference.set(call.getArgument(3)); return null; })
                .when(payment).consume(anyString(), anyString(), anyLong(), anyString(), anyString());
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(AiCreditCharge.class))).thenAnswer(call -> AiCreditCharge.builder()
                .referenceId(debitedReference.get()).userId("teacher-1").operation("op").amount(1).build());
    }

    private NodeScopeHandler nodeHandler() {
        return new NodeScopeHandler(null, roadMapService, null, executor, prompts, null, null, null,
                new ObjectMapper(), null, mock(com.techmap.aiservice.messaging.publisher.IngestNodePublisher.class), gate);
    }

    private RoadmapScopeHandler roadmapHandler() {
        return new RoadmapScopeHandler(prompts, executor, new ObjectMapper(), null, null, null, null, null, gate);
    }
}
