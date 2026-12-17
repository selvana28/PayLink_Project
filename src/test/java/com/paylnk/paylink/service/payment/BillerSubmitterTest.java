package com.paylnk.paylink.service.payment;

import com.paylnk.paylink.biller.catalog.domain.Biller;
import com.paylnk.paylink.biller.catalog.domain.BillerService;
import com.paylnk.paylink.biller.catalog.repository.BillerServiceRepository;
import com.paylnk.paylink.biller.integration.BillerGateway;
import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;
import com.paylnk.paylink.biller.integration.api.BillerPaymentStatus;
import com.paylnk.paylink.exception.PaylinkException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * BillerSubmitter between the payment flow and the biller module's BillerGateway (stubbed, no Spring/DB/HTTP).
 * Rule that must never bend: only an EXPLICIT refusal (or a request that never left PayLink) may fail a payment.
 */
class BillerSubmitterTest {

    static class StubGateway extends BillerGateway {
        BillerPaymentResult submitResult;
        RuntimeException submitThrows;
        BillerPaymentResult statusResult;
        String statusBillerCode;

        StubGateway() {
            super(null, null, null, "http://localhost:8080");
        }

        @Override
        public BillerPaymentResult submitPayment(Long id, String ref, String subscriber, BigDecimal amount) {
            if (submitThrows != null) throw submitThrows;
            return submitResult;
        }

        @Override
        public BillerPaymentResult queryStatus(String billerCode, String ref) {
            statusBillerCode = billerCode;
            return statusResult;
        }
    }

    private final DispatchTicket ticket = new DispatchTicket(5L, "PAY-1", 1L, "1234567", new BigDecimal("100.00"));
    private StubGateway gateway;
    private BillerSubmitter submitter;

    @BeforeEach
    void setUp() {
        Biller biller = new Biller();
        biller.setCode("ELECTROCO");
        BillerService service = new BillerService();
        service.setBiller(biller);
        BillerServiceRepository repo = (BillerServiceRepository) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{BillerServiceRepository.class}, (p, m, a) -> {
                    if (m.getName().equals("findWithBillerById")) return Optional.of(service);
                    throw new UnsupportedOperationException(m.getName());
                });
        gateway = new StubGateway();
        submitter = new BillerSubmitter(gateway, repo);
    }

    @Test
    void confirmed_carriesAReceiptPrefixedWithTheBillerCode() {
        gateway.submitResult = BillerPaymentResult.confirmed("EC-1001");
        BillerPaymentResult r = submitter.submit(ticket);
        assertEquals(BillerPaymentStatus.CONFIRMED, r.status());
        assertEquals("ELECTROCO:EC-1001", r.billerTransactionId());
    }

    @Test
    void confirmedWithoutAnId_stillGetsAReceipt() {
        gateway.submitResult = BillerPaymentResult.confirmed(null);
        assertEquals("ELECTROCO:PAY-1", submitter.submit(ticket).billerTransactionId());
    }

    @Test
    void receiptNeverExceedsTheColumnLength() {
        assertEquals(100, BillerResults.receipt("ELECTROCO", "X".repeat(300), "PAY-1").length());
    }

    @Test
    void otherStatuses_passThroughUnchanged() {
        gateway.submitResult = BillerPaymentResult.refused("PAYMENT_DECLINED", "closed");
        assertEquals(BillerPaymentStatus.REFUSED, submitter.submit(ticket).status());
        gateway.submitResult = BillerPaymentResult.pending("TU-1");
        assertEquals(BillerPaymentStatus.PENDING, submitter.submit(ticket).status());
        gateway.submitResult = BillerPaymentResult.unknown("TRANSPORT_TIMEOUT", "t");
        assertEquals(BillerPaymentStatus.UNKNOWN, submitter.submit(ticket).status());
    }

    @Test
    void rejectedBeforeAnythingWasSent_isRefused_soTheHoldIsReleased() {
        for (String code : List.of("BILLER_DISABLED", "AMOUNT_OUT_OF_RANGE", "BILLER_NOT_SUPPORTED", "NOT_FOUND")) {
            gateway.submitThrows = new PaylinkException(code, "nothing was sent", HttpStatus.CONFLICT);
            BillerPaymentResult r = submitter.submit(ticket);
            assertEquals(BillerPaymentStatus.REFUSED, r.status(), code);
        }
    }

    @Test
    void unexpectedErrors_becomeUnknown_neverRefused() {
        gateway.submitThrows = new PaylinkException("SOMETHING_ELSE", "?", HttpStatus.CONFLICT);
        assertEquals(BillerPaymentStatus.UNKNOWN, submitter.submit(ticket).status());
        gateway.submitThrows = new IllegalStateException("boom");
        assertEquals(BillerPaymentStatus.UNKNOWN, submitter.submit(ticket).status());
        gateway.submitThrows = null;
        gateway.submitResult = null;
        assertEquals(BillerPaymentStatus.UNKNOWN, submitter.submit(ticket).status());
    }

    @Test
    void queryStatus_asksTheBillerOfTheService_andPrefixesTheReceipt() {
        gateway.statusResult = BillerPaymentResult.confirmed("EC-7");
        BillerPaymentResult r = submitter.queryStatus(1L, "PAY-1");
        assertEquals("ELECTROCO", gateway.statusBillerCode);
        assertEquals("ELECTROCO:EC-7", r.billerTransactionId());
    }

    @Test
    void queryStatus_noRecordAtTheBiller_isNotTurnedIntoAnything() {
        gateway.statusResult = BillerPaymentResult.notFound();
        assertEquals(BillerPaymentStatus.NOT_FOUND, submitter.queryStatus(1L, "PAY-1").status());
    }
}
