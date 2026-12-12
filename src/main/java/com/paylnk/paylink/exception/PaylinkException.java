package com.paylnk.paylink.exception;

import org.springframework.http.HttpStatus;

public class PaylinkException extends RuntimeException {
    private final HttpStatus status;
    private final String errorCode;

    public PaylinkException(String errorCode, String message, HttpStatus status) {
        super(message);
        this.errorCode = errorCode;
        this.status = status;
    }

    public HttpStatus getStatus() { return status; }
    public String getErrorCode() { return errorCode; }
}