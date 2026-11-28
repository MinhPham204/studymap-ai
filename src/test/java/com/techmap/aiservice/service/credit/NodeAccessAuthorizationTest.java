package com.techmap.aiservice.service.credit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.aiservice.controller.AIController;
import com.techmap.aiservice.controller.NodeAIController;
import com.techmap.aiservice.exception.GlobalExceptionHandler;
import com.techmap.aiservice.messaging.publisher.IngestNodePublisher;
import com.techmap.aiservice.rag.DocumentIngestFactory;
import com.techmap.aiservice.repository.AiCreditChargeRepository;
import com.techmap.aiservice.service.AIChatExecutor;
import com.techmap.aiservice.service.AIOrchestrator;
import com.techmap.aiservice.service.NodeSummaryService;
import com.techmap.aiservice.service.PromptTemplateFactory;
import com.techmap.aiservice.service.aihandler.NodeScopeHandler;
import com.techmap.aiservice.service.nodechat.NodeAuthoringContextClient;
import com.techmap.aiservice.service.nodechat.NodeChatSourceClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestTemplate;

import java.lang.reflect.Field;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Node summary and node generation act only on what roadmap-service allows the caller to see or edit. */
class NodeAccessAuthorizationTest {
    private static final String BASE = "http://roadmap/road-map/api/roadmap/r1/nodes/n1/";
    private static final String SUMMARY_BODY = "{\"roadmapId\":\"r1\",\"nodeId\":\"n1\"}";
    private static final String GENERATE_BODY = """
            {"scope":"NODE","mode":"GENERATE","userPrompt":"write","options":{"roadmapId":"r1","nodeId":"n1"}}""";

    private final RestTemplate rest = new RestTemplate();
    private final MockRestServiceServer roadmapService = MockRestServiceServer.bindTo(rest).build();
    private final AiCreditChargeRepository repository = mock(AiCreditChargeRepository.class);
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final PaymentCreditClient payment = mock(PaymentCreditClient.class);
    private final AIChatExecutor executor = mock(AIChatExecutor.class);
    private final PromptTemplateFactory prompts = mock(PromptTemplateFactory.class);
    private final ChatClient.Builder chat = mock(ChatClient.Builder.class, RETURNS_DEEP_STUBS);
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        var gate = new AiCreditGate(repository, mongo, payment, new AiCreditProperties());
        var base = "http://roadmap/road-map";
        var handler = new NodeScopeHandler(null, new NodeAuthoringContextClient(rest, base), executor, prompts,
                new ObjectMapper(), gate);
        var summaries = new NodeSummaryService(chat, new NodeChatSourceClient(rest, base), gate);
        mvc = MockMvcBuilders.standaloneSetup(new NodeAIController(summaries),
                        new AIController(new AIOrchestrator(List.of(handler))))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        when(prompts.buildGenContentNodePrompt()).thenReturn("system");
        var jwt = new Jwt("caller-token", Instant.now(), Instant.now().plusSeconds(60), Map.of("alg", "RS256"),
                Map.of("sub", "teacher-1"));
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of()));
    }

    @AfterEach
    void cleanup() { SecurityContextHolder.clearContext(); }

    // ---- summary ----

    @ParameterizedTest
    @CsvSource({"POST", "GET"})
    void summaryUsesThePermittedPlainTextAndChargesTheCaller(String verb) throws Exception {
        allowSource("Classes and objects");
        when(chat.build().prompt(any(org.springframework.ai.chat.prompt.Prompt.class)).call().content())
                .thenReturn("- summary");

        mvc.perform(summaryRequest(verb)).andExpect(status().isOk())
                .andExpect(jsonPath("$.nodeLabel").value("Java"))
                .andExpect(jsonPath("$.originalContent").value("Classes and objects"))
                .andExpect(jsonPath("$.summary").value("- summary"));

        roadmapService.verify();
        verify(payment).consume(eq("teacher-1"), eq("AI_GENERATION"), eq(1L), startsWith("ai:node-summary:"), anyString());
    }

    @Test
    void summaryOfAnEmptyNodeCostsNothing() throws Exception {
        allowSource("");

        mvc.perform(summaryRequest("POST")).andExpect(status().isOk())
                .andExpect(jsonPath("$.summary").value(containsString("không có nội dung")));

        verifyNoInteractions(payment, repository);
    }

    @ParameterizedTest
    @CsvSource({"POST,403,403", "GET,403,403", "POST,404,404", "GET,404,404", "POST,500,503", "GET,500,503",
            "POST,401,403"})
    void refusedSummaryRevealsNothingAndCostsNothing(String verb, int upstream, int expected) throws Exception {
        roadmapService.expect(requestTo(BASE + "chat-source"))
                .andRespond(withStatus(HttpStatus.valueOf(upstream)).body("private node data"));

        mvc.perform(summaryRequest(verb)).andExpect(status().is(expected))
                .andExpect(content().string(not(containsString("private node data"))))
                .andExpect(jsonPath("$.originalContent").doesNotExist())
                .andExpect(jsonPath("$.nodeLabel").doesNotExist())
                .andExpect(jsonPath("$.summary").doesNotExist());

        verifyNoInteractions(payment, repository, chat);
    }

    // ---- generation ----

    @Test
    void generationAsksForEditPermissionFirstAndUsesTheServerSideLabels() throws Exception {
        allowAuthoring("r1", "n1");
        when(executor.executeForText(any(), any())).thenReturn("lesson");

        mvc.perform(generate(GENERATE_BODY)).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.data").value("lesson"));

        roadmapService.verify();
        var prompt = ArgumentCaptor.forClass(String.class);
        var order = inOrder(payment, executor);
        order.verify(payment).consume(eq("teacher-1"), eq("AI_GENERATION"), eq(2L), startsWith("ai:node-generate:"), anyString());
        order.verify(executor).executeForText(eq("system"), prompt.capture());
        assertThat(prompt.getValue()).contains("\"Collections\"", "\"Java Backend\"", "Private plan");
    }

    @ParameterizedTest
    @CsvSource({"403,403", "401,403", "404,404", "500,503"})
    void refusedGenerationCostsNothingAndNeverCallsTheModel(int upstream, int expected) throws Exception {
        roadmapService.expect(requestTo(BASE + "authoring-context"))
                .andRespond(withStatus(HttpStatus.valueOf(upstream)).body("private node data"));

        mvc.perform(generate(GENERATE_BODY)).andExpect(status().is(expected))
                .andExpect(content().string(not(containsString("private node data"))));

        verifyNoInteractions(payment, repository, executor);
    }

    @ParameterizedTest
    @CsvSource({"other,n1", "r1,other"})
    void anAnswerAboutAnotherNodeIsNotProofOfPermission(String roadmapId, String nodeId) throws Exception {
        allowAuthoring(roadmapId, nodeId);

        mvc.perform(generate(GENERATE_BODY)).andExpect(status().isServiceUnavailable());

        verifyNoInteractions(payment, repository, executor);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"roadmapId\":\"r1\"}",
            "{\"nodeId\":\"n1\"}",
            "{\"roadmapId\":\"r1\",\"nodeId\":\" \"}",
            "null"})
    void generationWithoutBothIdsIsABadRequest(String options) throws Exception {
        var body = "{\"scope\":\"NODE\",\"mode\":\"GENERATE\",\"userPrompt\":\"write\",\"options\":" + options + "}";

        mvc.perform(generate(body)).andExpect(status().isBadRequest());

        roadmapService.verify();
        verifyNoInteractions(payment, repository, executor);
    }

    @Test
    void generationRefundsWhenTheModelFails() throws Exception {
        allowAuthoring("r1", "n1");
        when(executor.executeForText(any(), any())).thenThrow(new IllegalStateException("LLM down"));
        var debited = new java.util.concurrent.atomic.AtomicReference<String>();
        doAnswer(call -> { debited.set(call.getArgument(3)); return null; })
                .when(payment).consume(anyString(), anyString(), anyLong(), anyString(), anyString());
        when(mongo.findAndModify(any(org.springframework.data.mongodb.core.query.Query.class),
                any(org.springframework.data.mongodb.core.query.Update.class),
                any(org.springframework.data.mongodb.core.FindAndModifyOptions.class),
                eq(com.techmap.aiservice.entity.AiCreditCharge.class))).thenAnswer(call ->
                com.techmap.aiservice.entity.AiCreditCharge.builder().referenceId(debited.get()).userId("teacher-1")
                        .operation("op").amount(2).build());
        when(payment.refund(anyString(), anyString(), anyString(), anyString())).thenReturn(true);

        mvc.perform(generate(GENERATE_BODY)).andExpect(status().isInternalServerError());

        verify(payment).refund(eq("teacher-1"), startsWith("ai:node-generate:"), startsWith("refund:ai:node-generate:"), anyString());
    }

    @Test
    void generationHasNoWayToWriteTheRetrievalIndex() {
        assertThat(Arrays.stream(NodeScopeHandler.class.getDeclaredFields()).<Class<?>>map(Field::getType))
                .doesNotContain(IngestNodePublisher.class, DocumentIngestFactory.class, VectorStore.class);
    }

    @Test
    void theUnguardedTestEndpointsNoLongerExist() {
        for (String type : List.of("TestSendMessageController", "TestRoadmapGrpcController")) {
            org.assertj.core.api.Assertions
                    .assertThatThrownBy(() -> Class.forName("com.techmap.aiservice.controller." + type))
                    .isInstanceOf(ClassNotFoundException.class);
        }
    }

    // ---- helpers ----

    private MockHttpServletRequestBuilder summaryRequest(String verb) {
        return HttpMethod.GET.name().equals(verb) ? get("/node/summary/r1/n1")
                : post("/node/summary").contentType(MediaType.APPLICATION_JSON).content(SUMMARY_BODY);
    }

    private MockHttpServletRequestBuilder generate(String body) {
        return post("/ai").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private void allowSource(String text) {
        roadmapService.expect(requestTo(BASE + "chat-source")).andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer caller-token"))
                .andRespond(withSuccess("{\"code\":1000,\"result\":{\"roadmapId\":\"r1\",\"nodeId\":\"n1\",\"revision\":\"rev\","
                        + "\"plainText\":\"" + text + "\",\"nodeLabel\":\"Java\"}}", MediaType.APPLICATION_JSON));
    }

    private void allowAuthoring(String roadmapId, String nodeId) {
        roadmapService.expect(requestTo(BASE + "authoring-context")).andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer caller-token"))
                .andRespond(withSuccess("{\"code\":1000,\"result\":{\"roadmapId\":\"" + roadmapId + "\",\"nodeId\":\"" + nodeId
                        + "\",\"roadmapName\":\"Java Backend\",\"roadmapDescription\":\"Private plan\",\"nodeLabel\":\"Collections\"}}",
                        MediaType.APPLICATION_JSON));
    }
}
