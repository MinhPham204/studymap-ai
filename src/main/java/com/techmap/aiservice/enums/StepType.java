package com.techmap.aiservice.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum StepType {
    RESEARCH(1),
    STRUCTURE(2),
    LAYOUT(3),
    CONTENT_EXPANSION(4);

    private final int order;
}
