package com.paylnk.paylink.event;

import com.paylnk.paylink.domain.enums.NotificationChannel;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

// Single event contract published by Payment Processing and consumed by Notifications (JSON over RabbitMQ).
// accountId = the paying customer; agentAccountId = agent if the payment was made at an agent terminal.
// failureReason is only set for PAYMENT_FAILED.
public record PaymentEvent(
        PaymentEventType eventType,
        Long paymentId,
        Long accountId,
        Long agentAccountId,
        BigDecimal totalAmount,
        String currency,
        List<NotificationChannel> preferredChannels,
        Instant occurredAt,
        String failureReason) {

    public PaymentEvent(PaymentEventType eventType,
            Long paymentId,
            Long accountId,
            Long agentAccountId,
            BigDecimal totalAmount,
            String currency,
            List<NotificationChannel> preferredChannels,
            Instant occurredAt) {
        this(eventType, paymentId, accountId, agentAccountId, totalAmount, currency, preferredChannels, occurredAt,
                null);
    }
}
