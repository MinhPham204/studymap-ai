package com.techmap.aiservice.entity;

import com.techmap.aiservice.enums.GenerationJobStatus;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Transient;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.Map;

@Data
@Document(collection = "roadmap_generation_jobs")
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@CompoundIndex(name = "user_created_idx", def = "{'userId': 1, 'createdAt': -1}")
@CompoundIndex(name = "user_active_job_idx", def = "{'userId': 1, 'status': 1}")
public class RoadmapGenerationJob {
    @Id
    String id;

    @Indexed(unique = true)
    String jobId;

    @Indexed
    String userId;

    String scope;
    String mode;

    // Request details
    String topic;
    String description;
    Integer maxNodes;
    String roadmapCategoryId;

    // Job lifecycle
    @Indexed
    GenerationJobStatus status;
    Integer progress;

    // Current pipeline step tracking
    Integer currentStepOrder;

    // Results (populated on COMPLETED)
    Map<String, Object> result;

    // Error info (populated on FAILED)
    String errorCode;
    String errorMessage;

    // Reference of the latest credit debit for this job; the FAILED path refunds exactly this run.
    String creditReference;

    // Retry tracking
    Integer retryCount;
    Instant lastRetryAt;

    // Timestamps
    @Indexed
    Instant createdAt;
    Instant updatedAt;
    Instant completedAt;

    @Indexed(expireAfterSeconds = 0)
    Instant expireAt;
}
