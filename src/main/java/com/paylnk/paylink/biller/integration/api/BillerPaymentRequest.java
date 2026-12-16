package com.paylnk.paylink.biller.integration.api;

import java.math.BigDecimal;



public record BillerPaymentRequest(
        String paymentReference,
        String subscriberIdentifier,
        BigDecimal amount,
        String callbackUrl
) {}