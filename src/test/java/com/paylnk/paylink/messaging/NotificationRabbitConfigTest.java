package com.paylnk.paylink.messaging;

import com.paylnk.paylink.domain.enums.NotificationChannel;
import com.paylnk.paylink.event.PaymentEvent;
import com.paylnk.paylink.event.PaymentEventType;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.MessageConverter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NotificationRabbitConfigTest {

    private final NotificationRabbitConfig config = new NotificationRabbitConfig();

    @Test
    void shouldDeclareDurableExchangeQueueAndAllThreeRoutingBindings() {
        TopicExchange exchange = config.paylinkEventsExchange();
        Queue queue = config.notificationsQueue();
        Binding completed = config.paymentCompletedBinding(queue, exchange);
        Binding failed = config.paymentFailedBinding(queue, exchange);
        Binding refunded = config.refundCompletedBinding(queue, exchange);

        assertEquals(NotificationRabbitConfig.PAYLINK_EVENTS_EXCHANGE, exchange.getName());
        assertTrue(exchange.isDurable());
        assertFalse(exchange.isAutoDelete());

        assertEquals(NotificationRabbitConfig.NOTIFICATIONS_QUEUE, queue.getName());
        assertTrue(queue.isDurable());

        assertEquals(NotificationRabbitConfig.NOTIFICATIONS_QUEUE, completed.getDestination());
        assertEquals(NotificationRabbitConfig.PAYMENT_COMPLETED_ROUTING_KEY, completed.getRoutingKey());
        assertEquals(NotificationRabbitConfig.PAYMENT_FAILED_ROUTING_KEY, failed.getRoutingKey());
        assertEquals(NotificationRabbitConfig.REFUND_COMPLETED_ROUTING_KEY, refunded.getRoutingKey());
    }

    @Test
    void shouldPublishRefundCompletedEventAndRejectInvalidEvents() {
        List<String> routed = new ArrayList<>();
        RabbitTemplate recordingTemplate = new RabbitTemplate() {
            @Override
            public void convertAndSend(String exchange, String routingKey, Object object) {
                routed.add(exchange + ":" + routingKey);
            }
        };
        RabbitNotificationEventPublisher publisher = new RabbitNotificationEventPublisher(recordingTemplate);

        PaymentEvent refundEvent = new PaymentEvent(
                PaymentEventType.REFUND_COMPLETED,
                200L,
                10L,
                null,
                new BigDecimal("102.50"),
                "EGP",
                List.of(NotificationChannel.SMS, NotificationChannel.PUSH),
                Instant.parse("2026-12-18T12:00:00Z"),
                "AquaCo refused");
        publisher.publishPaymentEvent(refundEvent);

        assertEquals(
                List.of(NotificationRabbitConfig.PAYLINK_EVENTS_EXCHANGE
                        + ":" + NotificationRabbitConfig.REFUND_COMPLETED_ROUTING_KEY),
                routed);

        assertThrows(IllegalArgumentException.class, () -> publisher.publishPaymentEvent(null));
        PaymentEvent missingType = new PaymentEvent(
                null, 200L, 10L, null, new BigDecimal("10.00"), "EGP", List.of(), Instant.now(), null);
        assertThrows(IllegalArgumentException.class, () -> publisher.publishPaymentEvent(missingType));
    }

    @Test
    void shouldRoundTripAllPaymentEventTypesWithExactDecimalsAndNullableFields() {
        MessageConverter converter = config.paylinkMessageConverter();

        PaymentEvent completed = new PaymentEvent(
                PaymentEventType.PAYMENT_COMPLETED,
                1L,
                2L,
                null,
                new BigDecimal("352.50"),
                "EGP",
                null,
                Instant.parse("2026-12-18T12:01:00Z"),
                null);
        PaymentEvent refunded = new PaymentEvent(
                PaymentEventType.REFUND_COMPLETED,
                3L,
                4L,
                5L,
                new BigDecimal("100.00"),
                "EGP",
                List.of(NotificationChannel.EMAIL, NotificationChannel.SMS),
                Instant.parse("2026-12-18T12:02:00Z"),
                "Hold released after biller refusal");

        for (PaymentEvent original : List.of(completed, refunded)) {
            Message message = converter.toMessage(original, new MessageProperties());
            Object restoredObj = converter.fromMessage(message);
            assertInstanceOf(PaymentEvent.class, restoredObj);
            PaymentEvent restored = (PaymentEvent) restoredObj;
            assertEquals(original, restored);
            assertEquals(0, original.totalAmount().compareTo(restored.totalAmount()));
        }

        Message completedMsg = converter.toMessage(completed, new MessageProperties());
        PaymentEvent restoredCompleted = (PaymentEvent) converter.fromMessage(completedMsg);
        assertNull(restoredCompleted.agentAccountId());
        assertNull(restoredCompleted.failureReason());
    }
}
