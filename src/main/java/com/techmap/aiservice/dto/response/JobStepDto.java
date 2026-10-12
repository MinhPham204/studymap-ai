package com.techmap.aiservice.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.techmap.aiservice.enums.StepStatus;
import com.techmap.aiservice.enums.StepType;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.time.Instant;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class JobStepDto {
    String stepId;
    StepType stepType;
    int stepOrder;
    StepStatus status;
    boolean acknowledged;
    String errorCode;
    String errorMessage;
    Instant startedAt;
    Instant completedAt;
}
