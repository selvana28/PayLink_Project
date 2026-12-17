package com.paylnk.paylink.service.payment.recovery;

import com.paylnk.paylink.domain.entity.Payment;
import com.paylnk.paylink.domain.enums.PaymentStatus;
import com.paylnk.paylink.repository.PaymentRepository;
import com.paylnk.paylink.service.payment.DispatchTicket;
import com.paylnk.paylink.service.payment.PaymentRetrySchedule;
import com.paylnk.paylink.service.payment.PaymentStateService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * The database part of the two scheduled jobs. Both select with FOR UPDATE SKIP LOCKED (two scheduler
 * instances never take the same row). No biller call is made while these locks are held: the method
 * only decides and records, and hands tickets back for the caller to act on after the commit.
 */
@Service
public class PaymentRecoveryTx {

    static final int BATCH_SIZE = 50;

    private final PaymentRepository paymentRepository;
    private final PaymentStateService stateService;

    public PaymentRecoveryTx(PaymentRepository paymentRepository, PaymentStateService stateService) {
        this.paymentRepository = paymentRepository;
        this.stateService = stateService;
    }

    /** Retry job: UNKNOWN payments that are due (next_retry_at <= now, retry_count < 3). */
    @Transactional
    public List<RetryTicket> findDueForRetry(Instant now) {
        List<RetryTicket> tickets = new ArrayList<>();
        for (Payment p : paymentRepository.lockDueForRetry(now, PaymentRetrySchedule.MAX_RETRIES, BATCH_SIZE)) {
            tickets.add(new RetryTicket(p.getId(), p.getPaymentReference(), p.getBillerServiceId(), p.getRetryCount()));
        }
        return tickets;
    }

    /** Recovery sweeper: the four stuck states of diagram 04. */
    @Transactional
    public StaleBatch processStale(Instant cutoff, Instant now) {
        List<DispatchTicket> resubmit = new ArrayList<>();
        List<Long> refund = new ArrayList<>();
        int abandoned = 0;
        int movedToUnknown = 0;

        for (Payment p : paymentRepository.lockStale(cutoff, BATCH_SIZE)) {
            Long id = p.getId();
            PaymentStatus status = p.getStatus(); // read before any update: updates detach the entities
            switch (status) {
                // Crash before TX2 committed: nothing was held, so the payment is simply abandoned.
                case INITIATED -> {
                    stateService.reject(id, "ABANDONED: no progress before the recovery threshold",
                            "SWEEPER_ABANDONED");
                    abandoned++;
                }
                // Crash before the biller was contacted. TX4 now, then re-submit with the same paymentReference
                // (safe: the biller never saw the first attempt, and only one thread can win this guarded update).
                case FUNDS_HELD -> {
                    DispatchTicket ticket = new DispatchTicket(id, p.getPaymentReference(), p.getBillerServiceId(),
                            p.getSubscriberIdentifier(), p.getBillAmount());
                    stateService.move(id, PaymentStatus.FUNDS_HELD, PaymentStatus.SENT_TO_BILLER, "SWEEPER_RESUBMIT");
                    resubmit.add(ticket);
                }
                // Crash during the call, or an async callback that never came: TX7, funds stay HELD.
                case SENT_TO_BILLER -> {
                    stateService.markUnknown(id, now.plus(PaymentRetrySchedule.FIRST_RETRY_DELAY),
                            "SWEEPER_NO_OUTCOME");
                    movedToUnknown++;
                }
                // Crash after TX6 but before the refund flow ran: run it now.
                case FAILED -> refund.add(id);
                default -> { /* not selected by the query */ }
            }
        }
        return new StaleBatch(resubmit, refund, abandoned, movedToUnknown);
    }
}
