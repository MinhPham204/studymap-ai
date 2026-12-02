package com.techmap.aiservice.service.aihandler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.aiservice.dto.request.AIRequest;
import com.techmap.aiservice.dto.request.ChatRoadmapRequest;
import com.techmap.aiservice.dto.request.GenerateRoadmapRequest;
import com.techmap.aiservice.dto.response.AIResponse;
import com.techmap.aiservice.dto.response.GenerationJobResponse;
import com.techmap.aiservice.dto.response.QuestionListResponseDto;
import com.techmap.aiservice.dto.response.QuestionResponseDto;
import com.techmap.aiservice.entity.RoadmapGenerationJob;
import com.techmap.aiservice.entity.quiz.QuestionList;
import com.techmap.aiservice.enums.EAIMode;
import com.techmap.aiservice.enums.EAIScope;
import com.techmap.aiservice.enums.GenerationJobStatus;
import com.techmap.aiservice.enums.N8nErrorCode;
import com.techmap.aiservice.mapper.QuestionMapper;
import com.techmap.aiservice.service.AIChatExecutor;
import com.techmap.aiservice.service.AIScopeHandler;
import com.techmap.aiservice.service.JobExecutionLockService;
import com.techmap.aiservice.service.JobStepService;
import com.techmap.aiservice.service.PromptTemplateFactory;
import com.techmap.aiservice.service.RoadmapGenerationJobService;
import com.techmap.aiservice.service.RoadmapGenerationPipeline;
import com.techmap.aiservice.utils.SecurityUtils;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import java.util.stream.Collectors;

@Slf4j
@Component
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class RoadmapScopeHandler implements AIScopeHandler {

    PromptTemplateFactory promptTemplateFactory;
    AIChatExecutor aiChatExecutor;
    ObjectMapper objectMapper;
    RoadmapGenerationPipeline pipeline;
    RoadmapGenerationJobService jobService;
    JobExecutionLockService lockService;
    JobStepService jobStepService;
    SecurityUtils securityUtils;
    com.techmap.aiservice.service.credit.AiCreditGate creditGate;

    public RoadmapScopeHandler(PromptTemplateFactory promptTemplateFactory,
                                AIChatExecutor aiChatExecutor,
                                ObjectMapper objectMapper,
                                RoadmapGenerationPipeline pipeline,
                                RoadmapGenerationJobService jobService,
                                JobExecutionLockService lockService,
                                JobStepService jobStepService,
                                SecurityUtils securityUtils,
                                com.techmap.aiservice.service.credit.AiCreditGate creditGate) {
        this.promptTemplateFactory = promptTemplateFactory;
        this.aiChatExecutor = aiChatExecutor;
        this.objectMapper = objectMapper;
        this.pipeline = pipeline;
        this.jobService = jobService;
        this.lockService = lockService;
        this.jobStepService = jobStepService;
        this.securityUtils = securityUtils;
        this.creditGate = creditGate;
    }

    @Override
    public EAIScope getScope() {
        return EAIScope.ROADMAP;
    }

    @Override
    public AIResponse handle(AIRequest request) {
        if (request.getMode() == EAIMode.QUIZ) {
            return genRoadmapQuizHandler(request);
        } else if (request.getMode() == EAIMode.GENERATE) {
            return genRoadmapHandler(request);
        }
        return null;
    }

    private AIResponse genRoadmapQuizHandler(AIRequest request) {
        ChatRoadmapRequest options = objectMapper.convertValue(request.getOptions(), ChatRoadmapRequest.class);
        String systemPrompt = promptTemplateFactory.buildGenRoadmapQuizPrompt();
        String userMessage = String.format(
                "Hãy tạo 10 câu hỏi trắc nghiệm tiếng Việt (4 lựa chọn) về chủ đề: %s. Đảm"
                + " bảo các câu hỏi có độ khó trung bình.", options.getTitle());

        QuestionList questions = creditGate.run(com.techmap.aiservice.service.credit.AiCreditOperation.ROADMAP_QUIZ, 1,
                () -> aiChatExecutor.executeForEntity(systemPrompt, userMessage, QuestionList.class));
        List<QuestionResponseDto> questionResponseDtos = questions.getQuestions().stream()
                .map(QuestionMapper::toQuestionListResponseDto)
                .collect(Collectors.toList());

        return AIResponse.builder()
                .scope(EAIScope.ROADMAP)
                .mode(EAIMode.QUIZ)
                .data(questionResponseDtos)
                .build();
    }

    private AIResponse genRoadmapHandler(AIRequest request) {
        if (request.getOptions() == null) {
            throw new IllegalArgumentException("options field is required for ROADMAP GENERATE requests");
        }
        GenerateRoadmapRequest generateRequest = objectMapper.convertValue(request.getOptions(), GenerateRoadmapRequest.class);
        if (generateRequest == null || generateRequest.getTopic() == null) {
            throw new IllegalArgumentException("options.topic is required");
        }

        String userId = securityUtils.getCurrentUserId();

        if (!lockService.acquireLock(userId)) {
            throw new IllegalStateException(N8nErrorCode.USER_JOB_ALREADY_RUNNING.name());
        }

        // Debit before the job exists: a user without credit never gets a job, and nothing is dispatched unpaid.
        String creditReference = creditGate.newReference(
                com.techmap.aiservice.service.credit.AiCreditOperation.ROADMAP_GENERATE, userId);
        try {
            creditGate.charge(userId, com.techmap.aiservice.service.credit.AiCreditOperation.ROADMAP_GENERATE, 1, creditReference);
        } catch (RuntimeException refused) {
            lockService.releaseLock(userId);
            throw refused;
        }

        RoadmapGenerationJob job;
        try {
            job = jobService.createJob(
                    userId,
                    generateRequest.getTopic(),
                    generateRequest.getDescription(),
                    generateRequest.getMaxNodes(),
                    generateRequest.getRoadmapCategoryId());
            jobService.setCreditReference(job.getJobId(), creditReference);
        } catch (RuntimeException failure) {
            creditGate.refund(creditReference);
            lockService.releaseLock(userId);
            throw failure;
        }

        String jobId = job.getJobId();
        try {
            jobService.updateJobStatus(jobId, GenerationJobStatus.PROCESSING);
            pipeline.execute(jobId, generateRequest);
            log.info("Submitted pipeline execution job={}", jobId);
        } catch (RejectedExecutionException e) {
            log.error("Pipeline queue full for job={}", jobId, e);
            lockService.releaseLock(userId);
            jobService.updateJobError(jobId, N8nErrorCode.PIPELINE_QUEUE_FULL.name(), "Pipeline queue is full. Try again later.");
            throw new RuntimeException("Pipeline queue is full. Please try again later.", e);
        }

        GenerationJobResponse response = GenerationJobResponse.builder()
                .jobId(jobId)
                .statusUrl("/ai/jobs/" + jobId)
                .streamUrl("/ai/jobs/" + jobId + "/stream")
                .createdAt(job.getCreatedAt())
                .build();

        return AIResponse.builder()
                .scope(EAIScope.ROADMAP)
                .mode(EAIMode.GENERATE)
                .data(response)
                .build();
    }
}
