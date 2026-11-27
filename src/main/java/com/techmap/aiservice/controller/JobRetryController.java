package com.techmap.aiservice.controller;

import com.techmap.aiservice.dto.ApiResponse;
import com.techmap.aiservice.dto.request.GenerateRoadmapRequest;
import com.techmap.aiservice.dto.response.GenerationJobResponse;
import com.techmap.aiservice.entity.RoadmapGenerationJob;
import com.techmap.aiservice.enums.GenerationJobStatus;
import com.techmap.aiservice.enums.N8nErrorCode;
import com.techmap.aiservice.service.JobExecutionLockService;
import com.techmap.aiservice.service.JobStepService;
import com.techmap.aiservice.service.N8nCallbackService;
import com.techmap.aiservice.service.RoadmapGenerationJobService;
import com.techmap.aiservice.service.RoadmapGenerationPipeline;
import com.techmap.aiservice.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.concurrent.RejectedExecutionException;

@Slf4j
@RestController
@RequestMapping("/jobs")
@RequiredArgsConstructor
public class JobRetryController {

    private final RoadmapGenerationJobService jobService;
    private final RoadmapGenerationPipeline pipeline;
    private final N8nCallbackService callbackService;
    private final SecurityUtils securityUtils;
    private final JobExecutionLockService lockService;
    private final com.techmap.aiservice.service.credit.RoadmapJobCredit jobCredit;
    private final JobStepService jobStepService;

    @PostMapping("/{jobId}/retry")
    public ResponseEntity<?> retryJob(@PathVariable String jobId) {
        String userId = securityUtils.getCurrentUserId();

        // Verify job exists and belongs to user
        RoadmapGenerationJob existing;
        try {
            existing = jobService.getJobById(jobId, userId);
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.builder().message("Access denied").build());
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiResponse.builder().message("Job not found").build());
        }

        // Check if job is in FAILED state
        if (existing.getStatus() != null
                && GenerationJobStatus.FAILED != existing.getStatus()) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiResponse.builder()
                            .message(N8nErrorCode.JOB_NOT_RETRYABLE.name())
                            .build());
        }

        // Check lock
        if (!lockService.acquireLock(userId)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiResponse.builder()
                            .message(N8nErrorCode.USER_JOB_ALREADY_RUNNING.name())
                            .build());
        }

        // Claim the job before billing so a concurrent job or step retry cannot be billed for the same run.
        if (!jobService.claimFailedJob(jobId)) {
            lockService.releaseLock(userId);
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiResponse.builder()
                            .message(N8nErrorCode.JOB_NOT_RETRYABLE.name())
                            .build());
        }

        // A retry is a new run: debit it before anything restarts. The failed run was already refunded.
        String creditReference;
        try {
            creditReference = jobCredit.chargeRun(jobId, userId);
        } catch (RuntimeException failure) {
            jobService.releaseClaim(jobId);
            lockService.releaseLock(userId);
            if (failure instanceof com.techmap.aiservice.exception.AppException refused) {
                return com.techmap.aiservice.service.credit.RoadmapJobCredit.refusal(refused);
            }
            throw failure;
        }

        // Reset job to PROCESSING
        try {
            jobService.updateJobStatus(jobId, GenerationJobStatus.PROCESSING);
        } catch (Exception e) {
            jobCredit.refundRun(creditReference);
            jobService.releaseClaim(jobId);
            lockService.releaseLock(userId);
            log.error("Failed to reset job {} for retry: {}", jobId, e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiResponse.builder().message("Failed to reset job").build());
        }

        // Reset all steps to PENDING and clear previous step results
        try {
            jobStepService.resetStepsFrom(jobId, 1);
        } catch (Exception e) {
            log.warn("Failed to reset steps for job {}: {}", jobId, e.getMessage());
        }

        // Increment retry count
        jobService.incrementRetryCount(jobId);

        // Re-dispatch to pipeline with same jobId
        try {
            GenerateRoadmapRequest redispatchRequest = GenerateRoadmapRequest.builder()
                    .topic(existing.getTopic())
                    .description(existing.getDescription())
                    .maxNodes(existing.getMaxNodes())
                    .roadmapCategoryId(existing.getRoadmapCategoryId())
                    .build();

            pipeline.execute(jobId, redispatchRequest);
            log.info("Re-dispatched job={} to pipeline, retryCount={}", jobId,
                    existing.getRetryCount() != null ? existing.getRetryCount() : 0);
        } catch (RejectedExecutionException e) {
            log.error("Pipeline queue full for job={}", jobId, e);
            callbackService.markJobFailed(jobId, N8nErrorCode.PIPELINE_QUEUE_FULL.getValue(), "Pipeline queue is full");
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiResponse.builder().message(N8nErrorCode.PIPELINE_QUEUE_FULL.getValue()).build());
        } catch (Exception e) {
            log.error("Pipeline re-dispatch failed for job={}: {}", jobId, e.getMessage());
            callbackService.markJobFailed(jobId, N8nErrorCode.N8N_DISPATCH_FAILED.getValue(), e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiResponse.builder().message("Failed to re-dispatch job").build());
        }

        GenerationJobResponse response = GenerationJobResponse.builder()
                .jobId(jobId)
                .statusUrl("/ai/jobs/" + jobId)
                .streamUrl("/ai/jobs/" + jobId + "/stream")
                .createdAt(existing.getCreatedAt())
                .build();

        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ApiResponse.builder().message("success").result(response).build());
    }
}
