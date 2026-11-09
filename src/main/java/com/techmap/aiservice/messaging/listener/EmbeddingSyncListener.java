package com.techmap.aiservice.messaging.listener;

import com.techmap.aiservice.config.EmbeddingV2Topology;
import com.techmap.aiservice.messaging.EmbeddingPointer;
import com.techmap.aiservice.messaging.EmbeddingSyncCoordinator;
import java.io.IOException;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Consumes v2 pointers only; the legacy ingest listener and its queue are untouched. */
@Component
@ConditionalOnProperty(name = "app.embedding-sync.enabled", havingValue = "true")
public class EmbeddingSyncListener {
    private final EmbeddingSyncCoordinator coordinator;
    private final int sweepLimit;

    public EmbeddingSyncListener(EmbeddingSyncCoordinator coordinator,
            @org.springframework.beans.factory.annotation.Value("${app.embedding-sync.sweep-limit:20}") int sweepLimit) {
        this.coordinator = coordinator; this.sweepLimit = sweepLimit;
    }

    @RabbitListener(queues = EmbeddingV2Topology.MAIN_QUEUE)
    public void receive(Message message) {
        EmbeddingPointer pointer;
        try {
            pointer = EmbeddingPointer.parse(message.getBody());
        } catch (IOException | RuntimeException invalid) {
            // Unsupported schema is not retried forever: the queue's DLX keeps it for inspection without the body in logs.
            throw new AmqpRejectAndDontRequeueException("Unsupported embedding pointer", invalid);
        }
        // Watermark is persisted before returning (= ack). Reconcile failures stay pending for the sweeper.
        coordinator.accept(pointer);
    }

    @Scheduled(fixedDelayString = "${app.embedding-sync.sweep-interval-ms:30000}")
    public void sweep() { coordinator.sweep(sweepLimit); }
}
