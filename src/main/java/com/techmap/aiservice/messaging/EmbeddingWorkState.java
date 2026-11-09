package com.techmap.aiservice.messaging;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Durable roadmap watermark and fenced generation promotion; caller rechecks source before activate. */
public final class EmbeddingWorkState {
    public record Lease(String roadmapId, long targetRevision, long fencingToken, UUID leaseId) {}
    private final JdbcTemplate db;
    private final TransactionTemplate transactions;

    public EmbeddingWorkState(JdbcTemplate db, TransactionTemplate transactions) {
        this.db = db; this.transactions = transactions;
    }
    public void schedule(String roadmapId, long revision) {
        if (roadmapId == null || roadmapId.isBlank() || revision < 0) throw new IllegalArgumentException("Invalid roadmap pointer");
        db.update("""
            INSERT INTO node_embedding_sync.roadmap_state(roadmap_id, target_revision) VALUES (?, ?)
            ON CONFLICT (roadmap_id) DO UPDATE
              SET target_revision = greatest(node_embedding_sync.roadmap_state.target_revision, excluded.target_revision)
            """, roadmapId, revision);
    }
    /** True when newer work exists and no live lease holds it. */
    public boolean hasPending(String roadmapId) {
        return Boolean.TRUE.equals(db.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM node_embedding_sync.roadmap_state
             WHERE roadmap_id = ? AND (lease_until IS NULL OR lease_until <= now())
               AND (applied_revision IS NULL OR applied_revision < target_revision))
            """, Boolean.class, roadmapId));
    }
    public List<String> pendingRoadmaps(int limit) {
        if (limit < 1) throw new IllegalArgumentException("limit must be positive");
        return db.queryForList("""
            SELECT roadmap_id FROM node_embedding_sync.roadmap_state
             WHERE (lease_until IS NULL OR lease_until <= now())
               AND (applied_revision IS NULL OR applied_revision < target_revision)
             ORDER BY roadmap_id LIMIT ?
            """, String.class, limit);
    }
    public Lease claim(String roadmapId, Duration duration) {
        if (duration == null || duration.toMillis() < 1) throw new IllegalArgumentException("Lease duration must be positive");
        UUID id = UUID.randomUUID();
        List<Lease> leases = db.query("""
            UPDATE node_embedding_sync.roadmap_state
               SET lease_id = ?, lease_until = now() + (? * interval '1 millisecond'), fencing_token = fencing_token + 1
             WHERE roadmap_id = ? AND (lease_until IS NULL OR lease_until <= now())
               AND (applied_revision IS NULL OR applied_revision < target_revision)
            RETURNING roadmap_id, target_revision, fencing_token, lease_id
            """, (rs, row) -> new Lease(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getObject(4, UUID.class)),
                id, duration.toMillis(), roadmapId);
        return leases.isEmpty() ? null : leases.getFirst();
    }
    public void release(Lease lease) {
        db.update("""
            UPDATE node_embedding_sync.roadmap_state SET lease_id = NULL, lease_until = NULL
             WHERE roadmap_id = ? AND lease_id = ? AND fencing_token = ?
            """, lease.roadmapId(), lease.leaseId(), lease.fencingToken());
    }
    /** Only a completed generation for the still-current target may become live. */
    public boolean activate(Lease lease, UUID generationId) {
        Boolean switched = transactions.execute(status -> {
            int updated = db.update("""
                UPDATE node_embedding_sync.roadmap_state s
                   SET applied_revision = ?, lease_id = NULL, lease_until = NULL
                 WHERE roadmap_id = ? AND lease_id = ? AND fencing_token = ? AND lease_until > now()
                   AND target_revision = ? AND (applied_revision IS NULL OR applied_revision <= ?)
                   AND EXISTS (SELECT 1 FROM node_embedding_sync.generation g
                     WHERE g.generation_id = ? AND g.roadmap_id = s.roadmap_id
                       AND g.source_revision = ? AND g.state IN ('COMPLETE', 'EMPTY'))
                """, lease.targetRevision(), lease.roadmapId(), lease.leaseId(), lease.fencingToken(),
                    lease.targetRevision(), lease.targetRevision(), generationId, lease.targetRevision());
            if (updated != 1) return false;
            db.update("""
                INSERT INTO node_embedding_sync.head(roadmap_id, generation_id) VALUES (?, ?)
                ON CONFLICT (roadmap_id) DO UPDATE SET generation_id = excluded.generation_id
                """, lease.roadmapId(), generationId);
            return true;
        });
        return Boolean.TRUE.equals(switched);
    }
}
