package com.paylnk.paylink.dto;

import java.math.BigDecimal;

// Calculated breakdown returned to payment flow
public record FeeCalculationResult(
        BigDecimal billAmount,
        BigDecimal feeAmount,
        BigDecimal commissionAmount,
        BigDecimal totalAmount,
        boolean promotionApplied) {
}