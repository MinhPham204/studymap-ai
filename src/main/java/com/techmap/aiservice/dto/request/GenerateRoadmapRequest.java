package com.techmap.aiservice.dto.request;

import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class GenerateRoadmapRequest {
  String topic;
  String roadmapCategoryId;
  Integer maxNodes;
  String description;
}
