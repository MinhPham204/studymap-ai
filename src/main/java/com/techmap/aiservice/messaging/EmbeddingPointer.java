package com.techmap.aiservice.messaging;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.MapperFeature;
import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

/** Versioned pointer, deliberately excluding source text and arbitrary type headers. */
public record EmbeddingPointer(String eventId, int schemaVersion, String sourceKind,
        String roadmapId, Long roadmapRevision, String operation, String createdAt) {
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);

    public static EmbeddingPointer parse(byte[] json) throws IOException {
        var event = MAPPER.readValue(json, EmbeddingPointer.class);
        try {
            UUID.fromString(event.eventId());
            Instant.parse(event.createdAt());
        } catch (RuntimeException invalid) {
            throw new IOException("Invalid event identity or timestamp", invalid);
        }
        if (event.schemaVersion() != 2 || !"CURRENT".equals(event.sourceKind())
                || !"RECONCILE".equals(event.operation()) || event.roadmapId() == null
                || event.roadmapId().isBlank() || event.roadmapRevision() == null || event.roadmapRevision() < 0) {
            throw new IOException("Unsupported embedding pointer");
        }
        return event;
    }
}
