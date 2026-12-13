package com.paylnk.paylink.biller.integration.api;

import java.math.BigDecimal;


public record BillerInquiryResult(
        String subscriberIdentifier,
        String customerName,
        BigDecimal amountDue,
        String currency,
        String billerReference
) {}
