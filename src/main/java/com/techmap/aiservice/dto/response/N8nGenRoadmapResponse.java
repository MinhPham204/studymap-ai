package com.techmap.aiservice.dto.response;

import lombok.AccessLevel;
import lombok.Data;
import lombok.experimental.FieldDefaults;

import java.util.List;

@Data
@FieldDefaults(level = AccessLevel.PRIVATE)
public class N8nGenRoadmapResponse {
    String name;

    String description;

    String roadmapCategoryId;

    List<N8nNodeResponse> nodes;

    List<N8nEdgeResponse> edges;
}
