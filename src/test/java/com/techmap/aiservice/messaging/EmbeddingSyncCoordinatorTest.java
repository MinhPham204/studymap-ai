package com.techmap.aiservice.messaging;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EmbeddingSyncCoordinatorTest {
    private final EmbeddingReconciler reconciler = mock(EmbeddingReconciler.class);
    private final EmbeddingWorkState state = mock(EmbeddingWorkState.class);
    private final EmbeddingSyncCoordinator coordinator = new EmbeddingSyncCoordinator(reconciler, state, 3);

    private static EmbeddingPointer pointer(String roadmap, long revision) {
        return new EmbeddingPointer(UUID.randomUUID().toString(), 2, "CURRENT", roadmap, revision, "RECONCILE", "2026-01-01T00:00:00Z");
    }

    @Test void recordsWatermarkBeforeReconcilingAndStopsWhenNothingPending() {
        when(state.hasPending("r")).thenReturn(false);
        coordinator.accept(pointer("r", 5));
        var order = inOrder(reconciler);
        order.verify(reconciler).record(any());
        order.verify(reconciler).reconcile("r");
        verify(reconciler, times(1)).reconcile("r");
    }

    @Test void changeArrivingDuringRunTriggersNextPass() {
        when(state.hasPending("r")).thenReturn(true, false);
        coordinator.accept(pointer("r", 5));
        verify(reconciler, times(2)).reconcile("r");
    }

    @Test void leaseHeldByAnotherWorkerIsNotSpunOn() {
        when(reconciler.reconcile("r")).thenReturn(false);
        when(state.hasPending("r")).thenReturn(false); // live lease elsewhere => not claimable
        coordinator.accept(pointer("r", 5));
        verify(reconciler, times(1)).reconcile("r");
    }

    @Test void passesAreBoundedWhenEditsNeverStop() {
        when(state.hasPending("r")).thenReturn(true);
        coordinator.accept(pointer("r", 5));
        verify(reconciler, times(3)).reconcile("r");
    }

    @Test void duplicateAndStaleEventsOnlyRecordWatermark() {
        when(state.hasPending("r")).thenReturn(false);
        coordinator.accept(pointer("r", 5));
        coordinator.accept(pointer("r", 4));
        coordinator.accept(pointer("r", 5));
        verify(reconciler, times(3)).record(any());
        // record(...) upserts greatest(target, revision): 4 can never lower 5 (see EmbeddingWorkStateIntegrationTest)
    }

    @Test void sourceFailureKeepsWatermarkAndDoesNotFailAcknowledgedMessage() {
        when(reconciler.reconcile("r")).thenThrow(new EmbeddingSourceClient.SourceUnavailableException());
        assertThatCode(() -> coordinator.accept(pointer("r", 5))).doesNotThrowAnyException();
        verify(reconciler, times(1)).reconcile("r");
    }

    @Test void failureInOneRoadmapDoesNotBlockSweepOfOthers() {
        when(state.pendingRoadmaps(10)).thenReturn(List.of("a", "b"));
        when(reconciler.reconcile("a")).thenThrow(new IllegalStateException("provider"));
        when(state.hasPending("b")).thenReturn(false);
        assertThat(coordinator.sweep(10)).isEqualTo(2);
        verify(reconciler).reconcile("b");
    }
}
