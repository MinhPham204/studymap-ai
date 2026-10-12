package com.techmap.aiservice.service.impl;

import com.techmap.aiservice.entity.RoadmapGenerationJob;
import com.techmap.aiservice.enums.GenerationJobStatus;
import com.techmap.aiservice.enums.N8nErrorCode;
import com.techmap.aiservice.repository.RoadmapGenerationJobRepository;
import com.techmap.aiservice.service.JobExecutionLockService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class JobExecutionLockServiceImpl implements JobExecutionLockService {

    RoadmapGenerationJobRepository jobRepository;

    @Override
    public boolean acquireLock(String userId) {
        Optional<RoadmapGenerationJob> existingJob = jobRepository.findFirstByUserIdAndStatus(
                userId, GenerationJobStatus.PROCESSING);

        if (existingJob.isPresent()) {
            log.warn("User {} already has a PROCESSING job: {}", userId, existingJob.get().getJobId());
            return false;
        }
        log.info("Lock acquired for user {}", userId);
        return true;
    }

    @Override
    public void releaseLock(String userId) {
        log.info("Lock released for user {}", userId);
    }

    @Override
    public boolean isJobRunning(String userId) {
        Optional<RoadmapGenerationJob> existingJob = jobRepository.findFirstByUserIdAndStatus(
                userId, GenerationJobStatus.PROCESSING);
        return existingJob.isPresent();
    }
}
