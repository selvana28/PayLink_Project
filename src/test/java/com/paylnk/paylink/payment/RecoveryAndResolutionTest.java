package com.paylnk.paylink.payment;

import static org.junit.jupiter.api.Assertions.*;

import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.enums.AccountRole;
import com.paylnk.paylink.domain.enums.LedgerEntryType;
import com.paylnk.paylink.domain.enums.PaymentStatus;
import com.paylnk.paylink.domain.enums.VerificationLevel;
import com.paylnk.paylink.dto.PaymentResponse;
import com.paylnk.paylink.exception.PaylinkException;
import com.paylnk.paylink.service.payment.FailedPaymentRefundService;
import com.paylnk.paylink.service.payment.PaymentCallbackHandler;
import com.paylnk.paylink.service.payment.PaymentResolutionService;
import com.paylnk.paylink.service.payment.TxResult;
import com.paylnk.paylink.service.payment.recovery.PaymentSweeperService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.jdbc.Sql;

import java.time.Instant;

/** Async callbacks, the recovery sweeper, the refund flow and Support's manual resolution. */
@Sql(statements = {
        "DELETE FROM payment_transitions",
        "DELETE FROM refund_requests",
        "DELETE FROM ledger_entries",
        "DELETE FROM payments"
}, executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class RecoveryAndResolutionTest extends PaymentTestBase {

    @Autowired private PaymentSweeperService sweeper;
    @Autowired private PaymentCallbackHandler callbackHandler;
    @Autowired private PaymentResolutionService resolutionService;
    @Autowired private FailedPaymentRefundService refundService;

    @Test
    void asyncAccepted_staysSentToBiller_untilTheCallbackArrives() {
        Account customer = newCustomer("1000.00");
        biller.submitOutcome = FakeBillerGateway.Outcome.ACCEPTED_ASYNC;

        PaymentResponse r = paymentService.pay(request(customer, newKey(), "100.00"));
        assertEquals(PaymentStatus.SENT_TO_BILLER, r.status());
        assertMoney("102.50", walletLedgerService.getHeldBalance(walletId(customer)));

        assertEquals(TxResult.APPLIED, callbackHandler.handle(r.paymentReference(), true, "RCPT-ASYNC-" + r.paymentReference(), null));
        assertEquals(PaymentStatus.COMPLETED, paymentRepository.findById(r.paymentId()).orElseThrow().getStatus());
        assertEquals(1, countEntries(r.paymentId(), LedgerEntryType.CHARGE));
    }

    @Test
    void failureCallback_releasesTheHold() {
        Account customer = newCustomer("1000.00");
        biller.submitOutcome = FakeBillerGateway.Outcome.ACCEPTED_ASYNC;
        PaymentResponse r = paymentService.pay(request(customer, newKey(), "100.00"));

        callbackHandler.handle(r.paymentReference(), false, null, "Biller could not process");

        assertEquals(PaymentStatus.REFUNDED, paymentRepository.findById(r.paymentId()).orElseThrow().getStatus());
        assertMoney("1000.00", walletLedgerService.getAvailableBalance(walletId(customer)));
    }

    @Test
    void sweeper_movesAStaleSentToBiller_toUnknown_andALateCallbackStillCompletesIt() {
        Account customer = newCustomer("1000.00");
        biller.submitOutcome = FakeBillerGateway.Outcome.ACCEPTED_ASYNC;
        PaymentResponse r = paymentService.pay(request(customer, newKey(), "100.00"));
        assertEquals(PaymentStatus.SENT_TO_BILLER, r.status());

        // cutoff in the future = "everything is older than the threshold"
        sweeper.sweep(Instant.now(), Instant.now().plusSeconds(3600));

        assertEquals(PaymentStatus.UNKNOWN, paymentRepository.findById(r.paymentId()).orElseThrow().getStatus());
        assertMoney("102.50", walletLedgerService.getHeldBalance(walletId(customer)));

        assertEquals(TxResult.APPLIED, callbackHandler.handle(r.paymentReference(), true, "RCPT-LATE-" + r.paymentReference(), null));
        assertEquals(PaymentStatus.COMPLETED, paymentRepository.findById(r.paymentId()).orElseThrow().getStatus());
    }

    @Test
    void refundFlow_isIdempotent_andNeverTouchesAnUnknownPayment() {
        Account customer = newCustomer("1000.00");
        biller.submitOutcome = FakeBillerGateway.Outcome.TIMEOUT;
        PaymentResponse unknown = paymentService.pay(request(customer, newKey(), "100.00"));

        // UNKNOWN: no automatic refund, held funds untouched
        assertEquals(TxResult.IGNORED, refundService.refund(unknown.paymentId()));
        assertMoney("102.50", walletLedgerService.getHeldBalance(walletId(customer)));

        biller.submitOutcome = FakeBillerGateway.Outcome.REFUSED;
        PaymentResponse failed = paymentService.pay(request(customer, newKey(), "100.00"));
        assertEquals(PaymentStatus.REFUNDED, failed.status());

        // a duplicate trigger is harmless
        assertEquals(TxResult.IGNORED, refundService.refund(failed.paymentId()));
        // 2 rows = one RELEASE (AVAILABLE + HELD bucket).
        assertEquals(2, countEntries(failed.paymentId(), LedgerEntryType.RELEASE));
    }

    @Test
    void support_resolvesAnUnknownPayment_asFailed_andTheHoldIsReleased() {
        Account customer = newCustomer("1000.00");
        Account support = accountService.registerAccount("Support", "012" + System.nanoTime() % 1_000_000_000L,
                null, "Pass123!", AccountRole.SUPPORT, VerificationLevel.VERIFIED);
        biller.submitOutcome = FakeBillerGateway.Outcome.TIMEOUT;
        PaymentResponse unknown = paymentService.pay(request(customer, newKey(), "100.00"));

        PaymentResponse resolved = resolutionService.resolve(unknown.paymentId(), support.getId(),
                PaymentStatus.FAILED, "Biller confirmed by phone: not processed", null);

        assertEquals(PaymentStatus.REFUNDED, resolved.status());
        assertMoney("1000.00", walletLedgerService.getAvailableBalance(walletId(customer)));
    }

    @Test
    void resolution_isForSupportOnly_andOnlyForUnknownPayments() {
        Account customer = newCustomer("1000.00");
        Account support = accountService.registerAccount("Support", "012" + System.nanoTime() % 1_000_000_000L,
                null, "Pass123!", AccountRole.SUPPORT, VerificationLevel.VERIFIED);
        PaymentResponse completed = paymentService.pay(request(customer, newKey(), "100.00"));

        PaylinkException notSupport = assertThrows(PaylinkException.class, () -> resolutionService.resolve(
                completed.paymentId(), customer.getId(), PaymentStatus.FAILED, "x", null));
        assertEquals("FORBIDDEN", notSupport.getErrorCode());

        PaylinkException notUnknown = assertThrows(PaylinkException.class, () -> resolutionService.resolve(
                completed.paymentId(), support.getId(), PaymentStatus.FAILED, "x", null));
        assertEquals("PAYMENT_NOT_UNKNOWN", notUnknown.getErrorCode());
    }
}