package com.paylnk.paylink.scheduler;

import com.paylnk.paylink.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationRetrySchedulerTest {

    @Mock
    private NotificationService notificationService;

    @InjectMocks
    private NotificationRetryScheduler scheduler;

    @Test
    void shouldRetryFailedNotificationsOnEachRun() {
        when(notificationService.retryFailedNotifications()).thenReturn(List.of());

        scheduler.retryFailedNotifications();

        verify(notificationService).retryFailedNotifications();
    }

    @Test
    void shouldSwallowErrorsSoTheSchedulerKeepsRunning() {
        when(notificationService.retryFailedNotifications()).thenThrow(new IllegalStateException("db down"));

        assertDoesNotThrow(() -> scheduler.retryFailedNotifications());
    }
}
