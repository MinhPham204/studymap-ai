package com.techmap.aiservice.messaging.publisher;

import com.techmap.aiservice.dto.message.NotificationEventMessage;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class AiNotificationPublisher {

  private static final String ORIGIN_SERVICE = "roadmap-ai-service";

  private final NotificationStreamPublisher notificationStreamPublisher;

  public void publishAiRoadmapGenerated(String receiverUserId, String roadmapDraftId, String topic) {
    notificationStreamPublisher.publish(NotificationEventMessage.builder()
        .templateKey("AI_ROADMAP_GENERATED")
        .originService(ORIGIN_SERVICE)
        .receiverUserId(receiverUserId)
        .referenceType("ROADMAP_DRAFT")
        .referenceId(roadmapDraftId)
        .metadata(Map.of(
            "topic", topic,
            "generatedAt", Instant.now().toString()))
        .build());
  }

  public void publishAiRoadmapGenerationFailed(String receiverUserId, String roadmapDraftId,
      String topic, String reason) {
    notificationStreamPublisher.publish(NotificationEventMessage.builder()
        .templateKey("AI_ROADMAP_GENERATION_FAILED")
        .originService(ORIGIN_SERVICE)
        .receiverUserId(receiverUserId)
        .referenceType("ROADMAP_DRAFT")
        .referenceId(roadmapDraftId)
        .metadata(Map.of(
            "topic", topic,
            "failedAt", Instant.now().toString(),
            "reason", reason != null ? reason : "Unknown error"))
        .build());
  }
}
