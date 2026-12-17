package com.paylnk.paylink.biller.integration;

import com.paylnk.paylink.biller.integration.api.BillNotFoundException;
import com.paylnk.paylink.biller.integration.api.BillerInquiryRequest;
import com.paylnk.paylink.biller.integration.api.BillerInquiryResult;
import com.paylnk.paylink.biller.integration.api.BillerPaymentRequest;
import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;
import com.paylnk.paylink.biller.integration.api.BillerPaymentStatus;
import com.paylnk.paylink.biller.integration.api.BillerUnavailableException;
import com.paylnk.paylink.biller.integration.electroco.ElectroCoAdapter;
import com.paylnk.paylink.mockbillers.ElectroCoMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** ElectroCo adapter against the real mock server: inquiry, payment, status, timeout, idempotent resend. */
class ElectroCoAdapterTest {

    private ElectroCoMockServer electroCo;
    private ElectroCoAdapter adapter;

    @BeforeEach
    void startMock() {
        electroCo = new ElectroCoMockServer(0).start();
        adapter = new ElectroCoAdapter(electroCo.baseUrl(), 5_000, ElectroCoMockServer.DEFAULT_SECRET);
    }

    @AfterEach
    void stopMock() {
        electroCo.close();
    }

    @Test
    void inquiryReturnsTheBillAsAnExactDecimal() {
        BillerInquiryResult bill = adapter.inquire(new BillerInquiryRequest("1234567", null));

        assertEquals(0, new BigDecimal("350.00").compareTo(bill.amountDue()));
        assertEquals("Sara Ahmed", bill.customerName());
        assertEquals("EGP", bill.currency());
    }

    @Test
    void inquiryForUnknownMeterGivesAClearNotFoundError() {
        assertThrows(BillNotFoundException.class, () -> adapter.inquire(new BillerInquiryRequest("0000000", null)));
    }

    @Test
    void paymentIsConfirmedImmediately() {
        BillerPaymentResult result = adapter.submitPayment(
                new BillerPaymentRequest("PAY-E-1", "1234567", new BigDecimal("350.00"), null));

        assertEquals(BillerPaymentStatus.CONFIRMED, result.status());
        assertNotNull(result.billerTransactionId());
    }

    @Test
    void sendingTheSameReferenceTwiceNeverCreatesASecondPayment() {
        BillerPaymentRequest request = new BillerPaymentRequest("PAY-E-2", "1234567", new BigDecimal("350.00"), null);

        BillerPaymentResult first = adapter.submitPayment(request);
        BillerPaymentResult second = adapter.submitPayment(request);

        assertEquals(first.billerTransactionId(), second.billerTransactionId());
        assertEquals(1, electroCo.paymentCount(), "the biller must hold exactly one payment");
    }

    @Test
    void businessRefusalIsReportedAsRefused() {
        electroCo.behavior().mode = "REFUSE";

        BillerPaymentResult result = adapter.submitPayment(
                new BillerPaymentRequest("PAY-E-3", "1234567", new BigDecimal("350.00"), null));

        assertEquals(BillerPaymentStatus.REFUSED, result.status());
        assertEquals("PAYMENT_DECLINED", result.reasonCode());
    }

    @Test
    void aSlowBillerMakesTheResultUnknownAndALaterQueryFindsThePayment() throws InterruptedException {
        // Hard case 2 at adapter level: the biller is slower than our timeout.
        ElectroCoAdapter impatient = new ElectroCoAdapter(electroCo.baseUrl(), 300, ElectroCoMockServer.DEFAULT_SECRET);
        electroCo.behavior().delayMs = 900;

        BillerPaymentResult result = impatient.submitPayment(
                new BillerPaymentRequest("PAY-E-4", "1234567", new BigDecimal("350.00"), null));
        assertEquals(BillerPaymentStatus.UNKNOWN, result.status());

        Thread.sleep(1_200); // the slow biller finishes the payment after we gave up
        electroCo.behavior().delayMs = 0;
        BillerPaymentResult later = adapter.queryStatus("PAY-E-4");
        assertEquals(BillerPaymentStatus.CONFIRMED, later.status());
    }

    // ---- ElectroCo v2 specifics -------------------------------------------------------------

    @Test
    void v2AmountsTravelAsIntegerPiastersAndComeBackAsExactPounds() {
        adapter.submitPayment(new BillerPaymentRequest("PAY-E-6", "1234567", new BigDecimal("350.25"), null));

        assertEquals(35025L, electroCo.storedAmountPiasters("PAY-E-6"));
        assertEquals(new BigDecimal("120.75"), adapter.inquire(new BillerInquiryRequest("7654321", null)).amountDue());
    }

    @Test
    void anAmountWithAFractionOfAPiasterIsRefusedLocallyAndNothingIsSent() {
        BillerPaymentResult result = adapter.submitPayment(
                new BillerPaymentRequest("PAY-E-7", "1234567", new BigDecimal("10.005"), null));

        assertEquals(BillerPaymentStatus.REFUSED, result.status());
        assertEquals(0, electroCo.paymentCount());
    }

    @Test
    void everyRequestIsSignedAndAWrongSecretIsRejectedByTheBiller() {
        ElectroCoAdapter wrongSecret = new ElectroCoAdapter(electroCo.baseUrl(), 5_000, "not-the-secret");

        BillerPaymentResult result = wrongSecret.submitPayment(
                new BillerPaymentRequest("PAY-E-8", "1234567", new BigDecimal("1.00"), null));

        assertEquals(BillerPaymentStatus.REFUSED, result.status());
        assertEquals("INVALID_SIGNATURE", result.reasonCode());
        assertEquals(0, electroCo.paymentCount());
        assertThrows(BillerUnavailableException.class, () -> wrongSecret.inquire(new BillerInquiryRequest("1234567", null)));
    }

    @Test
    void theOldV1ContractIsGoneSoNothingStillCallsIt() {
        // the mock answers 410 on /v1: if any caller still used v1 the payment tests above would fail
        assertEquals(BillerPaymentStatus.CONFIRMED, adapter.submitPayment(
                new BillerPaymentRequest("PAY-E-9", "1234567", new BigDecimal("5.00"), null)).status());
    }

    @Test
    void queryingAPaymentTheBillerNeverSawIsNotFound() {
        assertEquals(BillerPaymentStatus.NOT_FOUND, adapter.queryStatus("PAY-NEVER-SENT").status());
    }

    @Test
    void aDeadBillerIsUnknownForPaymentsAndUnavailableForInquiries() {
        ElectroCoAdapter dead = new ElectroCoAdapter("http://localhost:1", 500, "s");

        assertEquals(BillerPaymentStatus.UNKNOWN, dead.submitPayment(
                new BillerPaymentRequest("PAY-E-5", "1234567", new BigDecimal("10.00"), null)).status());
        assertThrows(BillerUnavailableException.class, () -> dead.inquire(new BillerInquiryRequest("1234567", null)));
    }
}