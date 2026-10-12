package com.techmap.aiservice.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class N8nCallbackService {

    private static final String JOB_PROGRESS_CHANNEL_PREFIX = "job-progress:";

    private final RoadmapGenerationJobService jobService;
    private final RedisTemplate<String, Object> redisTemplate;
    private final RabbitTemplate rabbitTemplate;

    public void publishProgressEvent(String jobId, String step, int pct) {
        String channel = JOB_PROGRESS_CHANNEL_PREFIX + jobId;
        Map<String, Object> event = Map.of("step", step, "pct", pct);
        try {
            redisTemplate.convertAndSend(channel, event);
        } catch (Exception e) {
            log.warn("Failed to publish progress event to Redis for job={}: {}", jobId, e.getMessage());
        }
    }

    public void publishTerminalEvent(String jobId, boolean success, String errorMsg) {
        String channel = JOB_PROGRESS_CHANNEL_PREFIX + jobId;
        Map<String, Object> event = success
                ? Map.of("step", "complete", "pct", 100)
                : Map.of("step", "failed", "error", errorMsg != null ? errorMsg : "unknown");
        try {
            redisTemplate.convertAndSend(channel, event);
        } catch (Exception e) {
            log.warn("Failed to publish terminal event to Redis for job={}: {}", jobId, e.getMessage());
        }
    }

    public void publishGenerationCompletedEvent(String jobId) {
        try {
            var job = jobService.getJobByIdInternal(jobId);
            Map<String, Object> payload = Map.of(
                    "jobId", jobId,
                    "userId", job.getUserId(),
                    "topic", job.getTopic() != null ? job.getTopic() : "",
                    "roadmapCategoryId", job.getRoadmapCategoryId() != null ? job.getRoadmapCategoryId() : "",
                    "retryCount", job.getRetryCount() != null ? job.getRetryCount() : 0,
                    "completedAt", Instant.now().toString());
            rabbitTemplate.convertAndSend("roadmap.exchange", "roadmap.generation.completed", payload);
            log.info("Published roadmap.generation.completed for job={}", jobId);
        } catch (Exception e) {
            log.error("Failed to publish generation completed event for job={}: {}", jobId, e.getMessage());
        }
    }

    public void markJobFailed(String jobId, String errorCode, String errorMessage) {
        try {
            jobService.updateJobError(jobId, errorCode, errorMessage);
        } catch (Exception e) {
            log.error("Failed to mark job {} as FAILED: {}", jobId, e.getMessage());
        }
    }

    public void updateJobProgressMonotonic(String jobId, int pct) {
        try {
            var job = jobService.getJobByIdInternal(jobId);
            int current = job.getProgress() != null ? job.getProgress() : 0;
            if (pct >= current) {
                jobService.updateJobProgress(jobId, pct);
            }
        } catch (Exception e) {
            log.warn("Failed to update progress for job={}: {}", jobId, e.getMessage());
        }
    }
}
