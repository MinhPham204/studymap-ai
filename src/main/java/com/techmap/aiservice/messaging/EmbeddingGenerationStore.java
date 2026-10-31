package com.techmap.aiservice.messaging;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Stages complete CURRENT candidates separately from the live head. */
public final class EmbeddingGenerationStore {
    private final JdbcTemplate db;
    private final TransactionTemplate transactions;
    public EmbeddingGenerationStore(JdbcTemplate db, TransactionTemplate transactions) {
        this.db = db; this.transactions = transactions;
    }
    public Map<String, float[]> reusableForRoadmap(String roadmapId) {
        var result = new HashMap<String, float[]>();
        db.query("""
            SELECT c.fingerprint, c.embedding::text FROM node_embedding_sync.head h
              JOIN node_embedding_sync.chunk c ON c.generation_id = h.generation_id
             WHERE h.roadmap_id = ?
            """, rs -> {
                String raw = rs.getString(2);
                String[] values = raw.substring(1, raw.length() - 1).split(",");
                float[] vector = new float[values.length];
                for (int i = 0; i < values.length; i++) vector[i] = Float.parseFloat(values[i]);
                result.put(rs.getString(1).strip(), vector);
            }, roadmapId);
        return result;
    }
    /** Returns null if another worker or a newer event fenced this candidate. */
    public UUID stage(EmbeddingWorkState.Lease lease, List<EmbeddingChunkPlanner.Chunk> chunks) {
        return transactions.execute(status -> {
            var valid = db.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM node_embedding_sync.roadmap_state
                 WHERE roadmap_id = ? AND lease_id = ? AND fencing_token = ?
                   AND target_revision = ? AND lease_until > now() FOR UPDATE)
                """, Boolean.class, lease.roadmapId(), lease.leaseId(), lease.fencingToken(), lease.targetRevision());
            if (!Boolean.TRUE.equals(valid)) return null;
            UUID id = UUID.randomUUID();
            db.update("""
                INSERT INTO node_embedding_sync.generation(generation_id, roadmap_id, source_revision, state)
                VALUES (?, ?, ?, 'STAGING')
                """, id, lease.roadmapId(), lease.targetRevision());
            for (var chunk : chunks) {
                db.update("""
                    INSERT INTO node_embedding_sync.chunk(generation_id, node_id, ordinal, canonical_revision, text_content, fingerprint, embedding)
                    VALUES (?, ?, ?, ?, ?, ?, ?::vector)
                    """, id, chunk.nodeId(), chunk.position(), chunk.sourceRevision(), chunk.text(), chunk.fingerprint(), vector(chunk.embedding()));
            }
            db.update("UPDATE node_embedding_sync.generation SET state = ? WHERE generation_id = ?",
                    chunks.isEmpty() ? "EMPTY" : "COMPLETE", id);
            return id;
        });
    }
    private static String vector(float[] values) {
        if (values == null || values.length == 0) throw new IllegalArgumentException("Empty vector");
        var text = new StringBuilder("[");
        for (int i = 0; i < values.length; i++) {
            if (!Float.isFinite(values[i])) throw new IllegalArgumentException("Invalid vector");
            if (i > 0) text.append(',');
            text.append(values[i]);
        }
        return text.append(']').toString();
    }
}
