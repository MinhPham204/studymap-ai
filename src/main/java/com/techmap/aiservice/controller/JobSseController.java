package com.techmap.aiservice.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.aiservice.entity.RoadmapGenerationJob;
import com.techmap.aiservice.enums.GenerationJobStatus;
import com.techmap.aiservice.service.JobSseEmitterRegistry;
import com.techmap.aiservice.service.RoadmapGenerationJobService;
import com.techmap.aiservice.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Async;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Slf4j
@RestController
@RequestMapping("/jobs")
@RequiredArgsConstructor
public class JobSseController {

    private static final long SSE_TIMEOUT_MS = 15 * 60 * 1000L; // 15 minutes

    private final RoadmapGenerationJobService jobService;
    private final JobSseEmitterRegistry registry;
    private final SecurityUtils securityUtils;
    private final ObjectMapper objectMapper;

    private final ExecutorService sseExecutor = Executors.newCachedThreadPool();

    @GetMapping(value = "/{jobId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamJobStatus(@PathVariable String jobId) {
        String userId = securityUtils.getCurrentUserId();

        RoadmapGenerationJob job;
        try {
            job = jobService.getJobById(jobId, userId);
        } catch (SecurityException e) {
            SseEmitter rejected = new SseEmitter();
            rejected.completeWithError(new SecurityException("Access denied"));
            return rejected;
        } catch (IllegalArgumentException e) {
            SseEmitter rejected = new SseEmitter();
            rejected.completeWithError(new IllegalArgumentException("Job not found"));
            return rejected;
        }

        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        GenerationJobStatus jobStatus = job.getStatus();

        // Terminal states — send event and close immediately
        if (GenerationJobStatus.COMPLETED == jobStatus) {
            sendTerminalAndComplete(emitter, Map.of("step", "complete", "pct", 100));
            return emitter;
        }
        if (GenerationJobStatus.FAILED == jobStatus) {
            String errMsg = job.getErrorMessage() != null ? job.getErrorMessage() : "unknown";
            sendTerminalAndComplete(emitter, Map.of("step", "failed", "error", errMsg));
            return emitter;
        }

        // PROCESSING / PENDING — subscribe to Redis and stream live
        int currentPct = job.getProgress() != null ? job.getProgress() : 0;

        MessageListener listener = buildListener(jobId, emitter);
        registry.register(jobId, emitter, listener);

        emitter.onCompletion(() -> registry.unregister(jobId));
        emitter.onTimeout(() -> registry.unregister(jobId));
        emitter.onError(e -> registry.unregister(jobId));

        // Send catch-up event so client immediately sees current progress
        sseExecutor.execute(() -> {
            try {
                emitter.send(SseEmitter.event()
                        .data(objectMapper.writeValueAsString(Map.of("step", "catchup", "pct", currentPct))));
            } catch (IOException e) {
                log.warn("Failed to send catch-up event for job={}", jobId);
            }
        });

        return emitter;
    }

    private MessageListener buildListener(String jobId, SseEmitter emitter) {
        return (Message message, byte[] pattern) -> sseExecutor.execute(() -> {
            try {
                String payload = new String(message.getBody());
                emitter.send(SseEmitter.event().data(payload));

                // Close stream on terminal events
                Map<?, ?> parsed = objectMapper.readValue(payload, Map.class);
                String step = (String) parsed.get("step");
                if ("complete".equals(step) || "failed".equals(step)) {
                    emitter.complete();
                    registry.unregister(jobId);
                }
            } catch (IOException e) {
                log.warn("SSE send failed for job={}: {}", jobId, e.getMessage());
                emitter.completeWithError(e);
                registry.unregister(jobId);
            }
        });
    }

    private void sendTerminalAndComplete(SseEmitter emitter, Map<String, Object> event) {
        sseExecutor.execute(() -> {
            try {
                emitter.send(SseEmitter.event().data(objectMapper.writeValueAsString(event)));
                emitter.complete();
            } catch (IOException e) {
                emitter.completeWithError(e);
            }
        });
    }
}
