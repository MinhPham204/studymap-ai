package com.techmap.aiservice.service;

import com.techmap.aiservice.entity.RoadmapGenerationJob;
import com.techmap.aiservice.enums.N8nErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class CallbackTimeoutWatchdog {

    private final RoadmapGenerationJobService jobService;
    private final N8nCallbackService callbackService;

    @Value("${ai.callback.timeout-minutes:10}")
    private long timeoutMinutes;

    @Scheduled(fixedDelayString = "${ai.watchdog.interval-minutes:2}000")
    public void detectStuckJobs() {
        Instant stuckBefore = Instant.now().minusSeconds(timeoutMinutes * 60);
        List<RoadmapGenerationJob> stuckJobs = jobService.findStuckProcessingJobs(stuckBefore);

        if (stuckJobs.isEmpty()) {
            log.debug("Watchdog: no stuck jobs found");
            return;
        }

        log.warn("Watchdog: found {} stuck job(s)", stuckJobs.size());
        for (RoadmapGenerationJob job : stuckJobs) {
            String jobId = job.getJobId();
            log.warn("Watchdog: marking job={} as FAILED (stuck since {})", jobId, job.getUpdatedAt());
            callbackService.markJobFailed(jobId,
                    N8nErrorCode.CALLBACK_TIMEOUT.getValue(),
                    "N8n callback not received within timeout period");
            callbackService.publishTerminalEvent(jobId, false, N8nErrorCode.CALLBACK_TIMEOUT.getValue());
        }
    }
}
