package com.techmap.aiservice.service;

import com.techmap.aiservice.entity.JobStep;
import com.techmap.aiservice.enums.StepStatus;
import com.techmap.aiservice.enums.StepType;

import java.util.List;
import java.util.Map;

public interface JobStepService {
    void initSteps(String jobId);

    void startStep(String jobId, StepType type, Map<String, Object> input);

    void completeStep(String jobId, StepType type, Map<String, Object> output);

    void failStep(String jobId, StepType type, String errorCode, String errorMessage);

    List<JobStep> getSteps(String jobId);

    void acknowledgeStep(String stepId, String jobId);

    void resetStepsFrom(String jobId, int fromOrder);

    JobStep getStepByIdAndJobId(String stepId, String jobId);

    JobStep getStepByJobIdAndType(String jobId, StepType type);
}
