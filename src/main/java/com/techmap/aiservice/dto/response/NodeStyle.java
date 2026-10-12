package com.techmap.aiservice.dto.response;

import lombok.Data;

import java.util.Map;

@Data
public class NodeStyle {
    private Position position;

    private Measured measured;

    private String type;

    private Map<String, Object> decoration;
}
