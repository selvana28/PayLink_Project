package com.paylnk.paylink.service.payment.recovery;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** The System Scheduler of diagram 04. Thin on purpose: the logic lives in the services (and is tested there). */
@Component
public class PaymentRecoveryScheduler {

    private static final Logger log = LoggerFactory.getLogger(PaymentRecoveryScheduler.class);

    private final UnknownPaymentRetryService retryService;
    private final PaymentSweeperService sweeperService;

    public PaymentRecoveryScheduler(UnknownPaymentRetryService retryService, PaymentSweeperService sweeperService) {
        this.retryService = retryService;
        this.sweeperService = sweeperService;
    }

    @Scheduled(initialDelayString = "${paylink.recovery.initial-delay-ms:30000}",
            fixedDelayString = "${paylink.recovery.retry-interval-ms:30000}")
    public void retryUnknownPayments() {
        try {
            retryService.retryDue(Instant.now());
        } catch (RuntimeException e) {
            log.error("Retry Unknown Payments job failed", e);
        }
    }

    @Scheduled(initialDelayString = "${paylink.recovery.initial-delay-ms:30000}",
            fixedDelayString = "${paylink.recovery.sweep-interval-ms:60000}")
    public void sweepStalePayments() {
        try {
            sweeperService.sweep(Instant.now());
        } catch (RuntimeException e) {
            log.error("Recovery sweeper job failed", e);
        }
    }
}
