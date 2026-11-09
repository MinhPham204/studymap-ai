package com.techmap.aiservice.messaging;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Drives per-roadmap reconciliation. Pointers only advance a durable watermark (coalescing duplicates and
 * out-of-order events); the actual work is repeated while newer revisions remain pending, bounded per call.
 * Logs carry identifiers only, never node text, keys or tokens.
 */
public final class EmbeddingSyncCoordinator {
    private static final Logger log = LoggerFactory.getLogger(EmbeddingSyncCoordinator.class);
    private final EmbeddingReconciler reconciler;
    private final EmbeddingWorkState state;
    private final int maxPasses;

    public EmbeddingSyncCoordinator(EmbeddingReconciler reconciler, EmbeddingWorkState state, int maxPasses) {
        if (maxPasses < 1) throw new IllegalArgumentException("maxPasses must be positive");
        this.reconciler = reconciler; this.state = state; this.maxPasses = maxPasses;
    }

    /** Persists the watermark first; the caller may acknowledge the message once this returns normally. */
    public void accept(EmbeddingPointer pointer) {
        reconciler.record(pointer);
        drain(pointer.roadmapId());
    }

    /** Resumes work that was left pending (source changed mid-run, worker crash, expired lease, source outage). */
    public int sweep(int limit) {
        int attempted = 0;
        for (String roadmapId : state.pendingRoadmaps(limit)) {
            attempted++;
            drain(roadmapId);
        }
        return attempted;
    }

    private void drain(String roadmapId) {
        for (int pass = 0; pass < maxPasses; pass++) {
            try {
                reconciler.reconcile(roadmapId);
            } catch (RuntimeException failure) {
                // Watermark stays pending so a later sweep retries; bounded retry/DLQ policy is separate (task 3.3).
                log.warn("Embedding reconcile failed roadmapId={} reason={}", roadmapId, failure.getClass().getSimpleName());
                return;
            }
            // hasPending means claimable now: a lease held by another worker is not spun on; that worker re-checks.
            if (!state.hasPending(roadmapId)) return;
        }
    }
}
