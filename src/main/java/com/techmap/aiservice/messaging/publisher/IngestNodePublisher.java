package com.techmap.aiservice.messaging.publisher;

import com.techmap.aiservice.dto.rabbitmq.IngestNodeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class IngestNodePublisher {
    private final RabbitTemplate rabbitTemplate;

    @Value("${rabbitmq.exchange.ai-events}")
    private String aiEventsExchange;

    @Value("${rabbitmq.routing-key.ai-ingest-node}")
    private String aiIngestRoutingKey;


    /**
     * Hàm gửi sự kiện IngestNodeMessage lên RabbitMQ
     */
    public void sendIngestNodeEvent(IngestNodeMessage message) {
        try{
            log.info("send ingest node event with node id: {}", message.getNode().getNodeId());
            rabbitTemplate.convertAndSend(aiEventsExchange, aiIngestRoutingKey, message);
            log.info("Ingest node event send success");
        } catch (Exception e){
            log.error("Failed to send user updated event: {}", e.getMessage());
        }
    }
}
