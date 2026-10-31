package com.techmap.aiservice.messaging;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class EmbeddingChunkPlannerTest {
    private final EmbeddingModel model = mock(EmbeddingModel.class);
    private final EmbeddingChunkPlanner planner = new EmbeddingChunkPlanner(model, "test-model", 2);
    private EmbeddingSourceClient.Snapshot snapshot(long revision, String a, String b) {
        return new EmbeddingSourceClient.Snapshot("r", revision, "ACTIVE", List.of(
                new EmbeddingSourceClient.SourceNode("a", "a-r" + revision, a, "hash-a"),
                new EmbeddingSourceClient.SourceNode("b", "b-r" + revision, b, "hash-b")));
    }
    @Test void revisionAndMetadataOnlyChangeReuseAllVectors() {
        when(model.embed(anyString())).thenReturn(new float[] {1, 2});
        var initial = planner.prepare(snapshot(1, "alpha", "beta"), Map.of());
        var stored = Map.of(initial.get(0).fingerprint(), initial.get(0).embedding(), initial.get(1).fingerprint(), initial.get(1).embedding());
        var updated = planner.prepare(snapshot(2, "alpha", "beta"), stored);
        verify(model, times(2)).embed(anyString());
        assertThat(updated).extracting(EmbeddingChunkPlanner.Chunk::sourceRevision).containsExactly("a-r2", "b-r2");
        assertThat(updated).extracting(EmbeddingChunkPlanner.Chunk::fingerprint)
                .containsExactly(initial.get(0).fingerprint(), initial.get(1).fingerprint());
    }
    @Test void changingOneNodeOnlyEmbedsChangedTextAndEmptyDoesNotCallProvider() {
        when(model.embed(anyString())).thenReturn(new float[] {1, 2});
        var initial = planner.prepare(snapshot(1, "alpha", "beta"), Map.of());
        var stored = Map.of(initial.get(0).fingerprint(), initial.get(0).embedding(), initial.get(1).fingerprint(), initial.get(1).embedding());
        var updated = planner.prepare(snapshot(2, "changed", "beta"), stored);
        assertThat(updated).hasSize(2);
        verify(model, times(3)).embed(anyString());
        assertThat(planner.prepare(snapshot(3, "", "  "), stored)).isEmpty();
        verifyNoMoreInteractions(model);
    }
    @Test void providerFailureOrWrongDimensionsNeverProducesPartialResult() {
        when(model.embed("alpha")).thenReturn(new float[] {1, 2});
        when(model.embed("beta")).thenThrow(new IllegalStateException("provider failed"));
        assertThatThrownBy(() -> planner.prepare(snapshot(1, "alpha", "beta"), Map.of())).isInstanceOf(IllegalStateException.class);
        when(model.embed("bad")).thenReturn(new float[] {1});
        assertThatThrownBy(() -> planner.prepare(snapshot(1, "bad", ""), Map.of())).isInstanceOf(IllegalStateException.class);
    }
    @Test void changingModelForcesFreshEmbedding() {
        when(model.embed(anyString())).thenReturn(new float[] {1, 2});
        var first = planner.prepare(snapshot(1, "alpha", ""), Map.of()).getFirst();
        var different = new EmbeddingChunkPlanner(model, "different-model", 2);
        var second = different.prepare(snapshot(2, "alpha", ""), Map.of(first.fingerprint(), first.embedding())).getFirst();
        assertThat(second.fingerprint()).isNotEqualTo(first.fingerprint());
        verify(model, times(2)).embed("alpha");
    }
}
