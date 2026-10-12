package com.techmap.aiservice.dto.response;

import lombok.Data;

@Data
public class N8nNodeResponse {
    private String nodeId;

    private String content;

    private String label;

    private String trackingStatus;

    private String nodeType;

    private NodeStyle style;
}
