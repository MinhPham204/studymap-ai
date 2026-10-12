package com.techmap.aiservice.messaging.listener;

import com.techmap.aiservice.dto.rabbitmq.IngestNodeMessage;
import com.techmap.aiservice.rag.DocumentIngestFactory;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@RequiredArgsConstructor
public class IngestNodeListener {
    DocumentIngestFactory documentIngestFactory;

    @RabbitListener(queues = "${rabbitmq.queue.ai-ingest-node}")
    public void receiveIngestNodeEvent(IngestNodeMessage message){
        try{
            log.info("receive ingest node event with node id: {}", message.getNode().getNodeId());
            documentIngestFactory.ingestNode(message.getRoadmapId(), message.getNode());
            log.info("receive ingest node event success with node id: {}", message.getNode().getNodeId());
        } catch (Exception e) {
            log.error("Failed to process ingest node message for nodeId={}: {}", message.getNode().getNodeId(), e.getMessage(), e);
            throw new org.springframework.amqp.AmqpRejectAndDontRequeueException("Ingest failed: " + e.getMessage(), e);
        }
    }
}
