package com.paylnk.paylink.service.payment;

import java.math.BigDecimal;

/** Everything TX1 needs to create the payment row. */
public record PaymentDraft(String paymentReference, String idempotencyKey, String payloadHash,
                           Long customerWalletId, Long agentAccountId, Long billerServiceId,
                           String subscriberIdentifier, BigDecimal billAmount,
                           BigDecimal feeAmount, BigDecimal commissionAmount, BigDecimal totalAmount) {
}
