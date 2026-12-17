package com.paylnk.paylink.service.payment;

import com.paylnk.paylink.biller.integration.api.BillerCallback;
import com.paylnk.paylink.biller.integration.callback.BillerCallbackReceivedEvent;
import com.paylnk.paylink.domain.enums.ActorType;
import com.paylnk.paylink.service.AuditService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Applies a recorded biller callback to its payment. BillerCallbackService (biller module) records the callback and
 * publishes BillerCallbackReceivedEvent; this listener hands it to PaymentCallbackHandler.
 *
 *  - AFTER_COMMIT: the callback row is durable before the payment is touched; duplicates are never published.
 *  - NOT_SUPPORTED: after the commit the callback's transaction is still bound to the thread; a plain
 *    @Transactional method called from here would JOIN it and its writes would silently never be committed.
 *    Suspending it lets each payment transaction (TX5/TX6 ...) start for real.
 *
 * A failure never reaches the biller (the callback is stored, a retry would be ignored as duplicate). The payment then
 * stays SENT_TO_BILLER; the sweeper moves it to UNKNOWN and the retry job asks the biller for the real status.
 * The failure is logged and audited so Support can see it.
 */
@Component
public class PaymentCallbackListener {

    private static final Logger log = LoggerFactory.getLogger(PaymentCallbackListener.class);

    private final PaymentCallbackHandler handler;
    private final AuditService auditService;

    public PaymentCallbackListener(PaymentCallbackHandler handler, AuditService auditService) {
        this.handler = handler;
        this.auditService = auditService;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void onBillerCallback(BillerCallbackReceivedEvent event) {
        BillerCallback cb = event.callback();
        try {
            switch (cb.status()) {
                case CONFIRMED -> handler.handle(cb.paymentReference(), true,
                        BillerResults.receipt(cb.billerCode(), cb.billerTransactionId(), cb.paymentReference()), null);
                case REFUSED -> handler.handle(cb.paymentReference(), false, null,
                        cb.reason() == null || cb.reason().isBlank() ? "Biller reported failure" : cb.reason());
                default -> log.warn("Callback for {} has status {}, which does not settle a payment: ignored",
                        cb.paymentReference(), cb.status());
            }
        } catch (RuntimeException e) {
            log.error("Could not apply the {} callback for payment {}; the recovery jobs will resolve it",
                    cb.billerCode(), cb.paymentReference(), e);
            audit(cb, e);
        }
    }

    private void audit(BillerCallback cb, RuntimeException cause) {
        try {
            auditService.logIndependent(null, ActorType.SYSTEM, "BILLER_CALLBACK_NOT_APPLIED", "PAYMENT",
                    cut(cb.paymentReference(), 80), cut(cb.billerCode() + " " + cb.status() + ": " + cause, 255), null);
        } catch (RuntimeException e) {
            log.warn("Could not audit the failed callback for {}: {}", cb.paymentReference(), e.toString());
        }
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
