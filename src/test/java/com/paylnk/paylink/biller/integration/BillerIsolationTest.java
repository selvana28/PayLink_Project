package com.paylnk.paylink.biller.integration;

import com.paylnk.paylink.biller.integration.api.BillerAdapter;
import com.paylnk.paylink.biller.integration.api.BillerInquiryRequest;
import com.paylnk.paylink.biller.integration.api.BillerPaymentRequest;
import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;
import com.paylnk.paylink.biller.integration.api.BillerPaymentStatus;
import com.paylnk.paylink.biller.integration.api.BillerUnavailableException;
import com.paylnk.paylink.biller.integration.aquaco.AquaCoAdapter;
import com.paylnk.paylink.biller.integration.electroco.ElectroCoAdapter;
import com.paylnk.paylink.biller.integration.topupnet.TopUpNetAdapter;
import com.paylnk.paylink.mockbillers.AquaCoMockServer;
import com.paylnk.paylink.mockbillers.ElectroCoMockServer;
import com.paylnk.paylink.mockbillers.TopUpNetMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Resilience / isolation: one biller that is slow, broken or dead must not stop the other billers,
 * and an adapter must never let a biller failure escape as an exception from submitPayment/queryStatus.
 */
@Timeout(60)
class BillerIsolationTest {

    private static final String TOKEN = "iso-token";

    private ElectroCoMockServer electroCo;
    private AquaCoMockServer aquaCo;
    private TopUpNetMockServer topUpNet;
    private ElectroCoAdapter electroAdapter;
    private AquaCoAdapter aquaAdapter;
    private TopUpNetAdapter topUpAdapter;

    @BeforeEach
    void startAllBillers() {
        electroCo = new ElectroCoMockServer(0).start();
        aquaCo = new AquaCoMockServer(0).start();
        topUpNet = new TopUpNetMockServer(0, TOKEN).start();
        topUpNet.behavior().sendCallback = false;
        electroAdapter = new ElectroCoAdapter(electroCo.baseUrl(), 5_000, ElectroCoMockServer.DEFAULT_SECRET);
        aquaAdapter = new AquaCoAdapter(aquaCo.baseUrl(), 5_000);
        topUpAdapter = new TopUpNetAdapter(topUpNet.baseUrl(), TOKEN, 5_000);
    }

    @AfterEach
    void stopAllBillers() {
        electroCo.close();
        aquaCo.close();
        topUpNet.close();
    }

    @Test
    void aSlowBillerDoesNotHoldBackPaymentsToTheOtherBillers() throws Exception {
        electroCo.behavior().delayMs = 2_000;
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<BillerPaymentResult> slow = pool.submit(() -> electroAdapter.submitPayment(
                    new BillerPaymentRequest("PAY-ISO-1", "1234567", new BigDecimal("10.00"), null)));

            BillerPaymentResult water = aquaAdapter.submitPayment(
                    new BillerPaymentRequest("PAY-ISO-2", "A-1001", new BigDecimal("180.50"), null));
            BillerPaymentResult topUp = topUpAdapter.submitPayment(
                    new BillerPaymentRequest("PAY-ISO-3", "01012345678", new BigDecimal("20.00"), null));

            assertEquals(BillerPaymentStatus.CONFIRMED, water.status());
            assertEquals(BillerPaymentStatus.PENDING, topUp.status());
            assertFalse(slow.isDone(), "the other billers must answer while ElectroCo is still busy");
            assertEquals(BillerPaymentStatus.CONFIRMED, slow.get(10, TimeUnit.SECONDS).status());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aBillerThatTimesOutIsUnknownAndTheOthersStillWork() {
        ElectroCoAdapter impatient = new ElectroCoAdapter(electroCo.baseUrl(), 300, ElectroCoMockServer.DEFAULT_SECRET);
        electroCo.behavior().delayMs = 900;

        BillerPaymentResult timedOut = impatient.submitPayment(
                new BillerPaymentRequest("PAY-ISO-4", "1234567", new BigDecimal("10.00"), null));

        assertEquals(BillerPaymentStatus.UNKNOWN, timedOut.status());
        assertEquals(BillerPaymentStatus.CONFIRMED, aquaAdapter.submitPayment(
                new BillerPaymentRequest("PAY-ISO-5", "A-1001", new BigDecimal("100.00"), null)).status());
        assertEquals(BillerPaymentStatus.PENDING, topUpAdapter.submitPayment(
                new BillerPaymentRequest("PAY-ISO-6", "01012345678", new BigDecimal("20.00"), null)).status());
    }

    @Test
    void aBillerThatReturnsServerErrorsDoesNotAffectTheOthers() {
        aquaCo.behavior().mode = "ERROR";

        assertEquals(BillerPaymentStatus.UNKNOWN, aquaAdapter.submitPayment(
                new BillerPaymentRequest("PAY-ISO-7", "A-1001", new BigDecimal("100.00"), null)).status());
        assertEquals(BillerPaymentStatus.CONFIRMED, electroAdapter.submitPayment(
                new BillerPaymentRequest("PAY-ISO-8", "1234567", new BigDecimal("10.00"), null)).status());
        assertEquals(BillerPaymentStatus.PENDING, topUpAdapter.submitPayment(
                new BillerPaymentRequest("PAY-ISO-9", "01012345678", new BigDecimal("20.00"), null)).status());
    }

    @Test
    void aDeadBillerNeverThrowsOutOfAPaymentOrStatusCallAndInquiriesFailWithATypedError() {
        // every biller URL points to a closed port
        List<BillerAdapter> dead = List.of(
                new ElectroCoAdapter("http://localhost:1", 500, "s"),
                new AquaCoAdapter("http://localhost:1", 500),
                new TopUpNetAdapter("http://localhost:1", "t", 500));

        for (BillerAdapter adapter : dead) {
            String who = adapter.billerCode();
            BillerPaymentResult paid = adapter.submitPayment(
                    new BillerPaymentRequest("PAY-DEAD-" + who, "1234567", new BigDecimal("10.00"), null));
            assertEquals(BillerPaymentStatus.UNKNOWN, paid.status(), who + " payment");
            assertNotNull(paid.reasonCode(), who + " reason code");

            assertEquals(BillerPaymentStatus.UNKNOWN, adapter.queryStatus("PAY-DEAD-" + who).status(), who + " status query");

            assertThrows(BillerUnavailableException.class,
                    () -> adapter.inquire(new BillerInquiryRequest("1234567", new BigDecimal("10.00"))), who + " inquiry");
        }
    }

    @Test
    void oneBillerGoingDownMidwayDoesNotChangeTheBehaviourOfTheOthers() {
        assertEquals(BillerPaymentStatus.CONFIRMED, electroAdapter.submitPayment(
                new BillerPaymentRequest("PAY-ISO-10", "1234567", new BigDecimal("10.00"), null)).status());

        electroCo.close(); // ElectroCo disappears

        assertEquals(BillerPaymentStatus.UNKNOWN, electroAdapter.submitPayment(
                new BillerPaymentRequest("PAY-ISO-11", "1234567", new BigDecimal("10.00"), null)).status());
        assertEquals(BillerPaymentStatus.CONFIRMED, aquaAdapter.submitPayment(
                new BillerPaymentRequest("PAY-ISO-12", "A-1001", new BigDecimal("100.00"), null)).status());
        assertEquals(BillerPaymentStatus.PENDING, topUpAdapter.submitPayment(
                new BillerPaymentRequest("PAY-ISO-13", "01012345678", new BigDecimal("20.00"), null)).status());
    }
}
