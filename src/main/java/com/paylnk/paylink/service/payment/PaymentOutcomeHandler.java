package com.paylnk.paylink.service.payment;

import com.paylnk.paylink.domain.enums.PaymentStatus;
import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;

/**
 * Turns a biller answer into the right transaction (TX5 / TX6 / TX7) and, for a failure, triggers the
 * refund flow AFTER the failure transaction committed. NOT transactional on purpose.
 */
@Service
public class PaymentOutcomeHandler {

    private static final Logger log = LoggerFactory.getLogger(PaymentOutcomeHandler.class);

    /** A biller answer is a fact, so it is accepted while the payment is waiting OR already UNKNOWN. */
    static final Set<PaymentStatus> IN_FLIGHT = EnumSet.of(PaymentStatus.SENT_TO_BILLER, PaymentStatus.UNKNOWN);
    private static final Set<PaymentStatus> ONLY_UNKNOWN = EnumSet.of(PaymentStatus.UNKNOWN);

    private final PaymentSubmissionTx submissionTx;
    private final FailedPaymentRefundService refundService;

    public PaymentOutcomeHandler(PaymentSubmissionTx submissionTx, FailedPaymentRefundService refundService) {
        this.submissionTx = submissionTx;
        this.refundService = refundService;
    }

    /** Result of submitPayment (main flow, or the sweeper re-submitting a FUNDS_HELD payment). */
    public void afterSubmit(Long paymentId, BillerPaymentResult result) {
        switch (result.status()) {
            case CONFIRMED -> submissionTx.complete(paymentId, result.billerTransactionId(), IN_FLIGHT,
                    "BILLER_CONFIRMED");
            // Only an EXPLICIT refusal may fail a payment.
            case REFUSED -> failAndRefund(paymentId, BillerResults.describe(result, "Biller refused the payment"),
                    IN_FLIGHT, "BILLER_REFUSED");
            // Final result arrives by callback; if none comes the sweeper moves it to UNKNOWN.
            case PENDING -> log.info("Payment {} accepted asynchronously, awaiting callback", paymentId);
            // Timeout, unreadable answer, transport error: the biller may have processed it. Never guess.
            case UNKNOWN, NOT_FOUND -> submissionTx.markUnknown(paymentId,
                    Instant.now().plus(PaymentRetrySchedule.FIRST_RETRY_DELAY),
                    BillerResults.TIMEOUT_CODE.equals(result.reasonCode()) ? "BILLER_TIMEOUT" : "BILLER_AMBIGUOUS");
        }
    }

    /** Result of queryStatus in the retry job. {@code retryCountAtStart} makes the bookkeeping race-safe. */
    public void afterStatusQuery(Long paymentId, BillerPaymentResult result, int retryCountAtStart, Instant now) {
        switch (result.status()) {
            case CONFIRMED -> submissionTx.complete(paymentId, result.billerTransactionId(), ONLY_UNKNOWN,
                    "RETRY_CONFIRMED");
            case REFUSED -> failAndRefund(paymentId, BillerResults.describe(result, "Biller refused the payment"),
                    ONLY_UNKNOWN, "RETRY_REFUSED");
            // Still no answer (pending, unreadable, or "no record", which is not proof nothing will be charged):
            // retry_count + 1, next try in 5 min, then 15 min, then it stays UNKNOWN for Support.
            case PENDING, UNKNOWN, NOT_FOUND -> submissionTx.recordFailedRetry(paymentId, retryCountAtStart, now);
        }
    }

    /** TX6 and then (only if this thread made the payment FAILED) the refund flow of diagram 05. */
    public TxResult failAndRefund(Long paymentId, String reason, Set<PaymentStatus> allowedFrom, String trigger) {
        TxResult result = submissionTx.fail(paymentId, reason, allowedFrom, trigger);
        if (result == TxResult.APPLIED) {
            triggerRefund(paymentId);
        }
        return result;
    }

    /** A refund that cannot run now is not lost: the sweeper finds stale FAILED payments and retries it. */
    public void triggerRefund(Long paymentId) {
        try {
            refundService.refund(paymentId);
        } catch (RuntimeException e) {
            log.warn("Refund of payment {} failed, the sweeper will retry: {}", paymentId, e.toString());
        }
    }
}
