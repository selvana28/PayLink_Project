package com.paylnk.paylink.biller.catalog.dto;

import com.paylnk.paylink.biller.catalog.domain.BillerProtocol;

import java.time.Instant;

public record BillerWriteRequest(
        Long actorAccountId,
        String reason,
        String code,
        String name,
        BillerProtocol protocol,
        Boolean promoFeeZero,
        Instant promoStartAt,
        Instant promoEndAt
) {}