package com.paylnk.paylink.biller.integration.api;

import com.paylnk.paylink.exception.PaylinkException;
import org.springframework.http.HttpStatus;

public class BillNotFoundException extends PaylinkException {
    public BillNotFoundException(String message) {
        super("BILL_NOT_FOUND", message, HttpStatus.NOT_FOUND);
    }
}