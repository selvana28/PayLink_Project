package com.paylnk.paylink.biller.catalog.dto;

import com.paylnk.paylink.biller.catalog.domain.FeeType;
import com.paylnk.paylink.biller.catalog.domain.ServiceCategory;

import java.math.BigDecimal;
import java.util.List;

public record ServiceWriteRequest(
        Long actorAccountId,
        String reason,
        String name,
        ServiceCategory category,
        List<RequiredFieldDto> requiredFields,
        BigDecimal minAmount,
        BigDecimal maxAmount,
        FeeType feeType,
        BigDecimal feeValue,
        BigDecimal minFee,
        Boolean supportsLiveInquiry
) {}
