package com.paylnk.paylink.dto;

import com.paylnk.paylink.domain.enums.PaymentStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Support "Review & Resolve" of an UNKNOWN payment. outcome is COMPLETED or FAILED. */
public record PaymentResolveRequest(
        @NotNull Long actorAccountId,
        @NotNull PaymentStatus outcome,
        @NotBlank String reason,
        String receiptReference
) {
}
