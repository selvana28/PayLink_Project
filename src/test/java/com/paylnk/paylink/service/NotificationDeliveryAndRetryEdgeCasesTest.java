package com.paylnk.paylink.service;

import com.paylnk.paylink.domain.entity.Notification;
import com.paylnk.paylink.domain.entity.Wallet;
import com.paylnk.paylink.domain.enums.NotificationChannel;
import com.paylnk.paylink.domain.enums.NotificationStatus;
import com.paylnk.paylink.event.PaymentEvent;
import com.paylnk.paylink.listener.PaymentDomainEventBridgeListener;
import com.paylnk.paylink.messaging.NotificationEventPublisher;
import com.paylnk.paylink.repository.NotificationRepository;
import com.paylnk.paylink.repository.PaymentRepository;
import com.paylnk.paylink.repository.WalletRepository;
import com.paylnk.paylink.service.payment.event.PaymentCompletedEvent;
import com.paylnk.paylink.service.payment.event.PaymentFailedEvent;
import com.paylnk.paylink.service.payment.event.PaymentRefundedEvent;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class NotificationDeliveryAndRetryEdgeCasesTest {

    private static NotificationRepository inMemoryRepo(List<Notification> store) {
        return (NotificationRepository) Proxy.newProxyInstance(
                NotificationDeliveryAndRetryEdgeCasesTest.class.getClassLoader(),
                new Class<?>[]{NotificationRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "save" -> {
                        Notification n = (Notification) args[0];
                        if (!store.contains(n)) {
                            store.add(n);
                        }
                        yield n;
                    }
                    case "findByStatusAndAttemptCountLessThan" -> {
                        NotificationStatus status = (NotificationStatus) args[0];
                        int max = (Integer) args[1];
                        yield store.stream()
                                .filter(n -> n.getStatus() == status && n.getAttemptCount() < max)
                                .toList();
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    @Test
    void shouldRecoverOnThirdRetryClearLastErrorAndStopRetrying() {
        List<Notification> store = new ArrayList<>();
        AtomicInteger calls = new AtomicInteger(0);
        NotificationSender recoversOnFourthAttempt = notification -> {
            if (calls.incrementAndGet() < 4) {
                throw new RuntimeException("Temporary SMS failure #" + calls.get());
            }
        };

        NotificationService service = new NotificationService(inMemoryRepo(store), recoversOnFourthAttempt);
        Notification first = service.createAndDispatch(1L, 10L, NotificationChannel.SMS, "PAYMENT_COMPLETED_SMS");
        assertEquals(NotificationStatus.FAILED, first.getStatus());
        assertEquals(1, first.getAttemptCount());

        service.retryFailedNotifications();
        assertEquals(NotificationStatus.FAILED, first.getStatus());
        service.retryFailedNotifications();
        assertEquals(NotificationStatus.FAILED, first.getStatus());

        // 3rd retry (4th total attempt) succeeds -> SENT and lastError cleared
        service.retryFailedNotifications();
        assertEquals(NotificationStatus.SENT, first.getStatus());
        assertEquals(4, first.getAttemptCount());
        assertNull(first.getLastError());

        // No further retry attempts once SENT
        assertEquals(0, service.retryFailedNotifications().size());
        assertEquals(4, calls.get());
    }

    @Test
    void shouldMarkEmailNotificationUndeliveredAfterThreeFailedRetries() {
        List<Notification> store = new ArrayList<>();
        NotificationSender failingEmailWithNullMessage = notification -> {
            throw new NullPointerException();
        };

        NotificationService service = new NotificationService(inMemoryRepo(store), failingEmailWithNullMessage);
        Notification n = service.createAndDispatch(2L, 20L, NotificationChannel.EMAIL, "PAYMENT_FAILED_EMAIL");
        assertEquals(NotificationStatus.FAILED, n.getStatus());
        assertEquals("NullPointerException", n.getLastError());

        service.retryFailedNotifications();
        service.retryFailedNotifications();
        service.retryFailedNotifications();

        assertEquals(4, n.getAttemptCount());
        assertEquals(NotificationStatus.UNDELIVERED, n.getStatus());
        assertEquals(0, service.retryFailedNotifications().size());
    }

    @Test
    void loggingNotificationSenderShouldDeliverWithoutError() {
        LoggingNotificationSender sender = new LoggingNotificationSender();
        Notification notification = new Notification(
                9L, 99L, NotificationChannel.PUSH, "PAYMENT_COMPLETED_PUSH",
                NotificationStatus.PENDING, 0, null, Instant.now());

        assertDoesNotThrow(() -> sender.send(notification));
    }

    @Test
    void bridgeListenerShouldSafelyIgnoreNullEventsAndWalletsWithoutAccount() {
        List<PaymentEvent> published = new ArrayList<>();
        NotificationEventPublisher publisher = published::add;

        Wallet walletWithoutAccount = new Wallet();
        walletWithoutAccount.setCurrency("EGP");

        WalletRepository walletRepo = (WalletRepository) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[]{WalletRepository.class},
                (proxy, method, args) -> "findById".equals(method.getName())
                        ? Optional.of(walletWithoutAccount)
                        : Optional.empty());

        PaymentRepository paymentRepo = (PaymentRepository) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[]{PaymentRepository.class},
                (proxy, method, args) -> Optional.empty());

        PaymentDomainEventBridgeListener bridge =
                new PaymentDomainEventBridgeListener(publisher, walletRepo, paymentRepo);

        assertDoesNotThrow(() -> {
            bridge.onPaymentCompleted(null);
            bridge.onPaymentFailed(null);
            bridge.onPaymentRefunded(null);
            bridge.onPaymentCompleted(new PaymentCompletedEvent(
                    1L, "PAY-1", 99L, new BigDecimal("50.00"), "REC-1"));
            bridge.onPaymentFailed(new PaymentFailedEvent(2L, "PAY-2", null, "Refused"));
            bridge.onPaymentRefunded(new PaymentRefundedEvent(
                    3L, "PAY-3", 99L, new BigDecimal("50.00"), "Refused"));
        });
        assertEquals(0, published.size());
    }
}
