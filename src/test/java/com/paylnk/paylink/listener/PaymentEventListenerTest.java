package com.paylnk.paylink.listener;

import com.paylnk.paylink.domain.enums.NotificationChannel;
import com.paylnk.paylink.event.PaymentEvent;
import com.paylnk.paylink.event.PaymentEventType;
import com.paylnk.paylink.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class PaymentEventListenerTest {

    @Mock
    private NotificationService notificationService;

    @InjectMocks
    private PaymentEventListener paymentEventListener;

    private PaymentEvent event(PaymentEventType type, Long paymentId, Long accountId, List<NotificationChannel> channels,
            String failureReason) {
        return new PaymentEvent(type, paymentId, accountId, null, new BigDecimal("352.50"), "EGP", channels,
                Instant.parse("2026-12-17T10:00:00Z"), failureReason);
    }

    @Test
    void shouldDispatchSmsAndPushByDefaultWhenPaymentCompleted() {
        paymentEventListener.handlePaymentEvent(event(PaymentEventType.PAYMENT_COMPLETED, 100L, 200L, null, null));

        verify(notificationService).createAndDispatch(
                100L, 200L, NotificationChannel.SMS, "PAYMENT_COMPLETED_SMS");
        verify(notificationService).createAndDispatch(
                100L, 200L, NotificationChannel.PUSH, "PAYMENT_COMPLETED_PUSH");
    }

    @Test
    void shouldDispatchSmsAndPushWhenPaymentFailed() {
        paymentEventListener.handlePaymentEvent(
                event(PaymentEventType.PAYMENT_FAILED, 101L, 201L, List.of(), "Biller refused: invalid account"));

        verify(notificationService).createAndDispatch(
                101L, 201L, NotificationChannel.SMS, "PAYMENT_FAILED_SMS");
        verify(notificationService).createAndDispatch(
                101L, 201L, NotificationChannel.PUSH, "PAYMENT_FAILED_PUSH");
    }

    @Test
    void shouldUseOnlyPreferredChannelsWhenProvided() {
        paymentEventListener.handlePaymentEvent(event(PaymentEventType.PAYMENT_COMPLETED, 103L, 203L,
                List.of(NotificationChannel.EMAIL), null));

        verify(notificationService).createAndDispatch(
                103L, 203L, NotificationChannel.EMAIL, "PAYMENT_COMPLETED_EMAIL");
        verify(notificationService, never()).createAndDispatch(
                103L, 203L, NotificationChannel.SMS, "PAYMENT_COMPLETED_SMS");
    }

    @Test
    void shouldNotifyCustomerWhenRefundCompleted() {
        paymentEventListener.handlePaymentEvent(event(PaymentEventType.REFUND_COMPLETED, 104L, 204L, null, null));

        verify(notificationService).createAndDispatch(
                104L, 204L, NotificationChannel.SMS, "REFUND_COMPLETED_SMS");
        verify(notificationService).createAndDispatch(
                104L, 204L, NotificationChannel.PUSH, "REFUND_COMPLETED_PUSH");
    }

    @Test
    void shouldIgnoreMalformedEvent() {
        PaymentEvent missingAccount = event(PaymentEventType.PAYMENT_COMPLETED, 102L, null, null, null);
        PaymentEvent missingType = event(null, 102L, 202L, null, null);

        paymentEventListener.handlePaymentEvent(null);
        paymentEventListener.handlePaymentEvent(missingAccount);
        paymentEventListener.handlePaymentEvent(missingType);

        verify(notificationService, never()).createAndDispatch(any(), any(), any(), any());
    }
}
