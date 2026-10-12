package com.techmap.aiservice.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

@Getter
public enum ErrorCode {
    UNCATEGORIZED_EXCEPTION(9999, "Uncategorized error.", HttpStatus.INTERNAL_SERVER_ERROR),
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
