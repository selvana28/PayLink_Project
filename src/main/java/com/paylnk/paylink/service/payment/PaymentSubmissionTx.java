package com.paylnk.paylink.service.payment;

import com.paylnk.paylink.domain.entity.Payment;
import com.paylnk.paylink.domain.enums.ActorType;
import com.paylnk.paylink.domain.enums.PaymentStatus;
import com.paylnk.paylink.exception.ResourceNotFoundException;
import com.paylnk.paylink.repository.PaymentRepository;
import com.paylnk.paylink.service.AuditService;
import com.paylnk.paylink.service.WalletLedgerService;
import com.paylnk.paylink.service.payment.event.PaymentCompletedEvent;
import com.paylnk.paylink.service.payment.event.PaymentFailedEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;

/**
 * TX4 - TX7 of diagram 04. Every method is its own transaction and starts with
 * SELECT ... FOR UPDATE on the payment row, then checks the status before touching anything.
 * If the payment is not in an acceptable status the method returns IGNORED / empty and changes nothing,
 * so e.g. a CHARGE can never race a RELEASE.
 */
@Service
public class PaymentSubmissionTx {

    private final PaymentRepository paymentRepository;
    private final PaymentStateService stateService;
    private final WalletLedgerService walletLedgerService;
    private final AuditService auditService;
    private final ApplicationEventPublisher events;

    public PaymentSubmissionTx(PaymentRepository paymentRepository,
                               PaymentStateService stateService,
                               WalletLedgerService walletLedgerService,
                               AuditService auditService,
                               ApplicationEventPublisher events) {
        this.paymentRepository = paymentRepository;
        this.stateService = stateService;
        this.walletLedgerService = walletLedgerService;
        this.auditService = auditService;
        this.events = events;
    }

    /**
     * TX4 (write-ahead): FUNDS_HELD -> SENT_TO_BILLER, committed BEFORE the biller is contacted.
     * FUNDS_HELD therefore always means "biller never contacted"; SENT_TO_BILLER means "maybe contacted".
     * Empty = another thread (e.g. the sweeper) got there first: this thread must NOT call the biller.
     */
    @Transactional
    public Optional<DispatchTicket> markSentToBiller(Long paymentId, String trigger) {
        Payment p = lock(paymentId);
        if (p.getStatus() != PaymentStatus.FUNDS_HELD) {
            return Optional.empty();
        }
        DispatchTicket ticket = new DispatchTicket(p.getId(), p.getPaymentReference(), p.getBillerServiceId(),
                p.getSubscriberIdentifier(), p.getBillAmount());
        stateService.move(paymentId, PaymentStatus.FUNDS_HELD, PaymentStatus.SENT_TO_BILLER, trigger);
        return Optional.of(ticket);
    }

    /**
     * TX5: settle the HOLD (CHARGE + FEE_INCOME [+ COMMISSION]) and SENT_TO_BILLER / UNKNOWN -> COMPLETED
     * in one transaction. Used by the main flow, the callback, the retry job and Support.
     */
    @Transactional
    public TxResult complete(Long paymentId, String receipt, Set<PaymentStatus> allowedFrom, String trigger) {
        Payment p = lock(paymentId);
        if (!allowedFrom.contains(p.getStatus())) {
            return ignored(p, trigger);
        }
        PaymentStatus from = p.getStatus();
        walletLedgerService.settlePayment(p.getCustomerWalletId(), p.getAgentAccountId(), p.getId(),
                p.getTotalAmount(), p.getFeeAmount(), p.getCommissionAmount(), p.getPaymentReference());
        PaymentCompletedEvent event = new PaymentCompletedEvent(p.getId(), p.getPaymentReference(),
                p.getCustomerWalletId(), p.getTotalAmount(), receipt);
        stateService.complete(paymentId, from, receipt, trigger);
        events.publishEvent(event);
        return TxResult.APPLIED;
    }

    /**
     * TX6: SENT_TO_BILLER / UNKNOWN -> FAILED with the reason. Funds stay HELD until the refund flow
     * (FailedPaymentRefundService) releases them; the caller triggers it AFTER this commit.
     */
    @Transactional
    public TxResult fail(Long paymentId, String reason, Set<PaymentStatus> allowedFrom, String trigger) {
        Payment p = lock(paymentId);
        if (!allowedFrom.contains(p.getStatus())) {
            return ignored(p, trigger);
        }
        PaymentStatus from = p.getStatus();
        String safeReason = reason == null ? "Biller refused the payment"
                : (reason.length() <= 255 ? reason : reason.substring(0, 255));
        PaymentFailedEvent event = new PaymentFailedEvent(p.getId(), p.getPaymentReference(),
                p.getCustomerWalletId(), safeReason);
        stateService.fail(paymentId, from, safeReason, trigger);
        events.publishEvent(event);
        return TxResult.APPLIED;
    }

    /** TX7: SENT_TO_BILLER -> UNKNOWN. Funds stay HELD, no automatic refund. */
    @Transactional
    public TxResult markUnknown(Long paymentId, Instant nextRetryAt, String trigger) {
        Payment p = lock(paymentId);
        if (p.getStatus() != PaymentStatus.SENT_TO_BILLER) {
            return ignored(p, trigger);
        }
        stateService.markUnknown(paymentId, nextRetryAt, trigger);
        return TxResult.APPLIED;
    }

    /** Retry job: the biller still gives no answer. Bumps retry_count and schedules the next try. */
    @Transactional
    public boolean recordFailedRetry(Long paymentId, int expectedRetryCount, Instant now) {
        int newCount = expectedRetryCount + 1;
        return stateService.bumpRetry(paymentId, expectedRetryCount, newCount,
                PaymentRetrySchedule.nextRetryAfter(newCount, now));
    }

    private Payment lock(Long paymentId) {
        return paymentRepository.lockById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found: " + paymentId));
    }

    /** Duplicate or contradicting trigger: nothing changes, but it is logged (diagram 04 / 05). */
    private TxResult ignored(Payment p, String trigger) {
        auditService.log(null, ActorType.SYSTEM, "PAYMENT_UPDATE_IGNORED", "PAYMENT", p.getId().toString(),
                trigger + ": payment is " + p.getStatus(), p.getStatus().name(), null, null);
        return TxResult.IGNORED;
    }
}
