package com.paylnk.paylink.service.payment;

/**
 * A guarded UPDATE changed 0 rows: another thread already moved the payment.
 * Runtime exception, so the surrounding transaction rolls back and no ledger rows survive.
 */
public class ConcurrentPaymentUpdateException extends RuntimeException {

    public ConcurrentPaymentUpdateException(String message) {
        super(message);
    }
}
