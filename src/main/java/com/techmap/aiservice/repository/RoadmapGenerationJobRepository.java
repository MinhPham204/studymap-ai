package com.techmap.aiservice.repository;

import com.techmap.aiservice.entity.RoadmapGenerationJob;
import com.techmap.aiservice.enums.GenerationJobStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface RoadmapGenerationJobRepository extends MongoRepository<RoadmapGenerationJob, String> {
    java.util.Optional<com.techmap.aiservice.entity.RoadmapGenerationJob> findByCreditReference(String creditReference);

    Optional<RoadmapGenerationJob> findByJobId(String jobId);

    Page<RoadmapGenerationJob> findByUserId(String userId, Pageable pageable);

    Page<RoadmapGenerationJob> findByUserIdAndStatus(String userId, GenerationJobStatus status, Pageable pageable);

    Optional<RoadmapGenerationJob> findFirstByUserIdAndStatus(String userId, GenerationJobStatus status);
}
