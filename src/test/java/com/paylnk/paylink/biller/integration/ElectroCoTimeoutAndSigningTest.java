package com.paylnk.paylink.biller.integration;

import com.paylnk.paylink.biller.integration.api.BillerPaymentRequest;
import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;
import com.paylnk.paylink.biller.integration.api.BillerPaymentStatus;
import com.paylnk.paylink.biller.integration.electroco.ElectroCoAdapter;
import com.paylnk.paylink.mockbillers.ElectroCoMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ElectroCo requirement: a biller that takes longer than 10 seconds makes the payment UNKNOWN
 * (never failed, never confirmed), and a later status query finds the real outcome.
 * The other timeout tests use a 300 ms adapter; this one uses the timeout the application really ships with.
 */
class ElectroCoTimeoutAndSigningTest {

    private ElectroCoMockServer electroCo;

    @BeforeEach
    void startMock() {
        electroCo = new ElectroCoMockServer(0).start();
    }

    @AfterEach
    void stopMock() {
        electroCo.close();
    }

    @Test
    @Timeout(60)
    void withTheDefaultConfigurationABillerSlowerThanTenSecondsIsUnknownAndLaterQueryFindsThePayment()
            throws InterruptedException {
        new ApplicationContextRunner()
                // deliberately NO paylink.billers.timeout-millis: the production default must be 10 s
                .withPropertyValues(
                        "paylink.billers.electroco.base-url=" + electroCo.baseUrl(),
                        "paylink.billers.electroco.signing-secret=" + ElectroCoMockServer.DEFAULT_SECRET)
                .withBean(ElectroCoAdapter.class)
                .run(context -> {
                    ElectroCoAdapter adapter = context.getBean(ElectroCoAdapter.class);
                    electroCo.behavior().delayMs = 11_000;

                    long start = System.nanoTime();
                    BillerPaymentResult result = adapter.submitPayment(
                            new BillerPaymentRequest("PAY-E-T10", "1234567", new BigDecimal("350.00"), null));
                    long elapsedMs = (System.nanoTime() - start) / 1_000_000;

                    assertEquals(BillerPaymentStatus.UNKNOWN, result.status());
                    assertTrue(result.reasonCode().startsWith("TRANSPORT_"), "reason: " + result.reasonCode());
                    assertTrue(elapsedMs >= 9_500, "must wait ~10 s before giving up, waited " + elapsedMs + " ms");
                    assertTrue(elapsedMs < 10_900, "must give up at ~10 s, not wait for the 11 s answer: " + elapsedMs + " ms");
                });

        Thread.sleep(2_000); // the slow biller finishes after we gave up
        electroCo.behavior().delayMs = 0;
        ElectroCoAdapter reconciler = new ElectroCoAdapter(electroCo.baseUrl(), 5_000, ElectroCoMockServer.DEFAULT_SECRET);
        assertEquals(BillerPaymentStatus.CONFIRMED, reconciler.queryStatus("PAY-E-T10").status());
    }

    @Test
    void statusQueriesAreSignedToo() {
        ElectroCoAdapter wrongSecret = new ElectroCoAdapter(electroCo.baseUrl(), 5_000, "not-the-secret");

        BillerPaymentResult result = wrongSecret.queryStatus("PAY-E-SIG");

        // an unsigned/mis-signed GET must be rejected, not answered with "not found" or a payment
        assertEquals(BillerPaymentStatus.REFUSED, result.status());
        assertEquals("INVALID_SIGNATURE", result.reasonCode());
    }
}
