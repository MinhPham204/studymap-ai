package com.techmap.aiservice.service;

import com.techmap.aiservice.messaging.EmbeddingPointer;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class EmbeddingPointerTest {
    private static final String VALID = """
        {"eventId":"4bc4c2e0-6e18-4a64-bc35-cb1b7cb37b6d","schemaVersion":2,"sourceKind":"CURRENT",
         "roadmapId":"r","roadmapRevision":7,"operation":"RECONCILE","createdAt":"2026-01-01T00:00:00Z"}
        """;

    @Test void acceptsOnlyVersionedPointerWithoutLessonTextOrTypeHeaders() throws Exception {
        assertThat(EmbeddingPointer.parse(VALID.getBytes(StandardCharsets.UTF_8)).roadmapRevision()).isEqualTo(7);
        for (String invalid : new String[] {
                VALID.replace("\"schemaVersion\":2", "\"schemaVersion\":1"),
                VALID.replace("\"CURRENT\"", "\"PUBLISHED\""),
                VALID.replace("\"roadmapRevision\":7", "\"roadmapRevision\":-1"),
                VALID.replace("\"roadmapRevision\":7", "\"roadmapRevision\":7.5"),
                VALID.replace("\"roadmapRevision\":7", "\"roadmapRevision\":\"7\""),
                VALID.replace("\"roadmapId\":\"r\"", "\"roadmapId\":\"r\",\"nodeContent\":\"secret\""),
                VALID.replace("\"roadmapId\":\"r\"", "\"roadmapId\":\"r\",\"@class\":\"evil\""),
                VALID.replace("\"roadmapRevision\":7", "\"roadmapRevision\":7,\"roadmapRevision\":8")
        }) assertThatThrownBy(() -> EmbeddingPointer.parse(invalid.getBytes(StandardCharsets.UTF_8))).as("Reject invalid fixture: %s", invalid).isInstanceOf(Exception.class);
    }
    @Test void acceptsSharedPublisherContractFixture() throws Exception {
        try (var input = getClass().getResourceAsStream("/embedding-pointer-v2.json")) {
            assertThat(input).isNotNull();
            var pointer = EmbeddingPointer.parse(input.readAllBytes());
            assertThat(pointer.eventId()).isEqualTo("4bc4c2e0-6e18-4a64-bc35-cb1b7cb37b6d");
            assertThat(pointer.roadmapRevision()).isEqualTo(7L);
        }
    }
}
