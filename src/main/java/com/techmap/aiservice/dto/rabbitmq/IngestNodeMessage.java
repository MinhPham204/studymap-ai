package com.techmap.aiservice.dto.rabbitmq;

import com.techmap.aiservice.entity.roadmap.Node;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class IngestNodeMessage {
    String roadmapId;
    Node node;
}
