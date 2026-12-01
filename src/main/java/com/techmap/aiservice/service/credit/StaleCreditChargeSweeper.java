package com.techmap.aiservice.service.credit;

import com.techmap.aiservice.entity.AiCreditCharge;
import com.techmap.aiservice.repository.RoadmapGenerationJobRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * Resolves debits that never reached an outcome because the process stopped, or the database failed, between the debit
 * and the end of the task. Nobody else would ever settle or refund them. A synchronous task cannot legitimately be
 * open this long, so it is refunded. A roadmap generation run is judged by its job.
 */
@Component
public class StaleCreditChargeSweeper {
    private static final Logger log = LoggerFactory.getLogger(StaleCreditChargeSweeper.class);
    private static final int BATCH = 50;

    private final AiCreditGate gate;
    private final RoadmapGenerationJobRepository jobs;
    private final Duration staleAfter;

    public StaleCreditChargeSweeper(AiCreditGate gate, RoadmapGenerationJobRepository jobs,
                                    @Value("${ai.credit.stale-after-minutes:15}") long staleAfterMinutes) {
        this.gate = gate;
        this.jobs = jobs;
        // Never below the longest legitimate request, whatever the configuration says.
        this.staleAfter = Duration.ofMinutes(Math.max(5, staleAfterMinutes));
    }

    @Scheduled(fixedDelayString = "${ai.credit.stale-sweep-ms:120000}")
    public void sweep() {
        Instant before = Instant.now().minus(staleAfter);
        for (AiCreditCharge charge : gate.unfinished(before, BATCH)) {
            try {
                resolve(charge, before);
            } catch (RuntimeException failure) {
                log.warn("Could not resolve the stale credit charge {}: {}", charge.getReferenceId(), failure.toString());
            }
        }
    }

    private void resolve(AiCreditCharge charge, Instant before) {
        if (charge.getStatus() == AiCreditCharge.Status.CHARGED
                && AiCreditOperation.ROADMAP_GENERATE.key().equals(charge.getOperation())) {
            var job = jobs.findByCreditReference(charge.getReferenceId()).orElse(null);
            if (job != null && job.getStatus() != null) {
                switch (job.getStatus()) {
                    // Still running: the callback watchdog fails a stuck job, which refunds it.
                    case PENDING, PROCESSING -> { return; }
                    case COMPLETED -> {
                        gate.settle(charge.getReferenceId());
                        return;
                    }
                    default -> { }
                }
            }
        }
        log.warn("Refunding the credit charge {} that never finished ({})", charge.getReferenceId(), charge.getStatus());
        gate.abandon(charge.getReferenceId(), before);
    }
}
