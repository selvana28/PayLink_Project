package com.paylnk.paylink.biller.catalog.dto;

import com.paylnk.paylink.biller.catalog.domain.FeeType;
import com.paylnk.paylink.biller.catalog.domain.ServiceCategory;

import java.math.BigDecimal;
import java.util.List;

public record BillerServiceResponse(
        Long id,
        Long billerId,
        String billerCode,
        String name,
        ServiceCategory category,
        List<RequiredFieldDto> requiredFields,
        BigDecimal minAmount,
        BigDecimal maxAmount,
        FeeType feeType,
        BigDecimal feeValue,
        BigDecimal minFee,
        boolean supportsLiveInquiry,
        boolean active
) {}