package com.techmap.aiservice.controller;

import com.techmap.aiservice.dto.ApiResponse;
import com.techmap.aiservice.dto.response.JobStepDto;
import com.techmap.aiservice.dto.response.JobStatusResponse;
import com.techmap.aiservice.entity.JobStep;
import com.techmap.aiservice.entity.RoadmapGenerationJob;
import com.techmap.aiservice.enums.GenerationJobStatus;
import com.techmap.aiservice.service.JobStepService;
import com.techmap.aiservice.service.RoadmapGenerationJobService;
import com.techmap.aiservice.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@RestController
@RequestMapping("/jobs")
@RequiredArgsConstructor
public class JobStatusController {
    private final RoadmapGenerationJobService jobService;
    private final JobStepService jobStepService;
    private final SecurityUtils securityUtils;

    @GetMapping("/{jobId}")
    public ResponseEntity<?> getJobStatus(@PathVariable String jobId) {
        try {
            String userId = securityUtils.getCurrentUserId();
            RoadmapGenerationJob job = jobService.getJobById(jobId, userId);
            JobStatusResponse response = convertToResponse(job);
            return ResponseEntity.ok(ApiResponse.builder()
                    .message("success")
                    .result(response)
                    .build());
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(ApiResponse.builder()
                    .message("Access denied")
                    .build());
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(404).body(ApiResponse.builder()
                    .message("Job not found")
                    .build());
        } catch (Exception e) {
            log.error("Error fetching job status for {}", jobId, e);
            return ResponseEntity.status(500).body(ApiResponse.builder()
                    .message("Internal server error")
                    .build());
        }
    }

    @GetMapping
    public ResponseEntity<?> getUserJobs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) String status) {
        try {
            String userId = securityUtils.getCurrentUserId();
            Pageable pageable = PageRequest.of(page, limit,
                    Sort.by(Sort.Direction.DESC, "createdAt"));

            Page<RoadmapGenerationJob> jobs;
            if (status != null && !status.isEmpty()) {
                GenerationJobStatus jobStatus = GenerationJobStatus.fromValue(status);
                jobs = jobService.getUserJobsByStatus(userId, jobStatus, pageable);
            } else {
                jobs = jobService.getUserJobs(userId, pageable);
            }

            var response = new java.util.HashMap<>();
            response.put("jobs", jobs.getContent().stream()
                    .map(this::convertToResponse)
                    .collect(Collectors.toList()));
            response.put("total", jobs.getTotalElements());
            response.put("limit", limit);
            response.put("page", page);

            return ResponseEntity.ok(ApiResponse.builder()
                    .message("success")
                    .result(response)
                    .build());
        } catch (Exception e) {
            log.error("Error fetching user jobs", e);
            return ResponseEntity.status(500).body(ApiResponse.builder()
                    .message("Internal server error")
                    .build());
        }
    }

    private JobStatusResponse convertToResponse(RoadmapGenerationJob job) {
        JobStatusResponse.JobStatusResponseBuilder builder = JobStatusResponse.builder()
                .jobId(job.getJobId())
                .status(job.getStatus() != null ? job.getStatus().getValue() : null)
                .progress(job.getProgress() != null ? job.getProgress() : 0)
                .createdAt(job.getCreatedAt())
                .updatedAt(job.getUpdatedAt());

        if (job.getCompletedAt() != null) {
            builder.completedAt(job.getCompletedAt());
        }

        if (job.getResult() != null) {
            builder.data(job.getResult());
        }

        if (job.getErrorCode() != null) {
            builder.errorCode(job.getErrorCode());
            builder.errorMessage(job.getErrorMessage());
            builder.retryCount(job.getRetryCount() != null ? job.getRetryCount() : 0);
        }

        List<JobStep> steps = jobStepService.getSteps(job.getJobId());
        builder.steps(steps.stream()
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
                .collect(java.util.stream.Collectors.toList()));

        return builder.build();
    }
}
