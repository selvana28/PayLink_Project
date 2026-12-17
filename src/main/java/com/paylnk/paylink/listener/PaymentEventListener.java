package com.paylnk.paylink.listener;

import com.paylnk.paylink.domain.enums.NotificationChannel;
import com.paylnk.paylink.event.PaymentOutcomeEvent;
import com.paylnk.paylink.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
public class PaymentEventListener {

    private static final Logger log = LoggerFactory.getLogger(PaymentEventListener.class);

    private final NotificationService notificationService;

    public PaymentEventListener(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @RabbitListener(queues = "${paylink.messaging.notifications-queue:paylink.notifications.queue}")
    public void handlePaymentOutcome(PaymentOutcomeEvent event) {
        if (event == null || event.getAccountId() == null || event.getStatus() == null) {
            log.warn("Ignored malformed payment outcome event: {}", event);
            return;
        }

        String status = event.getStatus().trim().toUpperCase();
        if ("COMPLETED".equals(status)) {
            notificationService.createAndDispatch(
                    event.getPaymentId(),
                    event.getAccountId(),
                    NotificationChannel.SMS,
                    "PAYMENT_COMPLETED_SMS");
            notificationService.createAndDispatch(
                    event.getPaymentId(),
                    event.getAccountId(),
                    NotificationChannel.PUSH,
                    "PAYMENT_COMPLETED_PUSH");
        } else if ("FAILED".equals(status)) {
            notificationService.createAndDispatch(
                    event.getPaymentId(),
                    event.getAccountId(),
                    NotificationChannel.SMS,
                    "PAYMENT_FAILED_SMS");
            notificationService.createAndDispatch(
                    event.getPaymentId(),
                    event.getAccountId(),
                    NotificationChannel.PUSH,
                    "PAYMENT_FAILED_PUSH");
        } else {
            log.debug("No completion/failure notification dispatched for payment status: {}", status);
        }
    }
}