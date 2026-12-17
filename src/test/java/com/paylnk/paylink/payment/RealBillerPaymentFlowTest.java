package com.paylnk.paylink.payment;

import static org.junit.jupiter.api.Assertions.*;

import com.paylnk.paylink.biller.integration.callback.BillerCallbackService;
import com.paylnk.paylink.biller.integration.callback.CallbackOutcome;
import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.enums.LedgerEntryType;
import com.paylnk.paylink.domain.enums.PaymentStatus;
import com.paylnk.paylink.dto.PayRequest;
import com.paylnk.paylink.dto.PaymentResponse;
import com.paylnk.paylink.mockbillers.ElectroCoMockServer;
import com.paylnk.paylink.mockbillers.TopUpNetMockServer;
import com.paylnk.paylink.service.payment.recovery.UnknownPaymentRetryService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.jdbc.Sql;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * The integration itself: PaymentService -> real BillerGateway -> real adapters -> the mock billers.
 * No fake biller here. Seeded services: 1 = ElectroCo electricity (fee 2.50), 3 = TopUpNet mobile top-up (1.5 %, min 1).
 * The mock TopUpNet does NOT call back by itself; the test posts the callback through BillerCallbackService,
 * which is exactly what BillerCallbackController does.
 *
 * Cleanup: @Sql wipes payment-side rows before each method, and receipt IDs are unique per JVM run.
 * Together they make this suite idempotent: ./mvnw test can be run repeatedly against the same database.
 */
@Sql(statements = {
        "DELETE FROM payment_transitions",
        "DELETE FROM refund_requests",
        "DELETE FROM ledger_entries",
        "DELETE FROM payments"
}, executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class RealBillerPaymentFlowTest extends PaymentTestSupport {

    /** Unique per JVM run: no cross-run clash on uk_payments_receipt. */
    private static final String RUN = UUID.randomUUID().toString().substring(0, 8);

    private static final ElectroCoMockServer ELECTRO = new ElectroCoMockServer(0).start();
    private static final TopUpNetMockServer TOPUP = new TopUpNetMockServer(0, "topupnet-callback-secret").start();

    @DynamicPropertySource
    static void billers(DynamicPropertyRegistry registry) {
        registry.add("paylink.billers.electroco.base-url", ELECTRO::baseUrl);
        registry.add("paylink.billers.topupnet.base-url", TOPUP::baseUrl);
    }

    @AfterAll
    static void stopMocks() {
        ELECTRO.close();
        TOPUP.close();
    }

    @Autowired private BillerCallbackService callbackService;
    @Autowired private UnknownPaymentRetryService retryService;

    @BeforeEach
    void resetMocks() {
        ELECTRO.reset();
        TOPUP.reset();
        TOPUP.behavior().sendCallback = false;
    }

    private PayRequest electricity(Account payer, String amount) {
        return new PayRequest(1L, "1234567", new BigDecimal(amount), newKey(), payer.getId(), null, null);
    }

    private PayRequest topUp(Account payer, String amount) {
        return new PayRequest(3L, "01012345678", new BigDecimal(amount), newKey(), payer.getId(), null, null);
    }

    @Test
    void electricityBill_isPaidAtElectroCo_andCompletes() {
        Account customer = newCustomer("1000.00");

        PaymentResponse r = paymentService.pay(electricity(customer, "100.00"));

        assertEquals(PaymentStatus.COMPLETED, r.status());
        assertMoney("2.50", r.feeAmount());
        assertMoney("102.50", r.totalAmount());
        assertTrue(r.receiptReference().startsWith("ELECTROCO:EC-"), r.receiptReference());
        assertEquals(1, ELECTRO.paymentCount());
        assertEquals(10000L, ELECTRO.storedAmountPiasters(r.paymentReference()));
        assertMoney("897.50", walletLedgerService.getAvailableBalance(walletId(customer)));
        assertEquals(1, countEntries(r.paymentId(), LedgerEntryType.CHARGE));
    }

    @Test
    void unknownMeter_isRejectedByTheInquiry_andNothingIsCreatedOrHeld() {
        Account customer = newCustomer("1000.00");

        var request = new PayRequest(1L, "0000000", new BigDecimal("100.00"), newKey(), customer.getId(), null, null);
        var e = assertThrows(com.paylnk.paylink.exception.PaylinkException.class, () -> paymentService.pay(request));

        assertEquals("INVALID_BILL", e.getErrorCode());
        assertMoney("1000.00", walletLedgerService.getAvailableBalance(walletId(customer)));
        assertEquals(0, ELECTRO.paymentCount());
    }

    @Test
    void billerRefuses_holdIsReleased() {
        Account customer = newCustomer("1000.00");
        ELECTRO.behavior().mode = "REFUSE";

        PaymentResponse r = paymentService.pay(electricity(customer, "100.00"));

        assertEquals(PaymentStatus.REFUNDED, r.status());
        assertMoney("1000.00", walletLedgerService.getAvailableBalance(walletId(customer)));
        assertEquals(0, countEntries(r.paymentId(), LedgerEntryType.CHARGE));
    }

    @Test
    void billerError500_isUnknown_fundsStayHeld_andTheRetryFindsNoRecord() {
        Account customer = newCustomer("1000.00");
        ELECTRO.behavior().mode = "ERROR";

        PaymentResponse r = paymentService.pay(electricity(customer, "100.00"));

        assertEquals(PaymentStatus.UNKNOWN, r.status());
        assertMoney("102.50", walletLedgerService.getHeldBalance(walletId(customer)));

        // ElectroCo never stored it (404), which is not proof that nothing will be charged: it stays UNKNOWN.
        ELECTRO.behavior().mode = "NORMAL";
        retryService.retryDue(Instant.now().plusSeconds(120));
        var stored = paymentRepository.findById(r.paymentId()).orElseThrow();
        assertEquals(PaymentStatus.UNKNOWN, stored.getStatus());
        assertEquals(1, stored.getRetryCount());
        assertEquals(0, countEntries(r.paymentId(), LedgerEntryType.RELEASE));
    }

    @Test
    void mobileTopUp_isAsync_andTheCallbackCompletesIt_exactlyOnce() {
        Account customer = newCustomer("1000.00");

        PaymentResponse pending = paymentService.pay(topUp(customer, "100.00"));

        assertEquals(PaymentStatus.SENT_TO_BILLER, pending.status());
        assertMoney("1.50", pending.feeAmount());
        assertMoney("101.50", walletLedgerService.getHeldBalance(walletId(customer)));

        String topupId = "TU-" + RUN + "-1";
        String body = "{\"topup_id\":\"" + topupId + "\",\"reference\":\"" + pending.paymentReference()
                + "\",\"status\":\"success\"}";
        Map<String, String> headers = Map.of("x-callback-token", "topupnet-callback-secret");

        assertEquals(CallbackOutcome.ACCEPTED, callbackService.process("TOPUPNET", body, headers));

        var done = paymentRepository.findById(pending.paymentId()).orElseThrow();
        assertEquals(PaymentStatus.COMPLETED, done.getStatus(), "the callback's writes must really be committed");
        assertEquals("TOPUPNET:" + topupId, done.getReceiptReference());
        assertEquals(1, countEntries(pending.paymentId(), LedgerEntryType.CHARGE));
        assertMoney("898.50", walletLedgerService.getAvailableBalance(walletId(customer)));

        // The same callback again is ignored by the callback table and never reaches the payment.
        assertEquals(CallbackOutcome.DUPLICATE_IGNORED, callbackService.process("TOPUPNET", body, headers));
        assertEquals(1, countEntries(pending.paymentId(), LedgerEntryType.CHARGE));
    }

    @Test
    void mobileTopUp_failureCallback_releasesTheHold() {
        Account customer = newCustomer("1000.00");
        PaymentResponse pending = paymentService.pay(topUp(customer, "100.00"));

        String topupId = "TU-" + RUN + "-2";
        String body = "{\"topup_id\":\"" + topupId + "\",\"reference\":\"" + pending.paymentReference()
                + "\",\"status\":\"failed\",\"reason\":\"Operator rejected the top-up\"}";
        callbackService.process("TOPUPNET", body, Map.of("x-callback-token", "topupnet-callback-secret"));

        assertEquals(PaymentStatus.REFUNDED, paymentRepository.findById(pending.paymentId()).orElseThrow().getStatus());
        assertMoney("1000.00", walletLedgerService.getAvailableBalance(walletId(customer)));
    }
}