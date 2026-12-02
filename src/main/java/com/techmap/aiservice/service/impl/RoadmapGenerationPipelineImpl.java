package com.techmap.aiservice.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.aiservice.dto.internal.RoadmapStructure;
import com.techmap.aiservice.dto.request.GenerateRoadmapRequest;
import com.techmap.aiservice.dto.response.N8nGenRoadmapResponse;
import com.techmap.aiservice.dto.response.N8nNodeResponse;
import com.techmap.aiservice.enums.N8nErrorCode;
import com.techmap.aiservice.enums.StepType;
import com.techmap.aiservice.service.AIChatExecutor;
import com.techmap.aiservice.service.JobExecutionLockService;
import com.techmap.aiservice.service.JobStepService;
import com.techmap.aiservice.service.N8nCallbackService;
import com.techmap.aiservice.service.PromptTemplateFactory;
import com.techmap.aiservice.service.RoadmapGenerationJobService;
import com.techmap.aiservice.service.RoadmapGenerationPipeline;
import com.techmap.aiservice.service.TavilySearchService;
import com.techmap.aiservice.service.layout.RoadmapLayoutArranger;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;
import java.util.stream.Collectors;

@Slf4j
@Service
public class RoadmapGenerationPipelineImpl implements RoadmapGenerationPipeline {

    private final TavilySearchService tavilySearchService;
    private final AIChatExecutor aiChatExecutor;
    private final PromptTemplateFactory promptTemplateFactory;
    private final RoadmapGenerationJobService jobService;
    private final JobStepService jobStepService;
    private final JobExecutionLockService lockService;
    private final N8nCallbackService callbackService;
    private final ObjectMapper objectMapper;
    private final int maxContentParallelism;

    public RoadmapGenerationPipelineImpl(TavilySearchService tavilySearchService,
                                         AIChatExecutor aiChatExecutor,
                                         PromptTemplateFactory promptTemplateFactory,
                                         RoadmapGenerationJobService jobService,
                                         JobStepService jobStepService,
                                         JobExecutionLockService lockService,
                                         N8nCallbackService callbackService,
                                         ObjectMapper objectMapper,
                                         @Value("${ai.content-expansion.max-parallel:5}") int maxContentParallelism) {
        this.tavilySearchService = tavilySearchService;
        this.aiChatExecutor = aiChatExecutor;
        this.promptTemplateFactory = promptTemplateFactory;
        this.jobService = jobService;
        this.jobStepService = jobStepService;
        this.lockService = lockService;
        this.callbackService = callbackService;
        this.objectMapper = objectMapper;
        this.maxContentParallelism = maxContentParallelism;
    }

    @Override
    @Async("roadmapPipelineExecutor")
    public void execute(String jobId, GenerateRoadmapRequest request) {
        executeInternal(jobId, request, 1, null);
    }

    @Override
    @Async("roadmapPipelineExecutor")
    public void executeFrom(String jobId, GenerateRoadmapRequest request, int fromStepOrder, Map<String, Object> stepInput) {
        executeInternal(jobId, request, fromStepOrder, stepInput);
    }

    private void executeInternal(String jobId, GenerateRoadmapRequest request, int fromStepOrder, Map<String, Object> resumeInput) {
        try {
            jobStepService.initSteps(jobId);
            String topic = request.getTopic();
            String description = request.getDescription() != null ? request.getDescription() : "";
            int maxNodes = request.getMaxNodes() != null ? request.getMaxNodes() : 15;

            // Stage 1: Research (20%)
            List<String> researchResults;
            if (fromStepOrder <= StepType.RESEARCH.getOrder()) {
                jobStepService.startStep(jobId, StepType.RESEARCH, Map.of("topic", topic, "description", description));
                researchResults = tavilySearchService.search(topic + " " + description);
                Map<String, Object> researchOutput = new HashMap<>();
                researchOutput.put("results", researchResults);
                jobStepService.completeStep(jobId, StepType.RESEARCH, researchOutput);
            } else {
                @SuppressWarnings("unchecked")
                List<String> cachedResults = (List<String>) ((Map<?, ?>) resumeInput).get("results");
                researchResults = cachedResults != null ? cachedResults : java.util.Collections.emptyList();
            }
            callbackService.publishProgressEvent(jobId, "research", 20);
            log.info("job={}, stage=research, results={}", jobId, researchResults.size());

            // Stage 2: Structure (40%)
            RoadmapStructure structure;
            Map<String, Object> structureInput = Map.of("topic", topic, "description", description, "maxNodes", maxNodes, "research", researchResults);
            if (fromStepOrder <= StepType.STRUCTURE.getOrder()) {
                jobStepService.startStep(jobId, StepType.STRUCTURE, structureInput);
                try {
                    String structurePrompt = promptTemplateFactory.buildRoadmapStructurePrompt();
                    String researchContext = researchResults.isEmpty()
                            ? "No external research available."
                            : String.join("\n", researchResults);
                    String userMessage = buildStructureUserMessage(topic, description, maxNodes, researchContext);
                    structure = aiChatExecutor.executeForEntity(structurePrompt, userMessage, RoadmapStructure.class);
                    Map<String, Object> structureOutput = new HashMap<>();
                    structureOutput.put("topics", structure.getTopics());
                    jobStepService.completeStep(jobId, StepType.STRUCTURE, structureOutput);
                } catch (HttpClientErrorException.TooManyRequests e) {
                    log.error("job={}, stage=structure, error=OPENAI_RATE_LIMIT: {}", jobId, e.getMessage());
                    jobStepService.failStep(jobId, StepType.STRUCTURE, N8nErrorCode.OPENAI_RATE_LIMIT.name(), e.getMessage());
                    failJob(jobId, N8nErrorCode.OPENAI_RATE_LIMIT, e);
                    return;
                } catch (HttpServerErrorException e) {
                    log.error("job={}, stage=structure, error=OPENAI_SERVER_ERROR: {}", jobId, e.getMessage());
                    jobStepService.failStep(jobId, StepType.STRUCTURE, N8nErrorCode.OPENAI_SERVER_ERROR.name(), e.getMessage());
                    failJob(jobId, N8nErrorCode.OPENAI_SERVER_ERROR, e);
                    return;
                } catch (ResourceAccessException e) {
                    log.error("job={}, stage=structure, error=OPENAI_TIMEOUT: {}", jobId, e.getMessage());
                    jobStepService.failStep(jobId, StepType.STRUCTURE, N8nErrorCode.OPENAI_TIMEOUT.name(), e.getMessage());
                    failJob(jobId, N8nErrorCode.OPENAI_TIMEOUT, e);
                    return;
                } catch (Exception e) {
                    log.error("job={}, stage=structure, error={}", jobId, e.getMessage(), e);
                    jobStepService.failStep(jobId, StepType.STRUCTURE, N8nErrorCode.PARSE_ERROR.name(), e.getMessage());
                    failJob(jobId, N8nErrorCode.PARSE_ERROR, e);
                    return;
                }
            } else {
                structure = objectMapper.convertValue(resumeInput, RoadmapStructure.class);
            }
            callbackService.publishProgressEvent(jobId, "structure", 40);
            log.info("job={}, stage=structure, topics={}", jobId,
                    structure.getTopics() != null ? structure.getTopics().size() : 0);

            // Stage 3: Layout (65%)
            N8nGenRoadmapResponse layout;
            if (fromStepOrder <= StepType.LAYOUT.getOrder()) {
                jobStepService.startStep(jobId, StepType.LAYOUT, Map.of("structure", structure));
                try {
                    String layoutPrompt = promptTemplateFactory.buildRoadmapLayoutPrompt();
                    String structureJson = objectMapper.writeValueAsString(structure);
                    layout = aiChatExecutor.executeForEntity(layoutPrompt, structureJson, N8nGenRoadmapResponse.class);
                    RoadmapLayoutArranger.arrange(layout);
                    Map<String, Object> layoutOutput = new HashMap<>();
                    layoutOutput.put("nodes", layout.getNodes());
                    layoutOutput.put("edges", layout.getEdges());
                    jobStepService.completeStep(jobId, StepType.LAYOUT, layoutOutput);
                } catch (JsonProcessingException e) {
                    log.error("job={}, stage=layout, error=JSON serialization failed: {}", jobId, e.getMessage(), e);
                    jobStepService.failStep(jobId, StepType.LAYOUT, N8nErrorCode.PARSE_ERROR.name(), e.getMessage());
                    failJob(jobId, N8nErrorCode.PARSE_ERROR, e);
                    return;
                } catch (HttpClientErrorException.TooManyRequests e) {
                    log.error("job={}, stage=layout, error=OPENAI_RATE_LIMIT: {}", jobId, e.getMessage());
                    jobStepService.failStep(jobId, StepType.LAYOUT, N8nErrorCode.OPENAI_RATE_LIMIT.name(), e.getMessage());
                    failJob(jobId, N8nErrorCode.OPENAI_RATE_LIMIT, e);
                    return;
                } catch (HttpServerErrorException e) {
                    log.error("job={}, stage=layout, error=OPENAI_SERVER_ERROR: {}", jobId, e.getMessage());
                    jobStepService.failStep(jobId, StepType.LAYOUT, N8nErrorCode.OPENAI_SERVER_ERROR.name(), e.getMessage());
                    failJob(jobId, N8nErrorCode.OPENAI_SERVER_ERROR, e);
                    return;
                } catch (ResourceAccessException e) {
                    log.error("job={}, stage=layout, error=OPENAI_TIMEOUT: {}", jobId, e.getMessage());
                    jobStepService.failStep(jobId, StepType.LAYOUT, N8nErrorCode.OPENAI_TIMEOUT.name(), e.getMessage());
                    failJob(jobId, N8nErrorCode.OPENAI_TIMEOUT, e);
                    return;
                } catch (Exception e) {
                    log.error("job={}, stage=layout, error={}", jobId, e.getMessage(), e);
                    jobStepService.failStep(jobId, StepType.LAYOUT, N8nErrorCode.PARSE_ERROR.name(), e.getMessage());
                    failJob(jobId, N8nErrorCode.PARSE_ERROR, e);
                    return;
                }
            } else {
                layout = objectMapper.convertValue(resumeInput, N8nGenRoadmapResponse.class);
            }
            callbackService.publishProgressEvent(jobId, "layout", 65);
            log.info("job={}, stage=layout, nodes={}", jobId,
                    layout.getNodes() != null ? layout.getNodes().size() : 0);

            // Validate layout output
            if (layout.getNodes() == null || layout.getNodes().isEmpty()
                    || layout.getNodes().stream().noneMatch(n -> "TOPIC_NODE".equals(n.getNodeType()))) {
                log.error("job={}, stage=layout, error=EMPTY_STRUCTURE — no TOPIC_NODE found", jobId);
                jobStepService.failStep(jobId, StepType.LAYOUT, N8nErrorCode.EMPTY_STRUCTURE.name(), "Layout returned no TOPIC_NODE nodes");
                failJob(jobId, N8nErrorCode.EMPTY_STRUCTURE,
                        new RuntimeException("Layout returned no TOPIC_NODE nodes"));
                return;
            }

            // Stage 4: Content Expansion (90%)
            if (fromStepOrder <= StepType.CONTENT_EXPANSION.getOrder()) {
                List<N8nNodeResponse> topicNodes = layout.getNodes().stream()
                        .filter(n -> "TOPIC_NODE".equals(n.getNodeType()))
                        .collect(Collectors.toList());
                jobStepService.startStep(jobId, StepType.CONTENT_EXPANSION, Map.of("topicNodeCount", topicNodes.size()));
                try {
                    expandNodeContent(jobId, layout);
                    Map<String, Object> contentOutput = new HashMap<>();
                    contentOutput.put("expandedNodes", topicNodes.size());
                    jobStepService.completeStep(jobId, StepType.CONTENT_EXPANSION, contentOutput);
                } catch (Exception e) {
                    log.error("job={}, stage=content, error={}", jobId, e.getMessage(), e);
                    jobStepService.failStep(jobId, StepType.CONTENT_EXPANSION, N8nErrorCode.PARSE_ERROR.name(), e.getMessage());
                    failJob(jobId, N8nErrorCode.PARSE_ERROR, e);
                    return;
                }
            }
            callbackService.publishProgressEvent(jobId, "content", 90);

            // Stage 5: Complete (100%)
            // Numbered only now so that content expansion is prompted with the plain topic titles.
            RoadmapLayoutArranger.numberSteps(layout);
            Map<String, Object> resultMap = objectMapper.convertValue(layout, Map.class);
            jobService.updateJobResult(jobId, resultMap);
            callbackService.publishTerminalEvent(jobId, true, null);
            callbackService.publishGenerationCompletedEvent(jobId);
            callbackService.publishProgressEvent(jobId, "complete", 100);
            log.info("job={}, pipeline completed successfully", jobId);
        } catch (Exception e) {
            log.error("job={}, pipeline unexpected error: {}", jobId, e.getMessage(), e);
            failJob(jobId, N8nErrorCode.UNKNOWN_ERROR, e);
        } finally {
            try {
                var job = jobService.getJobByIdInternal(jobId);
                lockService.releaseLock(job.getUserId());
            } catch (Exception e) {
                log.warn("Failed to release lock for job {}: {}", jobId, e.getMessage());
            }
        }
    }

    private String buildStructureUserMessage(String topic, String description, int maxNodes, String research) {
        return String.format(
                "========================\n"
                        + "INPUT CONTEXT\n"
                        + "========================\n\n"
                        + "Topic: %s\n"
                        + "Description: %s\n"
                        + "Maximum Topics Allowed: %d\n\n"
                        + "External Research Summary:\n%s\n",
                topic, description, maxNodes, research);
    }

    private void expandNodeContent(String jobId, N8nGenRoadmapResponse layout) throws Exception {
        List<N8nNodeResponse> topicNodes = layout.getNodes().stream()
                .filter(n -> "TOPIC_NODE".equals(n.getNodeType()))
                .collect(Collectors.toList());

        Semaphore semaphore = new Semaphore(maxContentParallelism);
        CompletableFuture<?>[] futures = topicNodes.stream()
                .map(node -> CompletableFuture.runAsync(() -> {
                    try {
                        semaphore.acquire();
                        String expansionPrompt = promptTemplateFactory.buildNodeContentExpansionPrompt();
                        String nodeMsg = String.format(
                                "Node:\nLabel: %s\nNodeId: %s\n\nTask:\nExpand the explanation for beginners.",
                                node.getLabel(), node.getNodeId());
                        NodeContent content = aiChatExecutor.executeForEntity(
                                expansionPrompt, nodeMsg, NodeContent.class);
                        if (content != null && content.getContent() != null) {
                            node.setContent(content.getContent());
                        }
                    } catch (Exception e) {
                        log.warn("job={}, stage=content, nodeId={}, error={} — keeping original content",
                                jobId, node.getNodeId(), e.getMessage());
                    } finally {
                        semaphore.release();
                    }
                }))
                .toArray(CompletableFuture[]::new);

        CompletableFuture.allOf(futures).join();
    }

    private void failJob(String jobId, N8nErrorCode errorCode, Exception e) {
        jobService.updateJobError(jobId, errorCode.getValue(), e.getMessage());
        callbackService.publishTerminalEvent(jobId, false, errorCode.getValue());
        log.error("job={}, stage=failed, errorCode={}, error={}", jobId, errorCode.getValue(), e.getMessage());
    }

    @lombok.Data
    @lombok.NoArgsConstructor
    private static class NodeContent {
        private String nodeId;
        private String content;
    }
}
