package com.techmap.aiservice.controller;

import com.techmap.aiservice.dto.ApiResponse;
import com.techmap.aiservice.dto.request.GenerateRoadmapRequest;
import com.techmap.aiservice.dto.response.JobStepDto;
import com.techmap.aiservice.entity.JobStep;
import com.techmap.aiservice.entity.RoadmapGenerationJob;
import com.techmap.aiservice.enums.GenerationJobStatus;
import com.techmap.aiservice.enums.N8nErrorCode;
import com.techmap.aiservice.enums.StepStatus;
import com.techmap.aiservice.service.JobStepService;
import com.techmap.aiservice.service.RoadmapGenerationJobService;
import com.techmap.aiservice.service.RoadmapGenerationPipeline;
import com.techmap.aiservice.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@RestController
@RequestMapping("/jobs")
@RequiredArgsConstructor
public class JobStepController {

    private final JobStepService jobStepService;
    private final RoadmapGenerationJobService jobService;
    private final RoadmapGenerationPipeline pipeline;
    private final SecurityUtils securityUtils;

    @PostMapping("/{jobId}/steps/{stepId}/retry")
    public ResponseEntity<?> retryStep(@PathVariable String jobId, @PathVariable String stepId) {
        String userId = securityUtils.getCurrentUserId();

        RoadmapGenerationJob job;
        try {
            job = jobService.getJobById(jobId, userId);
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.builder().message("Access denied").build());
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiResponse.builder().message("Job not found").build());
        }

        if (job.getStatus() != GenerationJobStatus.FAILED) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiResponse.builder()
                            .message(N8nErrorCode.JOB_NOT_RETRYABLE.name())
                            .build());
        }

        JobStep step = jobStepService.getStepByIdAndJobId(stepId, jobId);
        if (step.getStatus() != StepStatus.FAILED) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiResponse.builder()
                            .message(N8nErrorCode.STEP_NOT_RETRYABLE.name())
                            .build());
        }
        if (step.isAcknowledged()) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiResponse.builder()
                            .message(N8nErrorCode.STEP_ALREADY_ACKNOWLEDGED.name())
                            .build());
        }

        jobStepService.resetStepsFrom(jobId, step.getStepOrder());
        jobService.updateJobStatus(jobId, GenerationJobStatus.PROCESSING);

        GenerateRoadmapRequest request = GenerateRoadmapRequest.builder()
                .topic(job.getTopic())
                .description(job.getDescription())
                .maxNodes(job.getMaxNodes())
                .roadmapCategoryId(job.getRoadmapCategoryId())
                .build();

        pipeline.executeFrom(jobId, request, step.getStepOrder(), step.getInput());

        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ApiResponse.builder()
                        .message("Step retry initiated")
                        .result(java.util.Map.of("jobId", jobId, "stepId", stepId, "fromStep", step.getStepType().name()))
                        .build());
    }

    @PostMapping("/{jobId}/steps/{stepId}/acknowledge")
    public ResponseEntity<?> acknowledgeStep(@PathVariable String jobId, @PathVariable String stepId) {
        String userId = securityUtils.getCurrentUserId();

        try {
            jobService.getJobById(jobId, userId);
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.builder().message("Access denied").build());
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiResponse.builder().message("Job not found").build());
        }

        JobStep step = jobStepService.getStepByIdAndJobId(stepId, jobId);
        if (step.getStatus() != StepStatus.FAILED) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiResponse.builder()
                            .message(N8nErrorCode.STEP_NOT_RETRYABLE.name())
                            .build());
        }

        jobStepService.acknowledgeStep(stepId, jobId);

        return ResponseEntity.ok(ApiResponse.builder()
                .message("Step acknowledged")
                .result(java.util.Map.of("stepId", stepId, "acknowledged", true))
                .build());
    }

    @GetMapping("/{jobId}/steps")
    public ResponseEntity<?> getSteps(@PathVariable String jobId) {
        String userId = securityUtils.getCurrentUserId();

        try {
            jobService.getJobById(jobId, userId);
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.builder().message("Access denied").build());
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiResponse.builder().message("Job not found").build());
        }

        List<JobStepDto> steps = jobStepService.getSteps(jobId).stream()
                .map(s -> JobStepDto.builder()
                        .stepId(s.getId())
                        .stepType(s.getStepType())
                        .stepOrder(s.getStepOrder())
                        .status(s.getStatus())
                        .acknowledged(s.isAcknowledged())
                        .errorCode(s.getErrorCode())
                        .errorMessage(s.getErrorMessage())
                        .startedAt(s.getStartedAt())
                        .completedAt(s.getCompletedAt())
                        .build())
                .collect(Collectors.toList());

        return ResponseEntity.ok(ApiResponse.builder()
                .message("success")
                .result(steps)
                .build());
    }

    @GetMapping("/{jobId}/steps/{stepId}")
    public ResponseEntity<?> getStep(@PathVariable String jobId, @PathVariable String stepId) {
        String userId = securityUtils.getCurrentUserId();

        try {
            jobService.getJobById(jobId, userId);
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.builder().message("Access denied").build());
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiResponse.builder().message("Job not found").build());
        }

        JobStep step = jobStepService.getStepByIdAndJobId(stepId, jobId);
        JobStepDto dto = JobStepDto.builder()
                .stepId(step.getId())
                .stepType(step.getStepType())
                .stepOrder(step.getStepOrder())
                .status(step.getStatus())
                .acknowledged(step.isAcknowledged())
                .errorCode(step.getErrorCode())
                .errorMessage(step.getErrorMessage())
                .startedAt(step.getStartedAt())
                .completedAt(step.getCompletedAt())
                .build();

        return ResponseEntity.ok(ApiResponse.builder()
                .message("success")
                .result(dto)
                .build());
    }
}
