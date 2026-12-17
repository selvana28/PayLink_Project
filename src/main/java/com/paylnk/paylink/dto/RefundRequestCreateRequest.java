package com.paylnk.paylink.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public record RefundRequestCreateRequest(
        @NotNull Long requesterAccountId,
        @NotNull @Positive BigDecimal amount,
        @NotBlank String reason
) {
}
