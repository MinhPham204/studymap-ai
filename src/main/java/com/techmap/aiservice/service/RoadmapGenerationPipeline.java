package com.techmap.aiservice.service;

import com.techmap.aiservice.dto.request.GenerateRoadmapRequest;

import java.util.Map;

public interface RoadmapGenerationPipeline {
    void execute(String jobId, GenerateRoadmapRequest request);

    void executeFrom(String jobId, GenerateRoadmapRequest request, int fromStepOrder, Map<String, Object> stepInput);
}
