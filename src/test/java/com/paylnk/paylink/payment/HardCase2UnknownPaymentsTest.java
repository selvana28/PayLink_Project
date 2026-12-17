package com.paylnk.paylink.payment;

import static org.junit.jupiter.api.Assertions.*;

import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.enums.LedgerEntryType;
import com.paylnk.paylink.domain.enums.PaymentStatus;
import com.paylnk.paylink.dto.PaymentResponse;
import com.paylnk.paylink.service.payment.PaymentCallbackHandler;
import com.paylnk.paylink.service.payment.TxResult;
import com.paylnk.paylink.service.payment.recovery.UnknownPaymentRetryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.jdbc.Sql;

import java.time.Instant;
import java.util.concurrent.*;

/**
 * Hard Case 2: the biller (ElectroCo) times out, the payment becomes UNKNOWN, funds stay held,
 * and recovering it (retry job and/or callback) never charges twice.
 */
@Sql(statements = {
        "DELETE FROM payment_transitions",
        "DELETE FROM refund_requests",
        "DELETE FROM ledger_entries",
        "DELETE FROM payments"
}, executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class HardCase2UnknownPaymentsTest extends PaymentTestBase {

    @Autowired private UnknownPaymentRetryService retryService;
    @Autowired private PaymentCallbackHandler callbackHandler;

    /** "In 2 minutes": the first retry is due 1 minute after the payment became UNKNOWN. */
    private static Instant retryTime() {
        return Instant.now().plusSeconds(120);
    }

    private PaymentResponse payAndTimeout(Account customer) {
        biller.submitOutcome = FakeBillerGateway.Outcome.TIMEOUT;
        PaymentResponse r = paymentService.pay(request(customer, newKey(), "100.00"));
        assertEquals(PaymentStatus.UNKNOWN, r.status());
        biller.submitOutcome = FakeBillerGateway.Outcome.CONFIRMED;
        return r;
    }

    @Test
    void timeout_thenRetryFindsSuccess_chargesExactlyOnce() {
        Account customer = newCustomer("1000.00");
        PaymentResponse unknown = payAndTimeout(customer);
        assertMoney("102.50", walletLedgerService.getHeldBalance(walletId(customer)));

        biller.statusOutcome = FakeBillerGateway.Outcome.CONFIRMED;
        retryService.retryDue(retryTime());

        assertEquals(PaymentStatus.COMPLETED, paymentRepository.findById(unknown.paymentId()).orElseThrow().getStatus());
        assertEquals(1, countEntries(unknown.paymentId(), LedgerEntryType.CHARGE));
        assertMoney("897.50", walletLedgerService.getAvailableBalance(walletId(customer)));
        assertMoney("0.00", walletLedgerService.getHeldBalance(walletId(customer)));

        // A second run of the job finds nothing to do: still one CHARGE.
        retryService.retryDue(retryTime());
        assertEquals(1, countEntries(unknown.paymentId(), LedgerEntryType.CHARGE));
    }

    @Test
    void timeout_thenRetryFindsRefusal_releasesTheHold() {
        Account customer = newCustomer("1000.00");
        PaymentResponse unknown = payAndTimeout(customer);

        biller.statusOutcome = FakeBillerGateway.Outcome.REFUSED;
        retryService.retryDue(retryTime());

        assertEquals(PaymentStatus.REFUNDED, paymentRepository.findById(unknown.paymentId()).orElseThrow().getStatus());
        assertMoney("1000.00", walletLedgerService.getAvailableBalance(walletId(customer)));
        // 2 rows = one RELEASE (AVAILABLE + HELD bucket), see PaymentFlowTest for the convention.
        assertEquals(2, countEntries(unknown.paymentId(), LedgerEntryType.RELEASE));
    }

    @Test
    void stillNoAnswer_staysUnknown_withRetriesCountedAndFundsHeld() {
        Account customer = newCustomer("1000.00");
        PaymentResponse unknown = payAndTimeout(customer);

        biller.statusOutcome = FakeBillerGateway.Outcome.TIMEOUT;
        retryService.retryDue(retryTime());                       // retry 1 (+5 min next)
        retryService.retryDue(Instant.now().plusSeconds(600));    // retry 2 (+15 min next)
        retryService.retryDue(Instant.now().plusSeconds(3600));   // retry 3 (no more retries)
        retryService.retryDue(Instant.now().plusSeconds(7200));   // nothing left to do

        var stored = paymentRepository.findById(unknown.paymentId()).orElseThrow();
        assertEquals(PaymentStatus.UNKNOWN, stored.getStatus());
        assertEquals(3, stored.getRetryCount());
        assertNull(stored.getNextRetryAt());
        assertMoney("102.50", walletLedgerService.getHeldBalance(walletId(customer)));
    }

    @Test
    void callbackRacingTheRetryJob_chargesExactlyOnce() throws Exception {
        Account customer = newCustomer("1000.00");
        PaymentResponse unknown = payAndTimeout(customer);
        String reference = unknown.paymentReference();
        biller.statusOutcome = FakeBillerGateway.Outcome.CONFIRMED;

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        Future<TxResult> callback = pool.submit(() -> {
            go.await();
            return callbackHandler.handle(reference, true, "RCPT-CALLBACK-" + reference, null);
        });
        Future<Integer> retry = pool.submit(() -> {
            go.await();
            return retryService.retryDue(retryTime());
        });
        go.countDown();
        callback.get(60, TimeUnit.SECONDS);
        retry.get(60, TimeUnit.SECONDS);
        pool.shutdown();

        assertEquals(PaymentStatus.COMPLETED, paymentRepository.findById(unknown.paymentId()).orElseThrow().getStatus());
        assertEquals(1, countEntries(unknown.paymentId(), LedgerEntryType.CHARGE), "never charged twice");
        assertEquals(1, countEntries(unknown.paymentId(), LedgerEntryType.FEE_INCOME));
        assertMoney("0.00", walletLedgerService.getHeldBalance(walletId(customer)));
    }

    @Test
    void duplicateCallback_isIgnored() {
        Account customer = newCustomer("1000.00");
        PaymentResponse unknown = payAndTimeout(customer);
        String reference = unknown.paymentReference();

        assertEquals(TxResult.APPLIED, callbackHandler.handle(reference, true, "RCPT-1-" + reference, null));
        assertEquals(TxResult.IGNORED, callbackHandler.handle(reference, true, "RCPT-1-" + reference, null));
        // a contradicting callback after COMPLETED is ignored as well
        assertEquals(TxResult.IGNORED, callbackHandler.handle(reference, false, null, "too late"));

        assertEquals(PaymentStatus.COMPLETED, paymentRepository.findById(unknown.paymentId()).orElseThrow().getStatus());
        assertEquals(1, countEntries(unknown.paymentId(), LedgerEntryType.CHARGE));
        assertEquals(0, countEntries(unknown.paymentId(), LedgerEntryType.RELEASE));
    }
}