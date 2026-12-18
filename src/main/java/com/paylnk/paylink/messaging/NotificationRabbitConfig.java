package com.paylnk.paylink.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// Configures exchange, queue, and routing bindings for payment events
@Configuration
public class NotificationRabbitConfig {

    public static final String PAYLINK_EVENTS_EXCHANGE = "paylink.events.exchange";
    public static final String NOTIFICATIONS_QUEUE = "paylink.notifications.queue";
    public static final String PAYMENT_COMPLETED_ROUTING_KEY = "payment.completed";
    public static final String PAYMENT_FAILED_ROUTING_KEY = "payment.failed";
    public static final String REFUND_COMPLETED_ROUTING_KEY = "refund.completed";

    // Events travel as JSON (Jackson 3, Spring AMQP 4); records are not Serializable, so the default converter fails.
    // Spring Boot picks up this single MessageConverter bean for both RabbitTemplate and @RabbitListener.
    @Bean
    public MessageConverter paylinkMessageConverter() {
        return new JacksonJsonMessageConverter("com.paylnk.paylink.event");
    }

    @Bean
    public TopicExchange paylinkEventsExchange() {
        return new TopicExchange(PAYLINK_EVENTS_EXCHANGE, true, false);
    }

    @Bean
    public Queue notificationsQueue() {
        return new Queue(NOTIFICATIONS_QUEUE, true);
    }

    @Bean
    public Binding paymentCompletedBinding(Queue notificationsQueue, TopicExchange paylinkEventsExchange) {
        return BindingBuilder.bind(notificationsQueue)
                .to(paylinkEventsExchange)
                .with(PAYMENT_COMPLETED_ROUTING_KEY);
    }

    @Bean
    public Binding paymentFailedBinding(Queue notificationsQueue, TopicExchange paylinkEventsExchange) {
        return BindingBuilder.bind(notificationsQueue)
                .to(paylinkEventsExchange)
                .with(PAYMENT_FAILED_ROUTING_KEY);
    }

    @Bean
    public Binding refundCompletedBinding(Queue notificationsQueue, TopicExchange paylinkEventsExchange) {
        return BindingBuilder.bind(notificationsQueue)
                .to(paylinkEventsExchange)
                .with(REFUND_COMPLETED_ROUTING_KEY);
    }
}