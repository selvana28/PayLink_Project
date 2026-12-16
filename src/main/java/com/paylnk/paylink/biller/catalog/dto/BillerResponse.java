package com.paylnk.paylink.biller.catalog.dto;

import com.paylnk.paylink.biller.catalog.domain.BillerProtocol;

import java.time.Instant;
import java.util.List;

public record BillerResponse(
        Long id,
        String code,
        String name,
        BillerProtocol protocol,
        boolean active,
        boolean promoFeeZero,
        Instant promoStartAt,
        Instant promoEndAt,
        List<BillerServiceResponse> services
) {}