package com.paylnk.paylink.service.payment.recovery;

public record RetryTicket(Long paymentId, String paymentReference, Long billerServiceId, int retryCount) {
}
