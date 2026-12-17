package com.paylnk.paylink.payment;

import com.paylnk.paylink.biller.catalog.domain.BillerService;
import com.paylnk.paylink.biller.catalog.repository.BillerServiceRepository;
import com.paylnk.paylink.biller.catalog.service.BillerCatalogService;
import com.paylnk.paylink.biller.integration.BillerGateway;
import com.paylnk.paylink.biller.integration.api.BillerInquiryResult;
import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;
import com.paylnk.paylink.biller.integration.factory.BillerAdapterFactory;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A controllable biller for tests: the biller module's own BillerGateway with only the three calls that leave
 * PayLink replaced (inquire, submitPayment, queryStatus). Catalog lookups stay real. Set what the next calls answer.
 */
class FakeBillerGateway extends BillerGateway {

    enum Outcome { CONFIRMED, REFUSED, TIMEOUT, ACCEPTED_ASYNC, AMBIGUOUS }

    volatile Outcome submitOutcome = Outcome.CONFIRMED;
    volatile Outcome statusOutcome = Outcome.CONFIRMED;
    final AtomicInteger submitCalls = new AtomicInteger();

    FakeBillerGateway(BillerServiceRepository services, BillerCatalogService catalog, BillerAdapterFactory factory) {
        super(services, catalog, factory, "http://localhost:8080");
    }

    void reset() {
        submitOutcome = Outcome.CONFIRMED;
        statusOutcome = Outcome.CONFIRMED;
        submitCalls.set(0);
    }

    @Override
    public BillerInquiryResult inquire(BillerService service, Map<String, String> fields, BigDecimal requestedAmount) {
        return new BillerInquiryResult("fake", "Fake Customer", requestedAmount, "EGP", "FAKE-BILL");
    }

    @Override
    public BillerPaymentResult submitPayment(Long serviceId, String paymentReference, String subscriberIdentifier,
                                             BigDecimal billAmount) {
        submitCalls.incrementAndGet();
        return result(submitOutcome, paymentReference);
    }

    @Override
    public BillerPaymentResult queryStatus(String billerCode, String paymentReference) {
        return result(statusOutcome, paymentReference);
    }

    private static BillerPaymentResult result(Outcome outcome, String reference) {
        return switch (outcome) {
            case CONFIRMED -> BillerPaymentResult.confirmed("RCPT-" + reference);
            case REFUSED -> BillerPaymentResult.refused("FAKE_REFUSED", "Refused by the fake biller");
            case TIMEOUT -> BillerPaymentResult.unknown("TRANSPORT_TIMEOUT", "No answer within 10 s");
            case ACCEPTED_ASYNC -> BillerPaymentResult.pending("FAKE-1");
            case AMBIGUOUS -> BillerPaymentResult.unknown("AMBIGUOUS_RESPONSE", "garbled reply");
        };
    }
}
