package com.paylnk.paylink.event;

import com.paylnk.paylink.domain.enums.NotificationChannel;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

// Event payload published to RabbitMQ for downstream observers
public record PaymentEvent(
        PaymentEventType eventType,
        Long paymentId,
        Long accountId,
        Long agentAccountId,
        BigDecimal totalAmount,
        String currency,
        List<NotificationChannel> preferredChannels,
        Instant occurredAt) {
}