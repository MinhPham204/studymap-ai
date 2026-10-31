package com.techmap.aiservice.service.nodechat;

import java.util.List;
import java.util.Map;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Queries only the explicitly activated CURRENT head, never staging or legacy rows. */
@Component
@ConditionalOnProperty(name = "app.embedding-sync.retrieval-enabled", havingValue = "true")
public class EmbeddingLiveRetriever {
    private final JdbcTemplate db;
    private final EmbeddingModel model;
    public EmbeddingLiveRetriever(JdbcTemplate db, EmbeddingModel model) { this.db = db; this.model = model; }
    public List<Document> search(NodeChatSourceClient.Source source, String query) {
        float[] embedding = model.embed(query);
        if (embedding == null || embedding.length == 0) throw new IllegalStateException("Empty query embedding");
        var vector = new StringBuilder("[");
        for (int i = 0; i < embedding.length; i++) {
            if (!Float.isFinite(embedding[i])) throw new IllegalStateException("Invalid query embedding");
            if (i > 0) vector.append(',');
            vector.append(embedding[i]);
        }
        vector.append(']');
        return db.query("""
            SELECT c.text_content FROM node_embedding_sync.head h
              JOIN node_embedding_sync.generation g ON g.generation_id = h.generation_id AND g.roadmap_id = h.roadmap_id
              JOIN node_embedding_sync.chunk c ON c.generation_id = g.generation_id
             WHERE h.roadmap_id = ? AND g.state = 'COMPLETE' AND c.node_id = ? AND c.canonical_revision = ?
               AND 1 - (c.embedding <=> ?::vector) >= 0.3
             ORDER BY c.embedding <=> ?::vector LIMIT 5
            """, (rs, row) -> new Document(rs.getString(1), Map.of("roadmapId", source.roadmapId(),
                "nodeId", source.nodeId(), "sourceRevision", source.revision())),
                source.roadmapId(), source.nodeId(), source.revision(), vector.toString(), vector.toString());
    }
}
