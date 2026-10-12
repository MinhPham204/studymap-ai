package com.techmap.aiservice.entity.roadmap;

import com.techmap.aiservice.enums.roadmap.EAccessStatusRoadmap;
import lombok.*;
import lombok.experimental.FieldDefaults;
import org.springframework.data.mongodb.core.mapping.DBRef;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.ArrayList;
import java.util.List;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "RoadMap")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RoadMap extends BaseDocument {
  String ownerId;
  String name;
  String description;
  @Builder.Default
  List<Node> nodes = new ArrayList<>();
  @Builder.Default
  List<Edge> edges = new ArrayList<>();
  @Builder.Default
  EAccessStatusRoadmap scope = EAccessStatusRoadmap.GROUP;
  @Builder.Default
  List<RoadMapAccessPermission> permissions = new ArrayList<>();

  @DBRef
  RoadmapCategory category;
}
