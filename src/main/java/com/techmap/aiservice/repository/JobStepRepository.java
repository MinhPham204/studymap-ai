package com.techmap.aiservice.repository;

import com.techmap.aiservice.entity.JobStep;
import com.techmap.aiservice.enums.StepType;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface JobStepRepository extends MongoRepository<JobStep, String> {
    List<JobStep> findByJobIdOrderByStepOrderAsc(String jobId);

    Optional<JobStep> findByJobIdAndStepType(String jobId, StepType stepType);

    Optional<JobStep> findByIdAndJobId(String id, String jobId);
}
