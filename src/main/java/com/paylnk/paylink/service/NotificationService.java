package com.paylnk.paylink.service;

import com.paylnk.paylink.domain.entity.Notification;
import com.paylnk.paylink.domain.enums.NotificationChannel;
import com.paylnk.paylink.domain.enums.NotificationStatus;
import com.paylnk.paylink.repository.NotificationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
public class NotificationService {

    // 1 initial attempt + 3 retries; UNDELIVERED when the 3rd retry also fails (US-23)
    public static final int MAX_ATTEMPTS = 4;

    private final NotificationRepository notificationRepository;
    private final NotificationSender notificationSender;

    public NotificationService(NotificationRepository notificationRepository,
            NotificationSender notificationSender) {
        this.notificationRepository = notificationRepository;
        this.notificationSender = notificationSender;
    }

    @Transactional
    public Notification createAndDispatch(Long paymentId,
            Long accountId,
            NotificationChannel channel,
            String templateCode) {
        Notification notification = new Notification(
                paymentId,
                accountId,
                channel,
                templateCode,
                NotificationStatus.PENDING,
                0,
                null,
                Instant.now());
        Notification saved = notificationRepository.save(notification);
        return attemptDelivery(saved);
    }

    @Transactional
    public Notification attemptDelivery(Notification notification) {
        int currentAttempts = notification.getAttemptCount() != null ? notification.getAttemptCount() : 0;
        int nextAttempt = currentAttempts + 1;
        notification.setAttemptCount(nextAttempt);

        try {
            notificationSender.send(notification);
            notification.setStatus(NotificationStatus.SENT);
            notification.setLastError(null);
        } catch (Exception ex) {
            String errorMessage = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            notification.setLastError(truncateError(errorMessage));
            if (nextAttempt >= MAX_ATTEMPTS) {
                notification.setStatus(NotificationStatus.UNDELIVERED);
            } else {
                notification.setStatus(NotificationStatus.FAILED);
            }
        }

        return notificationRepository.save(notification);
    }

    @Transactional
    public List<Notification> retryFailedNotifications() {
        List<Notification> retryable = notificationRepository
                .findByStatusAndAttemptCountLessThan(NotificationStatus.FAILED, MAX_ATTEMPTS);
        for (Notification notification : retryable) {
            attemptDelivery(notification);
        }
        return retryable;
    }

    private String truncateError(String message) {
        return message.length() > 255 ? message.substring(0, 255) : message;
    }
}