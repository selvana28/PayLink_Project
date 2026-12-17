package com.paylnk.paylink.dto;

import jakarta.validation.constraints.NotNull;

public record RefundReviewRequest(
        @NotNull Long reviewerAccountId,
        boolean approve,
        String note
) {
}
