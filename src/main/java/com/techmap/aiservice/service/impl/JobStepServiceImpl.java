package com.techmap.aiservice.service.impl;

import com.techmap.aiservice.entity.JobStep;
import com.techmap.aiservice.enums.StepStatus;
import com.techmap.aiservice.enums.StepType;
import com.techmap.aiservice.repository.JobStepRepository;
import com.techmap.aiservice.service.JobStepService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class JobStepServiceImpl implements JobStepService {

    JobStepRepository jobStepRepository;

    @Override
    public void initSteps(String jobId) {
        List<JobStep> existing = jobStepRepository.findByJobIdOrderByStepOrderAsc(jobId);
        if (!existing.isEmpty()) {
            log.debug("Steps already exist for job {}, skipping init", jobId);
            return;
        }
        for (StepType type : StepType.values()) {
            JobStep step = JobStep.builder()
                    .jobId(jobId)
                    .stepOrder(type.getOrder())
                    .stepType(type)
                    .status(StepStatus.PENDING)
                    .acknowledged(false)
                    .createdAt(Instant.now())
                    .updatedAt(Instant.now())
                    .build();
            jobStepRepository.save(step);
        }
        log.info("Initialized 4 steps for job {}", jobId);
    }

    @Override
    public void startStep(String jobId, StepType type, Map<String, Object> input) {
        JobStep step = jobStepRepository.findByJobIdAndStepType(jobId, type)
                .orElseThrow(() -> new IllegalStateException("Step not found: " + type + " for job " + jobId));
        step.setStatus(StepStatus.PROCESSING);
        step.setInput(input);
        step.setStartedAt(Instant.now());
        step.setUpdatedAt(Instant.now());
        jobStepRepository.save(step);
        log.info("Started step {} for job {}", type, jobId);
    }

    @Override
    public void completeStep(String jobId, StepType type, Map<String, Object> output) {
        JobStep step = jobStepRepository.findByJobIdAndStepType(jobId, type)
                .orElseThrow(() -> new IllegalStateException("Step not found: " + type + " for job " + jobId));
        step.setStatus(StepStatus.COMPLETED);
        step.setAcknowledged(true);
        step.setOutput(output);
        step.setCompletedAt(Instant.now());
        step.setUpdatedAt(Instant.now());
        jobStepRepository.save(step);
        log.info("Completed step {} for job {}", type, jobId);
    }

    @Override
    public void failStep(String jobId, StepType type, String errorCode, String errorMessage) {
        JobStep step = jobStepRepository.findByJobIdAndStepType(jobId, type)
                .orElseThrow(() -> new IllegalStateException("Step not found: " + type + " for job " + jobId));
        step.setStatus(StepStatus.FAILED);
        step.setAcknowledged(false);
        step.setErrorCode(errorCode);
        step.setErrorMessage(errorMessage);
        step.setCompletedAt(Instant.now());
        step.setUpdatedAt(Instant.now());
        jobStepRepository.save(step);
        log.info("Failed step {} for job {}: {}", type, jobId, errorCode);
    }

    @Override
    public List<JobStep> getSteps(String jobId) {
        return jobStepRepository.findByJobIdOrderByStepOrderAsc(jobId);
    }

    @Override
    public void acknowledgeStep(String stepId, String jobId) {
        JobStep step = jobStepRepository.findByIdAndJobId(stepId, jobId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Step not found"));
        if (step.getStatus() != StepStatus.FAILED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Can only acknowledge failed steps");
        }
        step.setAcknowledged(true);
        step.setUpdatedAt(Instant.now());
        jobStepRepository.save(step);
        log.info("Acknowledged step {} for job {}", stepId, jobId);
    }

    @Override
    public void resetStepsFrom(String jobId, int fromOrder) {
        List<JobStep> steps = jobStepRepository.findByJobIdOrderByStepOrderAsc(jobId);
        for (JobStep step : steps) {
            if (step.getStepOrder() >= fromOrder) {
                step.setStatus(StepStatus.PENDING);
                step.setInput(null);
                step.setOutput(null);
                step.setAcknowledged(false);
                step.setErrorCode(null);
                step.setErrorMessage(null);
                step.setStartedAt(null);
                step.setCompletedAt(null);
                step.setUpdatedAt(Instant.now());
                jobStepRepository.save(step);
            }
        }
        log.info("Reset steps from order {} for job {}", fromOrder, jobId);
    }

    @Override
    public JobStep getStepByIdAndJobId(String stepId, String jobId) {
        return jobStepRepository.findByIdAndJobId(stepId, jobId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Step not found"));
    }

    @Override
    public JobStep getStepByJobIdAndType(String jobId, StepType type) {
        return jobStepRepository.findByJobIdAndStepType(jobId, type)
                .orElseThrow(() -> new IllegalStateException("Step not found: " + type + " for job " + jobId));
    }
}
