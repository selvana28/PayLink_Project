package com.paylnk.paylink.service;

import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.entity.Notification;
import com.paylnk.paylink.domain.entity.Wallet;
import com.paylnk.paylink.domain.enums.NotificationStatus;
import com.paylnk.paylink.event.PaymentEvent;
import com.paylnk.paylink.listener.PaymentDomainEventBridgeListener;
import com.paylnk.paylink.listener.PaymentEventListener;
import com.paylnk.paylink.messaging.NotificationEventPublisher;
import com.paylnk.paylink.repository.NotificationRepository;
import com.paylnk.paylink.repository.PaymentRepository;
import com.paylnk.paylink.repository.WalletRepository;
import com.paylnk.paylink.scheduler.NotificationRetryScheduler;
import com.paylnk.paylink.service.payment.event.PaymentCompletedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Hard Case 5 (US-22, US-23): SMS/Push provider outage never blocks payment completion,
 * failed notifications are retried up to 3 times, and after the 3rd retry fails (4th attempt)
 * they are marked UNDELIVERED.
 */
@ExtendWith(MockitoExtension.class)
class HardCase5NotificationIsolationTest {

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private WalletRepository walletRepository;

    @Mock
    private PaymentRepository paymentRepository;

    @Test
    void hardCase5_providerOutageNeverBlocksPaymentAndRetriesThreeTimesBeforeUndelivered() {
        List<Notification> stored = new ArrayList<>();
        when(notificationRepository.save(any(Notification.class))).thenAnswer(inv -> {
            Notification n = inv.getArgument(0);
            if (!stored.contains(n)) {
                stored.add(n);
            }
            return n;
        });
        when(notificationRepository.findByStatusAndAttemptCountLessThan(
                NotificationStatus.FAILED, NotificationService.MAX_ATTEMPTS))
                .thenAnswer(inv -> stored.stream()
                        .filter(n -> n.getStatus() == NotificationStatus.FAILED
                                && n.getAttemptCount() < NotificationService.MAX_ATTEMPTS)
                        .toList());

        NotificationSender alwaysDownProvider = notification -> {
            throw new RuntimeException("SMS gateway unreachable");
        };

        NotificationService notificationService = new NotificationService(notificationRepository, alwaysDownProvider);
        PaymentEventListener eventListener = new PaymentEventListener(notificationService);
        NotificationRetryScheduler retryScheduler = new NotificationRetryScheduler(notificationService);

        Account customer = new Account();
        customer.setId(55L);
        Wallet wallet = new Wallet();
        wallet.setAccount(customer);
        wallet.setCurrency("EGP");
        when(walletRepository.findById(5L)).thenReturn(Optional.of(wallet));
        when(paymentRepository.findById(500L)).thenReturn(Optional.empty());

        // Direct in-memory broker connecting bridge -> consumer
        NotificationEventPublisher directPublisher = event -> eventListener.handlePaymentEvent(event);
        PaymentDomainEventBridgeListener bridge = new PaymentDomainEventBridgeListener(
                directPublisher, walletRepository, paymentRepository);

        assertDoesNotThrow(() -> bridge.onPaymentCompleted(new PaymentCompletedEvent(
                500L, "PAY-500", 5L, new BigDecimal("102.50"), "REC-500")));

        // 2 notifications created (SMS + PUSH), both FAILED at attempt 1
        assertEquals(2, stored.size());
        assertEquals(NotificationStatus.FAILED, stored.get(0).getStatus());
        assertEquals(1, stored.get(0).getAttemptCount());

        // Retry 1, Retry 2, Retry 3 -> after 3rd retry (attempt 4) both become UNDELIVERED
        retryScheduler.retryFailedNotifications(); // attempt 2
        assertEquals(NotificationStatus.FAILED, stored.get(0).getStatus());
        retryScheduler.retryFailedNotifications(); // attempt 3
        assertEquals(NotificationStatus.FAILED, stored.get(0).getStatus());
        retryScheduler.retryFailedNotifications(); // attempt 4 (3rd retry)
        assertEquals(4, stored.get(0).getAttemptCount());
        assertEquals(NotificationStatus.UNDELIVERED, stored.get(0).getStatus());
        assertEquals(NotificationStatus.UNDELIVERED, stored.get(1).getStatus());
    }
}
