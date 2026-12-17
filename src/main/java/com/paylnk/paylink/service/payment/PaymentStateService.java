package com.paylnk.paylink.service.payment;

import com.paylnk.paylink.domain.entity.PaymentTransition;
import com.paylnk.paylink.domain.enums.ActorType;
import com.paylnk.paylink.domain.enums.PaymentStatus;
import com.paylnk.paylink.repository.PaymentRepository;
import com.paylnk.paylink.repository.PaymentTransitionRepository;
import com.paylnk.paylink.service.AuditService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * THE single place where a payment changes status (rule 1 of the design).
 * Every method does the same four things inside the caller's transaction:
 *   1. check the move is legal (PaymentStatus.canTransitionTo)
 *   2. guarded UPDATE ... WHERE id = ? AND status = expected
 *   3. 0 rows updated  ->  throw, so the whole transaction (incl. ledger rows) rolls back
 *   4. write the PaymentTransition row and an AuditLog row
 *
 * MANDATORY: calling it outside a transaction fails immediately.
 * After a guarded update the persistence context is cleared, so a Payment object loaded earlier in
 * the same transaction is detached and its status is stale: read what you need from it BEFORE calling.
 */
@Service
public class PaymentStateService {

    private final PaymentRepository paymentRepository;
    private final PaymentTransitionRepository transitionRepository;
    private final AuditService auditService;

    public PaymentStateService(PaymentRepository paymentRepository,
                               PaymentTransitionRepository transitionRepository,
                               AuditService auditService) {
        this.paymentRepository = paymentRepository;
        this.transitionRepository = transitionRepository;
        this.auditService = auditService;
    }

    /** Plain move, e.g. INITIATED -> FUNDS_HELD, FUNDS_HELD -> SENT_TO_BILLER, FAILED -> REFUNDED. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void move(Long paymentId, PaymentStatus from, PaymentStatus to, String trigger) {
        assertLegal(from, to);
        Instant now = Instant.now();
        record(paymentId, from, to, trigger, now, paymentRepository.transition(paymentId, from, to, now));
    }

    /** INITIATED -> REJECTED (TX3, or the sweeper abandoning a stale INITIATED payment). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void reject(Long paymentId, String reason, String trigger) {
        assertLegal(PaymentStatus.INITIATED, PaymentStatus.REJECTED);
        Instant now = Instant.now();
        int rows = paymentRepository.transitionWithReason(paymentId, PaymentStatus.INITIATED,
                PaymentStatus.REJECTED, reason, now);
        record(paymentId, PaymentStatus.INITIATED, PaymentStatus.REJECTED, trigger, now, rows);
    }

    /** SENT_TO_BILLER or UNKNOWN -> FAILED (TX6). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void fail(Long paymentId, PaymentStatus from, String reason, String trigger) {
        assertLegal(from, PaymentStatus.FAILED);
        Instant now = Instant.now();
        int rows = paymentRepository.transitionWithReason(paymentId, from, PaymentStatus.FAILED, reason, now);
        record(paymentId, from, PaymentStatus.FAILED, trigger, now, rows);
    }

    /** SENT_TO_BILLER or UNKNOWN -> COMPLETED with the biller receipt (TX5). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void complete(Long paymentId, PaymentStatus from, String receipt, String trigger) {
        assertLegal(from, PaymentStatus.COMPLETED);
        Instant now = Instant.now();
        int rows = paymentRepository.transitionToCompleted(paymentId, from, PaymentStatus.COMPLETED, receipt, now);
        record(paymentId, from, PaymentStatus.COMPLETED, trigger, now, rows);
    }

    /** SENT_TO_BILLER -> UNKNOWN, retry_count = 0, first retry at nextRetryAt (TX7). Funds stay HELD. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void markUnknown(Long paymentId, Instant nextRetryAt, String trigger) {
        assertLegal(PaymentStatus.SENT_TO_BILLER, PaymentStatus.UNKNOWN);
        Instant now = Instant.now();
        int rows = paymentRepository.transitionToUnknown(paymentId, PaymentStatus.SENT_TO_BILLER,
                PaymentStatus.UNKNOWN, nextRetryAt, now);
        record(paymentId, PaymentStatus.SENT_TO_BILLER, PaymentStatus.UNKNOWN, trigger, now, rows);
    }

    /**
     * The payment stays UNKNOWN; only the retry counter and schedule move. Not a status change, so no
     * transition row. Returns false when someone else already changed it (then do nothing).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean bumpRetry(Long paymentId, int expectedCount, int newCount, Instant nextRetryAt) {
        return paymentRepository.bumpRetry(paymentId, expectedCount, newCount, nextRetryAt, Instant.now()) == 1;
    }

    private static void assertLegal(PaymentStatus from, PaymentStatus to) {
        if (!from.canTransitionTo(to)) {
            throw new IllegalStateException("Illegal payment transition " + from + " -> " + to);
        }
    }

    private void record(Long paymentId, PaymentStatus from, PaymentStatus to, String trigger,
                        Instant now, int rowsUpdated) {
        if (rowsUpdated != 1) {
            throw new ConcurrentPaymentUpdateException("Payment " + paymentId + " is no longer " + from
                    + " (another thread moved it first); " + to + " not applied");
        }
        transitionRepository.save(new PaymentTransition(paymentId, from, to, trigger, now));
        auditService.log(null, ActorType.SYSTEM, "PAYMENT_" + to.name(), "PAYMENT",
                paymentId.toString(), trigger, from.name(), to.name(), null);
    }
}
