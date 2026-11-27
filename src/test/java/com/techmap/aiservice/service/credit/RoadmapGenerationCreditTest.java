package com.techmap.aiservice.service.credit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.aiservice.controller.JobRetryController;
import com.techmap.aiservice.controller.JobStepController;
import com.techmap.aiservice.dto.request.AIRequest;
import com.techmap.aiservice.entity.AiCreditCharge;
import com.techmap.aiservice.entity.JobStep;
import com.techmap.aiservice.entity.RoadmapGenerationJob;
import com.techmap.aiservice.enums.EAIMode;
import com.techmap.aiservice.enums.EAIScope;
import com.techmap.aiservice.enums.GenerationJobStatus;
import com.techmap.aiservice.enums.StepStatus;
import com.techmap.aiservice.exception.AppException;
import com.techmap.aiservice.exception.ErrorCode;
import com.techmap.aiservice.repository.AiCreditChargeRepository;
import com.techmap.aiservice.repository.RoadmapGenerationJobRepository;
import com.techmap.aiservice.service.JobExecutionLockService;
import com.techmap.aiservice.service.JobStepService;
import com.techmap.aiservice.service.N8nCallbackService;
import com.techmap.aiservice.service.RoadmapGenerationJobService;
import com.techmap.aiservice.service.RoadmapGenerationPipeline;
import com.techmap.aiservice.service.aihandler.RoadmapScopeHandler;
import com.techmap.aiservice.utils.SecurityUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.RejectedExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Roadmap generation: every run is debited first and a FAILED run gives its credit back exactly once. */
@ExtendWith(MockitoExtension.class)
class RoadmapGenerationCreditTest {
    @Mock AiCreditChargeRepository chargeRepository;
    @Mock MongoTemplate mongo;
    @Mock PaymentCreditClient payment;
    @Mock RoadmapGenerationJobRepository jobRepository;
    @Mock RoadmapGenerationJobService jobService;
    @Mock JobExecutionLockService lockService;
    @Mock JobStepService jobStepService;
    @Mock RoadmapGenerationPipeline pipeline;
    @Mock SecurityUtils securityUtils;
    @Mock N8nCallbackService callbackService;
    @Mock RoadmapJobCredit jobCredit;

    private AiCreditGate gate;

    @BeforeEach
    void setup() {
        gate = new AiCreditGate(chargeRepository, mongo, payment, new AiCreditProperties());
    }

    // ---- job service hooks ----

    @Test
    void aFailedJobRefundsItsRunOnceEvenIfFailedIsWrittenTwice() {
        var job = RoadmapGenerationJob.builder().jobId("job_1").creditReference("ai:roadmap-generate:abc").build();
        when(jobRepository.findByJobId("job_1")).thenReturn(Optional.of(job));
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(AiCreditCharge.class)))
                .thenReturn(AiCreditCharge.builder().referenceId("ai:roadmap-generate:abc").userId("user-1")
                        .operation("roadmap-generate").amount(10).build(), (AiCreditCharge) null);
        when(payment.refund(anyString(), anyString(), anyString(), anyString())).thenReturn(true);
        var service = new RoadmapGenerationJobService(jobRepository, mongo, gate);

        service.updateJobError("job_1", "PIPELINE_QUEUE_FULL", "full");
        service.updateJobError("job_1", "N8N_TIMEOUT", "again");

        verify(payment, times(1)).refund("user-1", "ai:roadmap-generate:abc", "refund:ai:roadmap-generate:abc",
                "AI task failed: roadmap-generate");
        assertThat(job.getStatus()).isEqualTo(GenerationJobStatus.FAILED);
    }

    @Test
    void aCompletedJobKeepsItsDebit() {
        var job = RoadmapGenerationJob.builder().jobId("job_1").creditReference("ai:roadmap-generate:abc").build();
        when(jobRepository.findByJobId("job_1")).thenReturn(Optional.of(job));
        var service = new RoadmapGenerationJobService(jobRepository, mongo, gate);

        service.updateJobResult("job_1", Map.of("nodes", 3));

        verify(payment, never()).refund(anyString(), anyString(), anyString(), anyString());
        assertThat(job.getStatus()).isEqualTo(GenerationJobStatus.COMPLETED);
    }

    @Test
    void aJobCreatedBeforeMeteringHasNothingToRefund() {
        var legacy = RoadmapGenerationJob.builder().jobId("job_old").build();
        when(jobRepository.findByJobId("job_old")).thenReturn(Optional.of(legacy));
        var service = new RoadmapGenerationJobService(jobRepository, mongo, gate);

        service.updateJobError("job_old", "N8N_TIMEOUT", "late");

        verifyNoInteractions(payment, mongo);
    }

    @Test
    void failingToStartTheRefundNeverHidesTheFailedJob() {
        var job = RoadmapGenerationJob.builder().jobId("job_1").creditReference("ref").build();
        when(jobRepository.findByJobId("job_1")).thenReturn(Optional.of(job));
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(AiCreditCharge.class))).thenThrow(new IllegalStateException("mongo down"));
        var service = new RoadmapGenerationJobService(jobRepository, mongo, gate);

        service.updateJobError("job_1", "N8N_TIMEOUT", "late");

        assertThat(job.getStatus()).isEqualTo(GenerationJobStatus.FAILED);
    }

    // ---- first run ----

    @Test
    void theFirstRunIsDebitedBeforeTheJobExistsAndTheJobRemembersIt() {
        var handler = handler();
        when(securityUtils.getCurrentUserId()).thenReturn("user-1");
        when(lockService.acquireLock("user-1")).thenReturn(true);
        when(jobService.createJob(any(), any(), any(), any(), any())).thenReturn(
                RoadmapGenerationJob.builder().jobId("job_1").build());

        var response = handler.handle(generateRequest());

        assertThat(response.getData()).isNotNull();
        var order = inOrder(payment, jobService, pipeline);
        order.verify(payment).consume(eq("user-1"), eq("AI_GENERATION"), eq(10L),
                startsWith("ai:roadmap-generate:"), anyString());
        order.verify(jobService).createJob(any(), any(), any(), any(), any());
        order.verify(jobService).setCreditReference(eq("job_1"), startsWith("ai:roadmap-generate:"));
        order.verify(pipeline).execute(eq("job_1"), any());
    }

    @Test
    void withoutCreditNoJobIsCreatedAndTheLockIsReleased() {
        var handler = handler();
        when(securityUtils.getCurrentUserId()).thenReturn("user-1");
        when(lockService.acquireLock("user-1")).thenReturn(true);
        doThrow(new PaymentCreditException(PaymentCreditException.Kind.INSUFFICIENT, "no", null))
                .when(payment).consume(anyString(), anyString(), anyLong(), anyString(), anyString());

        assertThatThrownBy(() -> handler.handle(generateRequest())).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.AI_INSUFFICIENT_CREDITS));

        verify(jobService, never()).createJob(any(), any(), any(), any(), any());
        verifyNoInteractions(pipeline);
        verify(lockService).releaseLock("user-1");
    }

    @Test
    void aFullQueueMarksTheJobFailedWhichRefundsTheRun() {
        var handler = handler();
        when(securityUtils.getCurrentUserId()).thenReturn("user-1");
        when(lockService.acquireLock("user-1")).thenReturn(true);
        when(jobService.createJob(any(), any(), any(), any(), any())).thenReturn(
                RoadmapGenerationJob.builder().jobId("job_1").build());
        doThrow(new RejectedExecutionException("full")).when(pipeline).execute(eq("job_1"), any());

        assertThatThrownBy(() -> handler.handle(generateRequest())).isInstanceOf(RuntimeException.class);

        // updateJobError is the single place where a failed run is refunded (see the job service tests above).
        verify(jobService).updateJobError(eq("job_1"), anyString(), anyString());
    }

    @Test
    void ifTheJobCannotBeCreatedTheDebitIsReturned() {
        var handler = handler();
        when(securityUtils.getCurrentUserId()).thenReturn("user-1");
        when(lockService.acquireLock("user-1")).thenReturn(true);
        when(jobService.createJob(any(), any(), any(), any(), any())).thenThrow(new IllegalStateException("mongo"));
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(AiCreditCharge.class))).thenAnswer(call -> AiCreditCharge.builder().referenceId("r")
                .userId("user-1").operation("roadmap-generate").amount(10).build());
        when(payment.refund(anyString(), anyString(), anyString(), anyString())).thenReturn(true);

        assertThatThrownBy(() -> handler.handle(generateRequest())).isInstanceOf(IllegalStateException.class);

        verify(payment).refund(eq("user-1"), anyString(), anyString(), anyString());
        verify(lockService).releaseLock("user-1");
    }

    // ---- retries ----

    @Test
    void retryingAFailedJobDebitsANewRun() {
        var controller = retryController();
        stubFailedJob();
        when(lockService.acquireLock("user-1")).thenReturn(true);
        when(jobCredit.chargeRun("job_1", "user-1")).thenReturn("ai:roadmap-generate:retry-1");

        var response = controller.retryJob("job_1");

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        var order = inOrder(jobCredit, jobService, pipeline);
        order.verify(jobCredit).chargeRun("job_1", "user-1");
        order.verify(jobService).updateJobStatus("job_1", GenerationJobStatus.PROCESSING);
        order.verify(pipeline).execute(eq("job_1"), any());
    }

    @Test
    void retryWithoutCreditDoesNotRestartTheJobAndGivesItBack() {
        var controller = retryController();
        stubFailedJob();
        when(lockService.acquireLock("user-1")).thenReturn(true);
        when(jobCredit.chargeRun("job_1", "user-1")).thenThrow(new AppException(ErrorCode.AI_INSUFFICIENT_CREDITS));

        var response = controller.retryJob("job_1");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.PAYMENT_REQUIRED);
        verify(jobService).releaseClaim("job_1");
        verify(jobService, never()).updateJobStatus(anyString(), any());
        verifyNoInteractions(pipeline);
        verify(lockService).releaseLock("user-1");
    }

    @Test
    void retryingAStepDebitsANewRunAndIsRefusedWithoutCredit() {
        var controller = stepController();
        when(securityUtils.getCurrentUserId()).thenReturn("user-1");
        var job = RoadmapGenerationJob.builder().jobId("job_1").status(GenerationJobStatus.FAILED).build();
        when(jobService.getJobById("job_1", "user-1")).thenReturn(job);
        when(jobService.claimFailedJob("job_1")).thenReturn(true);
        var step = new JobStep();
        step.setStatus(StepStatus.FAILED);
        when(jobStepService.getStepByIdAndJobId("s1", "job_1")).thenReturn(step);
        when(jobCredit.chargeRun("job_1", "user-1")).thenThrow(new AppException(ErrorCode.AI_CREDIT_UNAVAILABLE));

        var response = controller.retryStep("job_1", "s1");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        verify(jobStepService, never()).resetStepsFrom(anyString(), anyInt());
        verifyNoInteractions(pipeline);
        verify(jobService).releaseClaim("job_1");
    }

    @Test
    void aSecondRetryOfTheSameJobIsRefusedAndNeverBilled() {
        stubFailedJob();
        when(jobService.claimFailedJob("job_1")).thenReturn(false);
        when(lockService.acquireLock("user-1")).thenReturn(true);

        assertThat(retryController().retryJob("job_1").getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        var step = new JobStep();
        step.setStatus(StepStatus.FAILED);
        when(jobStepService.getStepByIdAndJobId("s1", "job_1")).thenReturn(step);
        assertThat(stepController().retryStep("job_1", "s1").getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        verifyNoInteractions(jobCredit, pipeline);
        verify(lockService).releaseLock("user-1");
    }

    @Test
    void aStepRetryThatCannotBeQueuedFailsTheJobSoTheRunIsRefunded() {
        stubFailedJob();
        var step = new JobStep();
        step.setStatus(StepStatus.FAILED);
        step.setStepOrder(2);
        step.setStepType(com.techmap.aiservice.enums.StepType.STRUCTURE);
        when(jobStepService.getStepByIdAndJobId("s1", "job_1")).thenReturn(step);
        doThrow(new RejectedExecutionException("full")).when(pipeline).executeFrom(eq("job_1"), any(), anyInt(), any());

        assertThat(stepController().retryStep("job_1", "s1").getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        verify(jobService).updateJobError(eq("job_1"), anyString(), anyString());
    }

    @Test
    void onlyOneOfTwoClaimsOfAFailedJobSucceeds() {
        var result = mock(com.mongodb.client.result.UpdateResult.class);
        when(result.getModifiedCount()).thenReturn(1L, 0L);
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(RoadmapGenerationJob.class))).thenReturn(result);
        var service = new RoadmapGenerationJobService(jobRepository, mongo, gate);

        assertThat(service.claimFailedJob("job_1")).isTrue();
        assertThat(service.claimFailedJob("job_1")).isFalse();
    }

    // ---- helpers ----

    private RoadmapScopeHandler handler() {
        return new RoadmapScopeHandler(null, null, new ObjectMapper(), pipeline, jobService, lockService,
                jobStepService, securityUtils, gate);
    }

    private AIRequest generateRequest() {
        return AIRequest.builder().scope(EAIScope.ROADMAP).mode(EAIMode.GENERATE)
                .options(Map.of("topic", "Java")).build();
    }

    private JobRetryController retryController() {
        return new JobRetryController(jobService, pipeline, callbackService, securityUtils, lockService, jobCredit,
                jobStepService);
    }

    private JobStepController stepController() {
        return new JobStepController(jobStepService, jobService, pipeline, securityUtils, jobCredit);
    }

    private void stubFailedJob() {
        when(securityUtils.getCurrentUserId()).thenReturn("user-1");
        lenient().when(jobService.claimFailedJob("job_1")).thenReturn(true);
        when(jobService.getJobById("job_1", "user-1")).thenReturn(RoadmapGenerationJob.builder().jobId("job_1")
                .topic("Java").status(GenerationJobStatus.FAILED).retryCount(0).build());
    }
}
