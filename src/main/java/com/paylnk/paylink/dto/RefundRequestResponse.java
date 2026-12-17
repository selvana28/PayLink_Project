package com.paylnk.paylink.dto;

import com.paylnk.paylink.domain.entity.RefundRequest;
import com.paylnk.paylink.domain.enums.RefundStatus;

import java.math.BigDecimal;
import java.time.Instant;

public record RefundRequestResponse(
        Long id,
        Long paymentId,
        BigDecimal amount,
        String reason,
        RefundStatus status,
        Instant createdAt,
        Instant resolvedAt
) {
    public static RefundRequestResponse from(RefundRequest r) {
        return new RefundRequestResponse(r.getId(), r.getPaymentId(), r.getAmount(), r.getReason(),
                r.getStatus(), r.getCreatedAt(), r.getResolvedAt());
    }
}
