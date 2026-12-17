package com.paylnk.paylink.dto;

import com.paylnk.paylink.domain.entity.Payment;
import com.paylnk.paylink.domain.enums.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;

public record PaymentResponse(
        Long paymentId,
        String paymentReference,
        PaymentStatus status,
        BigDecimal billAmount,
        BigDecimal feeAmount,
        BigDecimal commissionAmount,
        BigDecimal totalAmount,
        String receiptReference,
        String failureReason,
        Instant createdAt
) {
    public static PaymentResponse from(Payment p) {
        return new PaymentResponse(p.getId(), p.getPaymentReference(), p.getStatus(), p.getBillAmount(),
                p.getFeeAmount(), p.getCommissionAmount(), p.getTotalAmount(), p.getReceiptReference(),
                p.getFailureReason(), p.getCreatedAt());
    }
}
