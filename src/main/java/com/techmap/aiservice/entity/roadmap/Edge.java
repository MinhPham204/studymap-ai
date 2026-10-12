package com.techmap.aiservice.entity.roadmap;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.Map;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class Edge {
  String edgeId;
  String source;
  String target;
  Map<String, Object> style;
}
