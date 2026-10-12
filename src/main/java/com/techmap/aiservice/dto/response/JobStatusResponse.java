package com.techmap.aiservice.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.techmap.aiservice.enums.GenerationJobStatus;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class JobStatusResponse {
    String jobId;
    String status;
    Integer progress;

    Map<String, Object> data;
    String errorCode;
    String errorMessage;
    Integer retryCount;
    List<JobStepDto> steps;

    Instant createdAt;
    Instant updatedAt;
    Instant completedAt;
}
