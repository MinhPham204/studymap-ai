package com.techmap.aiservice.enums;

public enum GenerationJobStatus {
    PENDING("PENDING"),
    PROCESSING("PROCESSING"),
    COMPLETED("COMPLETED"),
    FAILED("FAILED");

    private final String value;

    GenerationJobStatus(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }

    public static GenerationJobStatus fromValue(String value) {
        for (GenerationJobStatus status : GenerationJobStatus.values()) {
            if (status.value.equalsIgnoreCase(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("Unknown status: " + value);
    }
}
