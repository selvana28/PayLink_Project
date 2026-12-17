package com.paylnk.paylink.service.payment;

/**
 * Thrown inside TX2 to roll it back when a business rule refuses the payment
 * (wallet suspended, blocked account, fraud limit, insufficient funds).
 * PaymentService catches it AFTER the rollback and records REJECTED in TX3 (new transaction).
 * Deliberately not a PaylinkException, so it can never be swallowed by the REST error handler.
 */
public class PaymentRejectedException extends RuntimeException {

    private final String code;

    public PaymentRejectedException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
