package com.techmap.aiservice.dto.response;

import lombok.*;
import lombok.experimental.FieldDefaults;

@Builder
@Data
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level =  AccessLevel.PRIVATE)
public class NodeChatResponse {
    String roadmapId;
    String nodeId;
    String userPrompt;
    ChatMessageResponse messageResponse;
    /** Today's chatbot budget after this answer; null when it is not counted or not known. */
    ChatQuota quota;

    public record ChatQuota(long limit, long remaining, java.time.Instant resetAt) {}
}
