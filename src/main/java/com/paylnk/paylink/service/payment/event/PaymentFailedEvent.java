package com.paylnk.paylink.service.payment.event;

/** Published inside TX6 (biller refused / callback failure / retry refused / Support resolved as failed). */
public record PaymentFailedEvent(Long paymentId, String paymentReference, Long customerWalletId, String reason) {
}
