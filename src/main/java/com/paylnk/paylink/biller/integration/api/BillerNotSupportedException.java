package com.paylnk.paylink.biller.integration.api;

import com.paylnk.paylink.exception.PaylinkException;
import org.springframework.http.HttpStatus;

/** No adapter is registered for the biller code. */
public class BillerNotSupportedException extends PaylinkException {
    public BillerNotSupportedException(String billerCode) {
        super("BILLER_NOT_SUPPORTED", "No integration is registered for biller: " + billerCode,
                HttpStatus.NOT_FOUND);
    }
}