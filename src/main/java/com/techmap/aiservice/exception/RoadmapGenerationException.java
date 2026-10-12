package com.techmap.aiservice.exception;

import com.techmap.aiservice.enums.N8nErrorCode;
import lombok.Getter;

@Getter
public class RoadmapGenerationException extends RuntimeException {
    private final N8nErrorCode errorCode;

    public RoadmapGenerationException(N8nErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public RoadmapGenerationException(N8nErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }
}
