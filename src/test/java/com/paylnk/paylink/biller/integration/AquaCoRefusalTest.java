package com.paylnk.paylink.biller.integration;

import com.paylnk.paylink.biller.integration.api.BillerPaymentRequest;
import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;
import com.paylnk.paylink.biller.integration.api.BillerPaymentStatus;
import com.paylnk.paylink.biller.integration.aquaco.AquaCoAdapter;
import com.paylnk.paylink.mockbillers.AquaCoMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AquaCoRefusalTest {

    private AquaCoMockServer aquaCo;
    private AquaCoAdapter adapter;

    @BeforeEach
    void startMock() {
        aquaCo = new AquaCoMockServer(0).start();
        adapter = new AquaCoAdapter(aquaCo.baseUrl(), 5_000);
    }

    @AfterEach
    void stopMock() {
        aquaCo.close();
    }

    @Test
    void paymentAboveTheBillAmountIsRefusedWithAquaCoErrorCode() {
        // AquaCo rejects anything above the bill amount.
        BillerPaymentResult result = adapter.submitPayment(
                new BillerPaymentRequest("PAY-HC3-1", "A-1001", new BigDecimal("400.00"), null));

        assertEquals(BillerPaymentStatus.REFUSED, result.status());
        assertEquals("AQ-102", result.reasonCode());
    }

    @Test
    void refusalCarriesAClearReasonForTheCustomerSms() {
        BillerPaymentResult result = adapter.submitPayment(
                new BillerPaymentRequest("PAY-HC3-2", "A-1001", new BigDecimal("400.00"), null));

        assertNotNull(result.reasonMessage());
        assertTrue(result.reasonMessage().toLowerCase().contains("exceeds"),
                "reason should say why: " + result.reasonMessage());
    }

    @Test
    void anyOtherAquaCoErrorCodeIsAlsoARefusal() {
        aquaCo.behavior().mode = "REFUSE";
        aquaCo.behavior().refusalCode = "AQ-103";

        BillerPaymentResult result = adapter.submitPayment(
                new BillerPaymentRequest("PAY-HC3-3", "A-1001", new BigDecimal("100.00"), null));

        assertEquals(BillerPaymentStatus.REFUSED, result.status());
        assertEquals("AQ-103", result.reasonCode());
    }

    @Test
    void aServerErrorWithoutABusinessAnswerIsUnknownNotRefused() {
        // No SOAP fault = we cannot be sure AquaCo did not take the money, so the hold must stay.
        aquaCo.behavior().mode = "ERROR";

        BillerPaymentResult result = adapter.submitPayment(
                new BillerPaymentRequest("PAY-HC3-4", "A-1001", new BigDecimal("100.00"), null));

        assertEquals(BillerPaymentStatus.UNKNOWN, result.status());
    }

    @Test
    void aValidPaymentIsStillConfirmed() {
        BillerPaymentResult result = adapter.submitPayment(
                new BillerPaymentRequest("PAY-HC3-5", "A-1001", new BigDecimal("180.50"), null));

        assertEquals(BillerPaymentStatus.CONFIRMED, result.status());
        assertNotNull(result.billerTransactionId());
    }
}