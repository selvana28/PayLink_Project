package com.paylnk.paylink.service.payment;

import com.paylnk.paylink.biller.catalog.repository.BillerServiceRepository;
import com.paylnk.paylink.biller.integration.BillerGateway;
import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;
import com.paylnk.paylink.exception.PaylinkException;
import com.paylnk.paylink.exception.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Calls the biller module (BillerGateway) OUTSIDE any database transaction and never throws.
 * Whatever goes wrong becomes an UNKNOWN result: the biller may have processed the payment, so we must never
 * guess FAILED. The 10 s timeout is enforced by the biller adapters.
 */
@Component
public class BillerSubmitter {

    private static final Logger log = LoggerFactory.getLogger(BillerSubmitter.class);

    /**
     * Errors the gateway raises BEFORE it contacts the biller (unknown service, biller disabled in the meantime,
     * amount outside the service limits, no adapter deployed). Nothing was sent, so it is safe to treat them as a
     * refusal: the payment fails and the hold is released instead of waiting as UNKNOWN.
     */
    private static final Set<String> NOT_SENT_CODES =
            Set.of("NOT_FOUND", "BILLER_DISABLED", "AMOUNT_OUT_OF_RANGE", "BILLER_NOT_SUPPORTED");

    private final BillerGateway gateway;
    private final BillerServiceRepository services;

    public BillerSubmitter(BillerGateway gateway, BillerServiceRepository services) {
        this.gateway = gateway;
        this.services = services;
    }

    public BillerPaymentResult submit(DispatchTicket t) {
        try {
            String code = billerCode(t.billerServiceId());
            BillerPaymentResult result = gateway.submitPayment(t.billerServiceId(), t.paymentReference(),
                    t.subscriberIdentifier(), t.billAmount());
            return BillerResults.withReceipt(code, t.paymentReference(), result);
        } catch (PaylinkException e) {
            if (NOT_SENT_CODES.contains(e.getErrorCode())) {
                return BillerPaymentResult.refused(e.getErrorCode(), e.getMessage());
            }
            log.warn("Biller call for {} failed: {}", t.paymentReference(), e.toString());
            return BillerPaymentResult.unknown("ADAPTER_ERROR", e.getClass().getSimpleName());
        } catch (Exception e) {
            log.warn("Biller call for {} failed: {}", t.paymentReference(), e.toString());
            return BillerPaymentResult.unknown("ADAPTER_ERROR", e.getClass().getSimpleName());
        }
    }

    public BillerPaymentResult queryStatus(Long billerServiceId, String paymentReference) {
        try {
            String code = billerCode(billerServiceId);
            return BillerResults.withReceipt(code, paymentReference, gateway.queryStatus(code, paymentReference));
        } catch (Exception e) {
            log.warn("Status query for {} failed: {}", paymentReference, e.toString());
            return BillerPaymentResult.unknown("ADAPTER_ERROR", e.getClass().getSimpleName());
        }
    }

    private String billerCode(Long billerServiceId) {
        return services.findWithBillerById(billerServiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Service not found: " + billerServiceId))
                .getBiller().getCode();
    }
}
