package com.techmap.aiservice.entity.roadmap;

import com.techmap.aiservice.enums.roadmap.ENodeType;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;
import java.util.Map;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class Node {
  String nodeId;
  String label;
  String content;
  ENodeType nodeType;
  List<ResourceNode> resources;
  Map<String, Object> style;
}
