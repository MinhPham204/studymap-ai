package com.techmap.aiservice.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

@Getter
public enum ErrorCode {
    UNCATEGORIZED_EXCEPTION(9999, "Uncategorized error.", HttpStatus.INTERNAL_SERVER_ERROR),
    NODE_CHAT_FORBIDDEN(4010, "You cannot access this node or chat session.", HttpStatus.FORBIDDEN),
    NODE_CHAT_SOURCE_NOT_FOUND(4011, "Node source not found.", HttpStatus.NOT_FOUND),
    NODE_CHAT_SOURCE_UNAVAILABLE(4012, "Node source is temporarily unavailable.", HttpStatus.SERVICE_UNAVAILABLE),
    NODE_CHAT_SOURCE_CHANGED(4013, "Node source changed. Reload before asking again.", HttpStatus.CONFLICT),
    NODE_CHAT_UNAVAILABLE(4014, "Chat is temporarily unavailable. Please try again.", HttpStatus.SERVICE_UNAVAILABLE),
    NODE_CHAT_SOURCE_TOO_LARGE(4015, "Node content exceeds the chat source limit.", HttpStatus.PAYLOAD_TOO_LARGE),
    AI_INSUFFICIENT_CREDITS(4020, "Not enough credits for this AI task.", HttpStatus.PAYMENT_REQUIRED),
    AI_CREDIT_UNAVAILABLE(4021, "Credit service is temporarily unavailable. Please try again.", HttpStatus.SERVICE_UNAVAILABLE),
    AI_CREDIT_CONFLICT(4022, "This request key was already used.", HttpStatus.CONFLICT),
    AI_CHAT_DAILY_LIMIT(4030, "You have used all chatbot questions for today.", HttpStatus.TOO_MANY_REQUESTS),
    ACCESS_DENIED(4001, "Access denied.", HttpStatus.FORBIDDEN),
    INVALID_REQUEST(4000, "Invalid request.", HttpStatus.BAD_REQUEST);


    ErrorCode(int code, String message, HttpStatusCode statusCode){
        this.code = code;
        this.message = message;
        this.statusCode = statusCode;
    }

    public static String getMessageByCode(int code){
        for(ErrorCode errorCode : ErrorCode.values()){
            if(errorCode.code == code){
                return errorCode.message;
            }
        }
        return null;
    }

    private final int code;
    private final String message;
    private final HttpStatusCode statusCode;
}
