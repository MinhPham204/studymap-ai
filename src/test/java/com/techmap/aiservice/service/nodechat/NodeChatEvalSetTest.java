package com.techmap.aiservice.service.nodechat;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Keeps the manual evaluation set well-formed; it never calls a provider. */
class NodeChatEvalSetTest {
    @Test void questionSetIsWellFormedAndCoversEveryLevel() throws Exception {
        JsonNode root;
        try (InputStream in = getClass().getResourceAsStream("/node-chat-eval/questions.json")) {
            assertThat(in).isNotNull();
            root = new ObjectMapper().readTree(in);
        }
        var ids = new HashSet<String>();
        var levels = new HashSet<String>();
        String roadmap = root.get("roadmapId").asText();
        for (JsonNode q : root.get("questions")) {
            assertThat(ids.add(q.get("id").asText())).as("unique id %s", q.get("id")).isTrue();
            assertThat(q.get("nodeId").asText()).startsWith(roadmap + "-node-");
            assertThat(q.get("question").asText()).isNotBlank();
            assertThat(Set.of("RECALL", "EXPLAIN", "APPLY_OR_OUTSIDE", "OFF_TOPIC")).contains(q.get("level").asText());
            assertThat(q.get("mustInclude").isArray()).isTrue();
            assertThat(q.get("expectOutsideNote").isBoolean()).isTrue();
            assertThat(q.get("expectRefusal").isBoolean()).isTrue();
            // A refusal case must not also expect a normal answer.
            if (q.get("expectRefusal").asBoolean()) assertThat(q.get("mustInclude")).isEmpty();
            levels.add(q.get("level").asText());
        }
        assertThat(ids.size()).isBetween(20, 30);
        assertThat(levels).containsExactlyInAnyOrder("RECALL", "EXPLAIN", "APPLY_OR_OUTSIDE", "OFF_TOPIC");
    }
}
