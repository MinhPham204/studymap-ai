package com.techmap.aiservice.messaging;

import java.time.Duration;
import java.util.List;

/** Reconciles one durable watermark; message acknowledgement belongs to the listener. */
public final class EmbeddingReconciler {
    private final EmbeddingSourceClient source;
    private final EmbeddingWorkState state;
    private final EmbeddingGenerationStore generations;
    private final EmbeddingChunkPlanner planner;
    private final Duration leaseDuration;
    public EmbeddingReconciler(EmbeddingSourceClient source, EmbeddingWorkState state,
            EmbeddingGenerationStore generations, EmbeddingChunkPlanner planner, Duration leaseDuration) {
        this.source = source; this.state = state; this.generations = generations;
        this.planner = planner; this.leaseDuration = leaseDuration;
    }
    /** Must complete before a pointer is acknowledged. */
    public void record(EmbeddingPointer pointer) { state.schedule(pointer.roadmapId(), pointer.roadmapRevision()); }

    /** Returns false when the source/lease changed; caller must arrange a later attempt. */
    public boolean reconcile(String roadmapId) {
        var lease = state.claim(roadmapId, leaseDuration);
        if (lease == null) return false;
        try {
            var snapshot = source.load(roadmapId);
            if (snapshot.roadmapRevision() > lease.targetRevision()) {
                state.schedule(roadmapId, snapshot.roadmapRevision());
                return false;
            }
            if (snapshot.roadmapRevision() < lease.targetRevision()) return false;
            var chunks = "DELETED".equals(snapshot.state()) ? List.<EmbeddingChunkPlanner.Chunk>of()
                    : planner.prepare(snapshot, generations.reusableForRoadmap(roadmapId));
            var generation = generations.stage(lease, chunks);
            if (generation == null) return false;
            var recheck = source.load(roadmapId);
            if (recheck.roadmapRevision() > lease.targetRevision()) state.schedule(roadmapId, recheck.roadmapRevision());
            if (!snapshot.equals(recheck)) return false;
            return state.activate(lease, generation);
        } finally { state.release(lease); }
    }
}
