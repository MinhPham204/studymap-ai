package com.techmap.aiservice.dto.request;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class NodeChatOptionsRequest {
    UUID sessionId;
    String roadmapId;
    String nodeId;
}
