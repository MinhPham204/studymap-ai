package com.techmap.aiservice.exception;

public class N8nTimeoutException extends RuntimeException {
    public N8nTimeoutException(String message) {
        super(message);
    }

    public N8nTimeoutException(String message, Throwable cause) {
        super(message, cause);
    }
}
