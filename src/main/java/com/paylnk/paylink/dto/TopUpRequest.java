package com.paylnk.paylink.dto;

import java.math.BigDecimal;

public record TopUpRequest(
        BigDecimal amount,
        String idempotencyKey,
        String referenceCode
) {}