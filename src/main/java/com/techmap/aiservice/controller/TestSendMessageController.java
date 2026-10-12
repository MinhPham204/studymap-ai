package com.techmap.aiservice.controller;

import com.techmap.aiservice.dto.rabbitmq.IngestNodeMessage;
import com.techmap.aiservice.messaging.publisher.IngestNodePublisher;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequestMapping("/test")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class TestSendMessageController {
    IngestNodePublisher ingestNodePublisher;

    /**
     * API gửi IngestNodeMessage lên RabbitMQ
     */
    @PostMapping("/ingest-node")
    public ResponseEntity<String> sendIngestNodeEvent(
            @RequestBody IngestNodeMessage message
    ) {
        log.info("Receive request to ingest node with id: {}",
                message.getNode().getNodeId());
        ingestNodePublisher.sendIngestNodeEvent(message);
        return ResponseEntity.ok("Ingest node event sent successfully");
    }
}
