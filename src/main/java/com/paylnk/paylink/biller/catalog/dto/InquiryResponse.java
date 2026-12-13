package com.paylnk.paylink.biller.catalog.dto;

import java.math.BigDecimal;

public record InquiryResponse(
        Long serviceId,
        String billerCode,
        String subscriberIdentifier,
        String customerName,
        BigDecimal billAmount,
        String currency,
        String billerReference,
        BigDecimal fee,
        BigDecimal total
) {}