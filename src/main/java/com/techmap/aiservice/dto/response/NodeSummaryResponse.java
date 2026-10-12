package com.techmap.aiservice.dto.response;

import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class NodeSummaryResponse {
  String roadmapId;
  String nodeId;
  String nodeLabel;
  String originalContent;
  String summary;
}
