package com.paylnk.paylink.service.payment.recovery;

import com.paylnk.paylink.service.SystemConfigService;
import com.paylnk.paylink.service.payment.BillerSubmitter;
import com.paylnk.paylink.service.payment.DispatchTicket;
import com.paylnk.paylink.service.payment.PaymentOutcomeHandler;
import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Recovery sweeper (diagram 04): finds payments that have been stuck for longer than the threshold
 * (SystemConfig PAYMENT_STALE_THRESHOLD_SECONDS, default 300 s: far above the 10 s biller timeout)
 * and moves each one on according to its state. See PaymentRecoveryTx.processStale for the four cases.
 * NOT transactional: biller calls and refunds run after the sweep transaction committed.
 */
@Service
public class PaymentSweeperService {

    private static final Logger log = LoggerFactory.getLogger(PaymentSweeperService.class);

    private final PaymentRecoveryTx recoveryTx;
    private final SystemConfigService configService;
    private final BillerSubmitter billerSubmitter;
    private final PaymentOutcomeHandler outcomeHandler;

    public PaymentSweeperService(PaymentRecoveryTx recoveryTx, SystemConfigService configService,
                                 BillerSubmitter billerSubmitter, PaymentOutcomeHandler outcomeHandler) {
        this.recoveryTx = recoveryTx;
        this.configService = configService;
        this.billerSubmitter = billerSubmitter;
        this.outcomeHandler = outcomeHandler;
    }

    public SweepReport sweep(Instant now) {
        int thresholdSeconds = configService.getInt("PAYMENT_STALE_THRESHOLD_SECONDS", 300);
        return sweep(now, now.minusSeconds(thresholdSeconds));
    }

    /** Explicit cutoff, so tests do not have to wait for real time to pass. */
    public SweepReport sweep(Instant now, Instant cutoff) {
        StaleBatch batch = recoveryTx.processStale(cutoff, now);

        for (DispatchTicket ticket : batch.resubmit()) {
            BillerPaymentResult result = billerSubmitter.submit(ticket);
            outcomeHandler.afterSubmit(ticket.paymentId(), result);
        }
        for (Long paymentId : batch.refund()) {
            outcomeHandler.triggerRefund(paymentId);
        }
        SweepReport report = new SweepReport(batch.resubmit().size(), batch.refund().size(),
                batch.abandoned(), batch.movedToUnknown());
        if (report.total() > 0) {
            log.info("Sweeper: {}", report);
        }
        return report;
    }

    public record SweepReport(int resubmitted, int refundsTriggered, int abandoned, int movedToUnknown) {
        public int total() {
            return resubmitted + refundsTriggered + abandoned + movedToUnknown;
        }
    }
}
