package com.paylnk.paylink.service.payment.event;

import java.math.BigDecimal;

/**
 * Published INSIDE the TX5 transaction. Consumers (Person 4: notifications, RabbitMQ) must listen with
 * {@code @TransactionalEventListener(phase = AFTER_COMMIT)} so nothing is sent for a rolled-back payment
 * and a slow SMS provider can never block the payment. Agree the payload with Person 4.
 */
public record PaymentCompletedEvent(Long paymentId, String paymentReference, Long customerWalletId,
                                    BigDecimal totalAmount, String receiptReference) {
}
