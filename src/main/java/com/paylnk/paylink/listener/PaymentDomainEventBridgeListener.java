package com.paylnk.paylink.listener;

import com.paylnk.paylink.domain.entity.Payment;
import com.paylnk.paylink.domain.entity.Wallet;
import com.paylnk.paylink.event.PaymentEvent;
import com.paylnk.paylink.event.PaymentEventType;
import com.paylnk.paylink.messaging.NotificationEventPublisher;
import com.paylnk.paylink.repository.PaymentRepository;
import com.paylnk.paylink.repository.WalletRepository;
import com.paylnk.paylink.service.payment.event.PaymentCompletedEvent;
import com.paylnk.paylink.service.payment.event.PaymentFailedEvent;
import com.paylnk.paylink.service.payment.event.PaymentRefundedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Component
public class PaymentDomainEventBridgeListener {

    private static final Logger log = LoggerFactory.getLogger(PaymentDomainEventBridgeListener.class);
    private static final String DEFAULT_CURRENCY = "EGP";

    private final NotificationEventPublisher notificationEventPublisher;
    private final WalletRepository walletRepository;
    private final PaymentRepository paymentRepository;

    public PaymentDomainEventBridgeListener(NotificationEventPublisher notificationEventPublisher,
            WalletRepository walletRepository,
            PaymentRepository paymentRepository) {
        this.notificationEventPublisher = notificationEventPublisher;
        this.walletRepository = walletRepository;
        this.paymentRepository = paymentRepository;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPaymentCompleted(PaymentCompletedEvent event) {
        if (event == null) {
            return;
        }
        Optional<Wallet> walletOpt = resolveWallet(event.customerWalletId());
        Long accountId = resolveAccountId(walletOpt);
        if (accountId == null) {
            log.warn("Skipping PAYMENT_COMPLETED event for paymentId={}: could not resolve accountId from walletId={}",
                    event.paymentId(), event.customerWalletId());
            return;
        }

        PaymentEvent payload = new PaymentEvent(
                PaymentEventType.PAYMENT_COMPLETED,
                event.paymentId(),
                accountId,
                resolveAgentAccountId(event.paymentId()),
                event.totalAmount(),
                resolveCurrency(walletOpt),
                List.of(),
                Instant.now(),
                null);
        publishSafely(payload, event.paymentId());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPaymentFailed(PaymentFailedEvent event) {
        if (event == null) {
            return;
        }
        Optional<Wallet> walletOpt = resolveWallet(event.customerWalletId());
        Long accountId = resolveAccountId(walletOpt);
        if (accountId == null) {
            log.warn("Skipping PAYMENT_FAILED event for paymentId={}: could not resolve accountId from walletId={}",
                    event.paymentId(), event.customerWalletId());
            return;
        }

        BigDecimal amount = paymentRepository.findById(event.paymentId())
                .map(Payment::getTotalAmount)
                .orElse(null);

        PaymentEvent payload = new PaymentEvent(
                PaymentEventType.PAYMENT_FAILED,
                event.paymentId(),
                accountId,
                resolveAgentAccountId(event.paymentId()),
                amount,
                resolveCurrency(walletOpt),
                List.of(),
                Instant.now(),
                event.reason());
        publishSafely(payload, event.paymentId());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPaymentRefunded(PaymentRefundedEvent event) {
        if (event == null) {
            return;
        }
        Optional<Wallet> walletOpt = resolveWallet(event.customerWalletId());
        Long accountId = resolveAccountId(walletOpt);
        if (accountId == null) {
            log.warn("Skipping REFUND_COMPLETED event for paymentId={}: could not resolve accountId from walletId={}",
                    event.paymentId(), event.customerWalletId());
            return;
        }

        PaymentEvent payload = new PaymentEvent(
                PaymentEventType.REFUND_COMPLETED,
                event.paymentId(),
                accountId,
                resolveAgentAccountId(event.paymentId()),
                event.releasedAmount(),
                resolveCurrency(walletOpt),
                List.of(),
                Instant.now(),
                event.failureReason());
        publishSafely(payload, event.paymentId());
    }

    private Optional<Wallet> resolveWallet(Long walletId) {
        if (walletId == null) {
            return Optional.empty();
        }
        return walletRepository.findById(walletId);
    }

    private Long resolveAccountId(Optional<Wallet> walletOpt) {
        return walletOpt
                .map(Wallet::getAccount)
                .map(account -> account.getId())
                .orElse(null);
    }

    private Long resolveAgentAccountId(Long paymentId) {
        if (paymentId == null) {
            return null;
        }
        return paymentRepository.findById(paymentId)
                .map(Payment::getAgentAccountId)
                .orElse(null);
    }

    private String resolveCurrency(Optional<Wallet> walletOpt) {
        return walletOpt
                .map(Wallet::getCurrency)
                .filter(c -> c != null && !c.isBlank())
                .orElse(DEFAULT_CURRENCY);
    }

    private void publishSafely(PaymentEvent payload, Long paymentId) {
        try {
            notificationEventPublisher.publishPaymentEvent(payload);
        } catch (Exception ex) {
            log.error("Failed to publish {} event for paymentId={}", payload.eventType(), paymentId, ex);
        }
    }
}