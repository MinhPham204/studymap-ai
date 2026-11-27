package com.techmap.aiservice.service.credit;

import com.techmap.aiservice.entity.AiCreditCharge;
import com.techmap.aiservice.entity.AiCreditCharge.Status;
import com.techmap.aiservice.entity.RoadmapGenerationJob;
import com.techmap.aiservice.enums.GenerationJobStatus;
import com.techmap.aiservice.repository.RoadmapGenerationJobRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class StaleCreditChargeSweeperTest {
    private final AiCreditGate gate = mock(AiCreditGate.class);
    private final RoadmapGenerationJobRepository jobs = mock(RoadmapGenerationJobRepository.class);
    private final StaleCreditChargeSweeper sweeper = new StaleCreditChargeSweeper(gate, jobs, 15);

    private AiCreditCharge charge(String reference, String operation, Status status) {
        return AiCreditCharge.builder().referenceId(reference).operation(operation).status(status).userId("u").build();
    }

    private void stale(AiCreditCharge... charges) {
        when(gate.unfinished(any(), anyInt())).thenReturn(List.of(charges));
    }

    private void job(String reference, GenerationJobStatus status) {
        when(jobs.findByCreditReference(reference)).thenReturn(Optional.of(
                RoadmapGenerationJob.builder().jobId("job").status(status).creditReference(reference).build()));
    }

    @Test
    void refundsSynchronousTasksThatNeverFinished() {
        stale(charge("node", "node-generate", Status.CHARGED), charge("check", "knowledge-check", Status.CHARGED));

        sweeper.sweep();

        verify(gate).abandon(eq("node"), any());
        verify(gate).abandon(eq("check"), any());
        verifyNoInteractions(jobs);
    }

    @Test
    void refundsADebitWhoseOutcomeWasNeverRecorded() {
        stale(charge("half", "roadmap-generate", Status.CHARGING));

        sweeper.sweep();

        verify(gate).abandon(eq("half"), any());
        verifyNoInteractions(jobs);
    }

    @Test
    void leavesARunningRoadmapJobToItsWatchdog() {
        stale(charge("running", "roadmap-generate", Status.CHARGED), charge("queued", "roadmap-generate", Status.CHARGED));
        job("running", GenerationJobStatus.PROCESSING);
        job("queued", GenerationJobStatus.PENDING);

        sweeper.sweep();

        verify(gate, never()).abandon(anyString(), any());
        verify(gate, never()).settle(anyString());
    }

    @Test
    void settlesACompletedJobAndRefundsAFailedOrUnknownOne() {
        stale(charge("done", "roadmap-generate", Status.CHARGED), charge("failed", "roadmap-generate", Status.CHARGED),
                charge("orphan", "roadmap-generate", Status.CHARGED));
        job("done", GenerationJobStatus.COMPLETED);
        job("failed", GenerationJobStatus.FAILED);
        when(jobs.findByCreditReference("orphan")).thenReturn(Optional.empty());

        sweeper.sweep();

        verify(gate).settle("done");
        verify(gate, never()).abandon(eq("done"), any());
        verify(gate).abandon(eq("failed"), any());
        verify(gate).abandon(eq("orphan"), any());
    }

    @Test
    void oneFailureDoesNotStopTheRest() {
        stale(charge("a", "node-generate", Status.CHARGED), charge("b", "node-generate", Status.CHARGED));
        doThrow(new IllegalStateException("mongo")).when(gate).abandon(eq("a"), any());

        sweeper.sweep();

        verify(gate).abandon(eq("b"), any());
    }

    @Test
    void onlyLooksAtChargesOlderThanTheThresholdAndNeverBelowFiveMinutes() {
        stale();
        new StaleCreditChargeSweeper(gate, jobs, 0).sweep();

        var before = ArgumentCaptor.forClass(Instant.class);
        verify(gate).unfinished(before.capture(), anyInt());
        assertThat(Duration.between(before.getValue(), Instant.now())).isBetween(Duration.ofMinutes(5),
                Duration.ofMinutes(6));
    }
}
