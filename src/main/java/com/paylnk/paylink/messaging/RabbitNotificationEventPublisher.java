package com.paylnk.paylink.messaging;

import com.paylnk.paylink.event.PaymentEvent;
import com.paylnk.paylink.event.PaymentEventType;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

// Publishes events to RabbitMQ exchange using routing keys by event type
@Component
public class RabbitNotificationEventPublisher implements NotificationEventPublisher {

    private final RabbitTemplate rabbitTemplate;

    public RabbitNotificationEventPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    @Override
    public void publishPaymentEvent(PaymentEvent event) {
        if (event == null || event.eventType() == null) {
            throw new IllegalArgumentException("Payment event and eventType are required");
        }
        String routingKey = resolveRoutingKey(event.eventType());
        rabbitTemplate.convertAndSend(NotificationRabbitConfig.PAYLINK_EVENTS_EXCHANGE, routingKey, event);
    }

    private String resolveRoutingKey(PaymentEventType eventType) {
        return switch (eventType) {
            case PAYMENT_COMPLETED -> NotificationRabbitConfig.PAYMENT_COMPLETED_ROUTING_KEY;
            case PAYMENT_FAILED -> NotificationRabbitConfig.PAYMENT_FAILED_ROUTING_KEY;
            case REFUND_COMPLETED -> NotificationRabbitConfig.REFUND_COMPLETED_ROUTING_KEY;
        };
    }
}