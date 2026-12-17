package com.paylnk.paylink.scheduler;

import com.paylnk.paylink.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// Periodically retries FAILED notifications (FR-23). Disable with paylink.notifications.retry.enabled=false
@Component
@EnableScheduling
@ConditionalOnProperty(name = "paylink.notifications.retry.enabled", havingValue = "true", matchIfMissing = true)
public class NotificationRetryScheduler {

    private static final Logger log = LoggerFactory.getLogger(NotificationRetryScheduler.class);

    private final NotificationService notificationService;

    public NotificationRetryScheduler(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @Scheduled(fixedDelayString = "${paylink.notifications.retry.interval-ms:60000}")
    public void retryFailedNotifications() {
        try {
            int retried = notificationService.retryFailedNotifications().size();
            if (retried > 0) {
                log.info("Retried {} failed notification(s)", retried);
            }
        } catch (RuntimeException ex) {
            // Never let a retry problem kill the scheduler thread
            log.error("Notification retry run failed", ex);
        }
    }
}
