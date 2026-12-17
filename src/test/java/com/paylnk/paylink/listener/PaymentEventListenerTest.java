package com.paylnk.paylink.listener;

import com.paylnk.paylink.domain.enums.NotificationChannel;
import com.paylnk.paylink.event.PaymentOutcomeEvent;
import com.paylnk.paylink.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class PaymentEventListenerTest {

    @Mock
    private NotificationService notificationService;

    @InjectMocks
    private PaymentEventListener paymentEventListener;

    @Test
    void shouldDispatchSmsAndPushNotificationsWhenPaymentCompleted() {
        PaymentOutcomeEvent event = new PaymentOutcomeEvent();
        event.setPaymentId(100L);
        event.setAccountId(200L);
        event.setStatus("COMPLETED");

        paymentEventListener.handlePaymentOutcome(event);

        verify(notificationService).createAndDispatch(
                100L, 200L, NotificationChannel.SMS, "PAYMENT_COMPLETED_SMS");
        verify(notificationService).createAndDispatch(
                100L, 200L, NotificationChannel.PUSH, "PAYMENT_COMPLETED_PUSH");
    }

    @Test
    void shouldDispatchSmsAndPushNotificationsWhenPaymentFailed() {
        PaymentOutcomeEvent event = new PaymentOutcomeEvent();
        event.setPaymentId(101L);
        event.setAccountId(201L);
        event.setStatus("failed");

        paymentEventListener.handlePaymentOutcome(event);

        verify(notificationService).createAndDispatch(
                101L, 201L, NotificationChannel.SMS, "PAYMENT_FAILED_SMS");
        verify(notificationService).createAndDispatch(
                101L, 201L, NotificationChannel.PUSH, "PAYMENT_FAILED_PUSH");
    }

    @Test
    void shouldIgnoreMalformedEvent() {
        PaymentOutcomeEvent missingAccount = new PaymentOutcomeEvent();
        missingAccount.setPaymentId(102L);
        missingAccount.setStatus("COMPLETED");

        paymentEventListener.handlePaymentOutcome(null);
        paymentEventListener.handlePaymentOutcome(missingAccount);

        verify(notificationService, never()).createAndDispatch(any(), any(), any(), any());
    }
}