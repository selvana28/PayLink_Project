package com.paylnk.paylink.biller.integration.api;


public record BillerPaymentResult(
        BillerPaymentStatus status,
        String billerTransactionId,
        String reasonCode,
        String reasonMessage
) {

    public static BillerPaymentResult confirmed(String billerTransactionId) {
        return new BillerPaymentResult(BillerPaymentStatus.CONFIRMED, billerTransactionId, null, null);
    }

    public static BillerPaymentResult refused(String reasonCode, String reasonMessage) {
        return new BillerPaymentResult(BillerPaymentStatus.REFUSED, null, reasonCode, reasonMessage);
    }

    public static BillerPaymentResult pending(String billerTransactionId) {
        return new BillerPaymentResult(BillerPaymentStatus.PENDING, billerTransactionId, null, null);
    }

    public static BillerPaymentResult unknown(String reasonCode, String reasonMessage) {
        return new BillerPaymentResult(BillerPaymentStatus.UNKNOWN, null, reasonCode, reasonMessage);
    }

    public static BillerPaymentResult notFound() {
        return new BillerPaymentResult(BillerPaymentStatus.NOT_FOUND, null, "NOT_FOUND",
                "The biller has no record of this payment");
    }

    public boolean isConfirmed() {
        return status == BillerPaymentStatus.CONFIRMED;
    }
}