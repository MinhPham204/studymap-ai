package com.techmap.aiservice.service;

import com.techmap.aiservice.entity.roadmap.Node;
import com.techmap.aiservice.entity.roadmap.RoadMap;
import com.techmap.aiservice.repository.RoadMapRepository;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class RoadMapService {

  RoadMapRepository roadMapRepository;

  /**
   * Get roadmap by id
   * 
   * @param roadmapId the roadmap id
   * @return Optional of RoadMap
   */
  public Optional<RoadMap> getRoadmapById(String roadmapId) {
    return roadMapRepository.findByIdAndIsDeletedFalse(roadmapId);
  }

  /**
   * Get a specific node by nodeId from a roadmap
   * 
   * @param roadmapId the roadmap id
   * @param nodeId    the node id
   * @return Optional of Node
   */
  public Optional<Node> getNodeById(String roadmapId, String nodeId) {
    return roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)
        .flatMap(roadMap -> roadMap.getNodes().stream()
            .filter(node -> node.getNodeId().equals(nodeId))
            .findFirst());
  }

  /**
   * Get node by nodeId with roadmap context
   * 
   * @param roadmapId the roadmap id
   * @param nodeId    the node id
   * @return NodeWithRoadmapContext containing node and roadmap info
   */
  public Optional<NodeWithRoadmapContext> getNodeWithContext(String roadmapId, String nodeId) {
    return roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)
        .flatMap(roadMap -> roadMap.getNodes().stream()
            .filter(node -> node.getNodeId().equals(nodeId))
            .findFirst()
            .map(node -> new NodeWithRoadmapContext(node, roadMap.getName(), roadMap.getId())));
  }

  /**
   * Record class to hold node with roadmap context
   */
  public record NodeWithRoadmapContext(
      Node node,
      String roadmapName,
      String roadmapId) {
  }
}
