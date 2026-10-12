package com.techmap.aiservice.dto.response;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.util.HashMap;
import java.util.Map;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class EdgeStyle {

    private String sourceHandle;

    private String targetHandle;

    private String type;

    private Boolean animated;

    private Map<String, Object> decoration;

    private Object markerEnd;

    private Object markerStart;

    private Map<String, Object> extra = new HashMap<>();

    @JsonAnySetter
    public void setExtra(String key, Object value) {
        extra.put(key, value);
    }
}