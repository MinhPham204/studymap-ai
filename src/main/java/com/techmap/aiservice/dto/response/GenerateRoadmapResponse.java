package com.techmap.aiservice.dto.response;

import com.techmap.aiservice.enums.roadmap.ENodeType;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class GenerateRoadmapResponse {
  String name;
  String description;
  List<NodeDto> nodes;
  List<EdgeDto> edges;

  @Data
  @NoArgsConstructor
  @AllArgsConstructor
  @Builder
  @FieldDefaults(level = AccessLevel.PRIVATE)
  public static class NodeDto {
    String nodeId;
    String label;
    String content;
    ENodeType nodeType;
    List<ResourceDto> resources;
    PositionDto position;
  }

  @Data
  @NoArgsConstructor
  @AllArgsConstructor
  @Builder
  @FieldDefaults(level = AccessLevel.PRIVATE)
  public static class EdgeDto {
    String edgeId;
    String source;
    String target;
  }

  @Data
  @NoArgsConstructor
  @AllArgsConstructor
  @Builder
  @FieldDefaults(level = AccessLevel.PRIVATE)
  public static class ResourceDto {
    String title;
    String url;
  }

  @Data
  @NoArgsConstructor
  @AllArgsConstructor
  @Builder
  @FieldDefaults(level = AccessLevel.PRIVATE)
  public static class PositionDto {
    Double x;
    Double y;
  }
}
