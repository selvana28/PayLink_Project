package com.paylnk.paylink.service.payment;

import com.paylnk.paylink.domain.entity.Payment;
import com.paylnk.paylink.domain.enums.ActorType;
import com.paylnk.paylink.domain.enums.LedgerEntryType;
import com.paylnk.paylink.domain.enums.PaymentStatus;
import com.paylnk.paylink.exception.ResourceNotFoundException;
import com.paylnk.paylink.repository.LedgerEntryRepository;
import com.paylnk.paylink.repository.PaymentRepository;
import com.paylnk.paylink.service.AuditService;
import com.paylnk.paylink.service.WalletLedgerService;
import com.paylnk.paylink.service.payment.event.PaymentRefundedEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Diagram 05: release the HOLD of a FAILED payment (FAILED -> REFUNDED) in ONE transaction.
 * Called by every failure trigger (biller refusal, callback, retry, sweeper, Support). Row lock + status
 * check make simultaneous or repeated triggers harmless: the second one sees REFUNDED and does nothing.
 * Call it from a NON-transactional caller, after the transaction that made the payment FAILED committed.
 */
@Service
public class FailedPaymentRefundService {

    private final PaymentRepository paymentRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final WalletLedgerService walletLedgerService;
    private final PaymentStateService stateService;
    private final AuditService auditService;
    private final ApplicationEventPublisher events;

    public FailedPaymentRefundService(PaymentRepository paymentRepository,
                                      LedgerEntryRepository ledgerEntryRepository,
                                      WalletLedgerService walletLedgerService,
                                      PaymentStateService stateService,
                                      AuditService auditService,
                                      ApplicationEventPublisher events) {
        this.paymentRepository = paymentRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.walletLedgerService = walletLedgerService;
        this.stateService = stateService;
        this.auditService = auditService;
        this.events = events;
    }

    @Transactional
    public TxResult refund(Long paymentId) {
        Payment p = paymentRepository.lockById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found: " + paymentId));

        boolean held = ledgerEntryRepository.existsByPaymentIdAndEntryType(paymentId, LedgerEntryType.HOLD);
        boolean released = ledgerEntryRepository.existsByPaymentIdAndEntryType(paymentId, LedgerEntryType.RELEASE);

        if (p.getStatus() != PaymentStatus.FAILED || !held || released) {
            // UNKNOWN: no automatic refund, held funds stay untouched until the payment becomes FAILED.
            auditService.log(null, ActorType.SYSTEM, "PAYMENT_REFUND_IGNORED", "PAYMENT", paymentId.toString(),
                    "status=" + p.getStatus() + ", holdPlaced=" + held + ", alreadyReleased=" + released,
                    p.getStatus().name(), null, null);
            return TxResult.IGNORED;
        }

        PaymentRefundedEvent event = new PaymentRefundedEvent(p.getId(), p.getPaymentReference(),
                p.getCustomerWalletId(), p.getTotalAmount(), p.getFailureReason());
        walletLedgerService.releaseHold(p.getCustomerWalletId(), p.getId(), p.getTotalAmount(),
                p.getPaymentReference());
        stateService.move(paymentId, PaymentStatus.FAILED, PaymentStatus.REFUNDED, "HOLD_RELEASED");
        events.publishEvent(event);
        return TxResult.APPLIED;
    }
}
