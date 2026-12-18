package com.paylnk.paylink.dto;

import com.paylnk.paylink.domain.enums.FeeType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

// Input contract for payment fee and commission calculation
public record FeeCalculationRequest(
        Long billerServiceId,
        Long agentAccountId,
        BigDecimal billAmount,
        FeeType feeType,
        BigDecimal feeValue,
        BigDecimal minFee,
        List<FeeTierDto> tiers,
        boolean promoFeeZero,
        Instant promoStartAt,
        Instant promoEndAt,
        Instant evaluatedAt) {
}