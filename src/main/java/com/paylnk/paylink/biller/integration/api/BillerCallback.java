package com.paylnk.paylink.biller.integration.api;

public record BillerCallback(
        String billerCode,
        String paymentReference,
        BillerPaymentStatus status,
        String billerTransactionId,
        String reason,
        String rawPayload
) {}