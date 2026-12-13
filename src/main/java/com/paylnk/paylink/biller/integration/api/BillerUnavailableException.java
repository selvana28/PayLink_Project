package com.paylnk.paylink.biller.integration.api;

import com.paylnk.paylink.exception.PaylinkException;
import org.springframework.http.HttpStatus;

/** A bill inquiry could not be answered (timeout, outage, bad answer). No payment exists yet. */
public class BillerUnavailableException extends PaylinkException {
    public BillerUnavailableException(String billerCode, String detail) {
        super("BILLER_UNAVAILABLE", "Biller " + billerCode + " is not available right now: " + detail,
                HttpStatus.SERVICE_UNAVAILABLE);
    }
}