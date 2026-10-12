package com.techmap.aiservice.entity;

import com.techmap.aiservice.enums.StepStatus;
import com.techmap.aiservice.enums.StepType;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.Map;

@Data
@Document(collection = "job_steps")
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@CompoundIndex(name = "job_step_order_idx", def = "{'jobId': 1, 'stepOrder': 1}")
public class JobStep {
    @Id
    String id;

    @Indexed
    String jobId;

    int stepOrder;

    StepType stepType;

    StepStatus status;

    Map<String, Object> input;

    Map<String, Object> output;

    @Builder.Default
    boolean acknowledged = false;

    String errorCode;
    String errorMessage;

    Instant startedAt;
    Instant completedAt;

    Instant createdAt;
    Instant updatedAt;
}
