package com.paylnk.paylink.dto;

import java.math.BigDecimal;

// Tier input DTO for fee calculation
public record FeeTierDto(
        int tierOrder,
        BigDecimal maxAmountThreshold,
        BigDecimal tierFee) {
}