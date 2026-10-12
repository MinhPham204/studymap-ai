package com.techmap.aiservice.repository;

import com.techmap.aiservice.entity.roadmap.RoadMap;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface RoadMapRepository extends MongoRepository<RoadMap, String> {

  Optional<RoadMap> findByIdAndIsDeletedFalse(String id);

  @Query(value = "{ '_id': ?0, 'is_deleted': false }", fields = "{ 'nodes': 1 }")
  Optional<RoadMap> findNodesById(String roadmapId);
}
