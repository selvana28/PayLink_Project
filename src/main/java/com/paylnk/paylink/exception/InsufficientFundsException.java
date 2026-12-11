package com.paylnk.paylink.exception;

import org.springframework.http.HttpStatus;

public class InsufficientFundsException extends PaylinkException {
    public InsufficientFundsException(String message) {
        super("INSUFFICIENT_FUNDS", message, HttpStatus.UNPROCESSABLE_CONTENT);
    }
}