package com.paylnk.paylink.service.payment.event;

import java.math.BigDecimal;

/** Published inside the refund transaction of diagram 05 (RELEASE + FAILED -> REFUNDED). */
public record PaymentRefundedEvent(Long paymentId, String paymentReference, Long customerWalletId,
                                   BigDecimal releasedAmount, String failureReason) {
}
