package com.paylnk.paylink.exception;

import org.springframework.http.HttpStatus;

public class ResourceNotFoundException extends PaylinkException {
    public ResourceNotFoundException(String message) {
        super("NOT_FOUND", message, HttpStatus.NOT_FOUND);
    }
}