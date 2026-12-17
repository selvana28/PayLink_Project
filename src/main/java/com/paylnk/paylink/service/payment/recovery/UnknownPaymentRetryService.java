package com.paylnk.paylink.service.payment.recovery;

import com.paylnk.paylink.service.payment.BillerSubmitter;
import com.paylnk.paylink.service.payment.PaymentOutcomeHandler;
import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/**
 * "Retry Unknown Payments" (diagram 04): ask the biller for the real status of every due UNKNOWN payment.
 *   confirmed -> TX5 (COMPLETED, one CHARGE)    refused -> TX6 (FAILED) and the refund flow
 *   no answer -> retry_count + 1, next try in 5 min, then 15 min, then it stays UNKNOWN for Support.
 * The biller is queried outside any transaction. If the retry job and a callback race, the row lock and
 * the status guard in the TX5 / TX6 methods let exactly one of them win.
 * NOT transactional: the transactions are in PaymentRecoveryTx / PaymentSubmissionTx.
 */
@Service
public class UnknownPaymentRetryService {

    private static final Logger log = LoggerFactory.getLogger(UnknownPaymentRetryService.class);

    private final PaymentRecoveryTx recoveryTx;
    private final BillerSubmitter billerSubmitter;
    private final PaymentOutcomeHandler outcomeHandler;

    public UnknownPaymentRetryService(PaymentRecoveryTx recoveryTx, BillerSubmitter billerSubmitter,
                                      PaymentOutcomeHandler outcomeHandler) {
        this.recoveryTx = recoveryTx;
        this.billerSubmitter = billerSubmitter;
        this.outcomeHandler = outcomeHandler;
    }

    /** @return how many payments were processed (takes "now" as a parameter so tests control the clock) */
    public int retryDue(Instant now) {
        List<RetryTicket> due = recoveryTx.findDueForRetry(now);
        for (RetryTicket t : due) {
            try {
                BillerPaymentResult result = billerSubmitter.queryStatus(t.billerServiceId(), t.paymentReference());
                outcomeHandler.afterStatusQuery(t.paymentId(), result, t.retryCount(), now);
            } catch (RuntimeException e) {
                log.warn("Retry of payment {} failed, it stays UNKNOWN: {}", t.paymentReference(), e.toString());
            }
        }
        return due.size();
    }
}
