package com.techmap.aiservice.messaging;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.ai.embedding.EmbeddingModel;

/** Prepares candidates in memory; persistence and live-head activation are separate operations. */
public final class EmbeddingChunkPlanner {
    public static final String SPLITTER_VERSION = "plain-chars-v1:1800";
    public record Chunk(String nodeId, String sourceRevision, int position, String text, String fingerprint, float[] embedding) {}
    private final EmbeddingModel model;
    private final String modelName;
    private final int dimensions;

    public EmbeddingChunkPlanner(EmbeddingModel model, String modelName, int dimensions) {
        this.model = Objects.requireNonNull(model);
        if (modelName == null || modelName.isBlank() || dimensions < 1) throw new IllegalArgumentException("Invalid embedding configuration");
        this.modelName = modelName; this.dimensions = dimensions;
    }
    /** Existing embeddings must be obtained only from verified CURRENT generations for this roadmap. */
    public List<Chunk> prepare(EmbeddingSourceClient.Snapshot source, Map<String, float[]> reusable) {
        if (!"ACTIVE".equals(source.state())) return List.of();
        var cache = new HashMap<String, float[]>(reusable);
        var result = new ArrayList<Chunk>();
        for (var node : source.nodes()) {
            String text = node.plainText();
            int position = 0;
            for (int start = 0; start < text.length();) {
                int end = Math.min(start + 1800, text.length());
                if (end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) end--;
                String part = text.substring(start, end).strip();
                start = end;
                if (part.isEmpty()) continue;
                String fingerprint = fingerprint(part);
                float[] vector = cache.get(fingerprint);
                if (vector == null) {
                    vector = model.embed(part);
                    validate(vector);
                    cache.put(fingerprint, vector.clone());
                } else validate(vector);
                result.add(new Chunk(node.nodeId(), node.sourceRevision(), position++, part, fingerprint, vector.clone()));
            }
        }
        return List.copyOf(result);
    }
    private void validate(float[] vector) {
        if (vector == null || vector.length != dimensions) throw new IllegalStateException("Unexpected embedding dimensions");
        for (float number : vector) if (!Float.isFinite(number)) throw new IllegalStateException("Invalid embedding value");
    }
    private String fingerprint(String text) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (String part : List.of(modelName, Integer.toString(dimensions), SPLITTER_VERSION, text)) {
                byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(4).putInt(bytes.length).array());
                digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
