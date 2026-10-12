package com.techmap.aiservice.dto.response;

import lombok.Data;

@Data
public class N8nEdgeResponse {
    private String edgeId;
    private String source;
    private String target;
    private EdgeStyle style;
}
