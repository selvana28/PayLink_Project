package com.paylnk.paylink.messaging;

import com.paylnk.paylink.event.PaymentEvent;
import com.paylnk.paylink.event.PaymentEventType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class NotificationEventPublisherTest {

    private RecordingRabbitTemplate rabbitTemplate;
    private NotificationEventPublisher publisher;

    @BeforeEach
    void setUp() {
        rabbitTemplate = new RecordingRabbitTemplate();
        publisher = new RabbitNotificationEventPublisher(rabbitTemplate);
    }

    @Test
    void shouldPublishPaymentCompletedEventToNotificationRoutingKey() {
        // Publish completed payment event
        PaymentEvent event = new PaymentEvent(
                PaymentEventType.PAYMENT_COMPLETED,
                101L,
                10L,
                20L,
                new BigDecimal("352.50"),
                "EGP",
                java.util.List.of(
                        com.paylnk.paylink.domain.enums.NotificationChannel.PUSH,
                        com.paylnk.paylink.domain.enums.NotificationChannel.SMS),
                Instant.parse("2026-12-16T02:05:00Z"));

        publisher.publishPaymentEvent(event);

        assertEquals(1, rabbitTemplate.sentMessages.size());
        SentMessage sent = rabbitTemplate.sentMessages.get(0);
        assertEquals(NotificationRabbitConfig.PAYLINK_EVENTS_EXCHANGE, sent.exchange());
        assertEquals(NotificationRabbitConfig.PAYMENT_COMPLETED_ROUTING_KEY, sent.routingKey());
        assertNotNull(sent.payload());
    }

    @Test
    void shouldPublishPaymentFailedEventToFailedRoutingKey() {
        // Publish failed payment event
        PaymentEvent event = new PaymentEvent(
                PaymentEventType.PAYMENT_FAILED,
                102L,
                10L,
                null,
                new BigDecimal("150.00"),
                "EGP",
                List.of(com.paylnk.paylink.domain.enums.NotificationChannel.PUSH),
                Instant.parse("2026-12-16T02:06:00Z"));

        publisher.publishPaymentEvent(event);

        assertEquals(1, rabbitTemplate.sentMessages.size());
        SentMessage sent = rabbitTemplate.sentMessages.get(0);
        assertEquals(NotificationRabbitConfig.PAYMENT_FAILED_ROUTING_KEY, sent.routingKey());
    }

    private record SentMessage(String exchange, String routingKey, Object payload) {
    }

    private static class RecordingRabbitTemplate extends RabbitTemplate {
        private final java.util.List<SentMessage> sentMessages = new java.util.ArrayList<>();

        @Override
        public void convertAndSend(String exchange, String routingKey, Object object) {
            sentMessages.add(new SentMessage(exchange, routingKey, object));
        }
    }
}