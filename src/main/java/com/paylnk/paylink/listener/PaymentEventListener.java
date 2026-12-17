package com.paylnk.paylink.listener;

import com.paylnk.paylink.domain.enums.NotificationChannel;
import com.paylnk.paylink.event.PaymentEvent;
import com.paylnk.paylink.event.PaymentEventType;
import com.paylnk.paylink.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.util.List;

// Consumes payment events from RabbitMQ and creates one notification per channel
@Component
public class PaymentEventListener {

    private static final Logger log = LoggerFactory.getLogger(PaymentEventListener.class);

    // Used when the event does not say which channels the customer wants
    static final List<NotificationChannel> DEFAULT_CHANNELS = List.of(NotificationChannel.SMS, NotificationChannel.PUSH);

    private final NotificationService notificationService;

    public PaymentEventListener(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @RabbitListener(queues = "${paylink.messaging.notifications-queue:paylink.notifications.queue}")
    public void handlePaymentEvent(PaymentEvent event) {
        if (event == null || event.accountId() == null || event.eventType() == null) {
            log.warn("Ignored malformed payment event: {}", event);
            return;
        }

        String templatePrefix = templatePrefix(event.eventType());
        List<NotificationChannel> channels = event.preferredChannels() != null && !event.preferredChannels().isEmpty()
                ? event.preferredChannels()
                : DEFAULT_CHANNELS;

        for (NotificationChannel channel : channels) {
            notificationService.createAndDispatch(
                    event.paymentId(),
                    event.accountId(),
                    channel,
                    templatePrefix + "_" + channel.name());
        }
    }

    private String templatePrefix(PaymentEventType eventType) {
        return switch (eventType) {
            case PAYMENT_COMPLETED -> "PAYMENT_COMPLETED";
            case PAYMENT_FAILED -> "PAYMENT_FAILED";
            case REFUND_COMPLETED -> "REFUND_COMPLETED";
        };
    }
}
