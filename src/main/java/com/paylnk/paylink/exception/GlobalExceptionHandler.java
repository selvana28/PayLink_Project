package com.paylnk.paylink.exception;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(PaylinkException.class)
    public ResponseEntity<?> handlePaylinkException(PaylinkException ex) {
        return ResponseEntity.status(ex.getStatus()).body(Map.of(
                "timestamp", Instant.now().toString(),
                "errorCode", ex.getErrorCode(),
                "message", ex.getMessage()
        ));
    }
}