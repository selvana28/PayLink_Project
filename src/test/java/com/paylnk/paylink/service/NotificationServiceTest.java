package com.paylnk.paylink.service;

import com.paylnk.paylink.domain.entity.Notification;
import com.paylnk.paylink.domain.enums.NotificationChannel;
import com.paylnk.paylink.domain.enums.NotificationStatus;
import com.paylnk.paylink.repository.NotificationRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private NotificationSender notificationSender;

    @InjectMocks
    private NotificationService notificationService;

    @Test
    void shouldMarkNotificationAsSentWhenDeliverySucceeds() {
        when(notificationRepository.save(any(Notification.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        doNothing().when(notificationSender).send(any(Notification.class));

        Notification result = notificationService.createAndDispatch(
                10L, 20L, NotificationChannel.SMS, "PAYMENT_COMPLETED_SMS");

        assertEquals(NotificationStatus.SENT, result.getStatus());
        assertEquals(1, result.getAttemptCount());
        assertNull(result.getLastError());
        verify(notificationSender, times(1)).send(result);
        verify(notificationRepository, times(2)).save(any(Notification.class));
    }

    @Test
    void shouldMarkFailedBeforeMaxAttemptsAndUndeliveredWhenThirdRetryFails() {
        when(notificationRepository.save(any(Notification.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        doThrow(new RuntimeException("Gateway timeout"))
                .when(notificationSender).send(any(Notification.class));

        Notification firstAttempt = notificationService.createAndDispatch(
                10L, 20L, NotificationChannel.PUSH, "PAYMENT_FAILED_PUSH");
        assertEquals(1, firstAttempt.getAttemptCount());
        assertEquals(NotificationStatus.FAILED, firstAttempt.getStatus());
        assertEquals("Gateway timeout", firstAttempt.getLastError());

        Notification secondAttempt = notificationService.attemptDelivery(firstAttempt);
        assertEquals(2, secondAttempt.getAttemptCount());
        assertEquals(NotificationStatus.FAILED, secondAttempt.getStatus());

        Notification thirdAttempt = notificationService.attemptDelivery(secondAttempt);
        assertEquals(3, thirdAttempt.getAttemptCount());
        assertEquals(NotificationStatus.FAILED, thirdAttempt.getStatus());

        // 4th attempt = 3rd retry: still failing -> UNDELIVERED (US-23)
        Notification fourthAttempt = notificationService.attemptDelivery(thirdAttempt);
        assertEquals(4, fourthAttempt.getAttemptCount());
        assertEquals(NotificationStatus.UNDELIVERED, fourthAttempt.getStatus());
        assertEquals("Gateway timeout", fourthAttempt.getLastError());
    }

    @Test
    void shouldTruncateErrorMessageTo255Characters() {
        String longError = "E".repeat(300);
        when(notificationRepository.save(any(Notification.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        doThrow(new RuntimeException(longError))
                .when(notificationSender).send(any(Notification.class));

        Notification result = notificationService.createAndDispatch(
                11L, 21L, NotificationChannel.SMS, "PAYMENT_FAILED_SMS");

        assertTrue(result.getLastError().length() <= 255);
        assertEquals(255, result.getLastError().length());
    }

    @Test
    void shouldRetryFailedNotificationsBelowMaxAttempts() {
        Notification failedNotification = new Notification(
                12L, 22L, NotificationChannel.SMS, "PAYMENT_COMPLETED_SMS",
                NotificationStatus.FAILED, 1, "Temp error", null);

        when(notificationRepository.findByStatusAndAttemptCountLessThan(
                NotificationStatus.FAILED, NotificationService.MAX_ATTEMPTS))
                .thenReturn(List.of(failedNotification));
        when(notificationRepository.save(any(Notification.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        doNothing().when(notificationSender).send(any(Notification.class));

        List<Notification> retried = notificationService.retryFailedNotifications();

        assertEquals(1, retried.size());
        assertEquals(2, failedNotification.getAttemptCount());
        assertEquals(NotificationStatus.SENT, failedNotification.getStatus());
        assertNull(failedNotification.getLastError());
    }
}