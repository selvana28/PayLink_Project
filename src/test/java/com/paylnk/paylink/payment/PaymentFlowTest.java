package com.paylnk.paylink.payment;

import static org.junit.jupiter.api.Assertions.*;

import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.enums.LedgerEntryType;
import com.paylnk.paylink.domain.enums.PaymentStatus;
import com.paylnk.paylink.dto.PaymentResponse;
import com.paylnk.paylink.exception.PaylinkException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** The main payment flow, end to end, one scenario per test. Service 1 is the seeded ElectroCo electricity service: fee 2.50 EGP, agent commission 40 % = 1.00. */
class PaymentFlowTest extends PaymentTestBase {

    @Test
    void happyPath_completesTheHold_andRecordsEveryTransition() {
        Account customer = newCustomer("1000.00");

        PaymentResponse r = paymentService.pay(request(customer, newKey(), "100.00"));

        assertEquals(PaymentStatus.COMPLETED, r.status());
        assertNotNull(r.receiptReference());
        assertMoney("102.50", r.totalAmount());
        assertMoney("897.50", walletLedgerService.getAvailableBalance(walletId(customer)));
        assertMoney("0.00", walletLedgerService.getHeldBalance(walletId(customer)));
        assertEquals(1, countEntries(r.paymentId(), LedgerEntryType.CHARGE));
        assertEquals(1, countEntries(r.paymentId(), LedgerEntryType.FEE_INCOME));
        // null->INITIATED, ->FUNDS_HELD, ->SENT_TO_BILLER, ->COMPLETED
        assertEquals(4, transitionRepository.findByPaymentIdOrderByIdAsc(r.paymentId()).size());
    }

    @Test
    void insufficientFunds_isRejected_andNothingIsHeld() {
        Account customer = newCustomer("50.00");

        PaymentResponse r = paymentService.pay(request(customer, newKey(), "100.00"));

        assertEquals(PaymentStatus.REJECTED, r.status());
        assertTrue(r.failureReason().startsWith("INSUFFICIENT_FUNDS"), r.failureReason());
        assertEquals(0, ledgerEntryRepository.findByPaymentIdOrderByIdAsc(r.paymentId()).size());
        assertMoney("50.00", walletLedgerService.getAvailableBalance(walletId(customer)));
        assertEquals(0, biller.submitCalls.get(), "the biller must not be contacted for a rejected payment");
    }

    @Test
    void billerRefuses_failsThenReleasesTheHold() {
        Account customer = newCustomer("1000.00");
        biller.submitOutcome = FakeBillerGateway.Outcome.REFUSED;

        PaymentResponse r = paymentService.pay(request(customer, newKey(), "100.00"));

        assertEquals(PaymentStatus.REFUNDED, r.status());
        assertMoney("1000.00", walletLedgerService.getAvailableBalance(walletId(customer)));
        assertMoney("0.00", walletLedgerService.getHeldBalance(walletId(customer)));
        assertEquals(2, countEntries(r.paymentId(), LedgerEntryType.RELEASE));
        assertEquals(0, countEntries(r.paymentId(), LedgerEntryType.CHARGE));
    }

    @Test
    void billerTimeout_becomesUnknown_andFundsStayHeld() {
        Account customer = newCustomer("1000.00");
        biller.submitOutcome = FakeBillerGateway.Outcome.TIMEOUT;

        PaymentResponse r = paymentService.pay(request(customer, newKey(), "100.00"));

        assertEquals(PaymentStatus.UNKNOWN, r.status());
        assertMoney("102.50", walletLedgerService.getHeldBalance(walletId(customer)));
        assertEquals(0, countEntries(r.paymentId(), LedgerEntryType.CHARGE));
        assertEquals(0, countEntries(r.paymentId(), LedgerEntryType.RELEASE));
        var stored = paymentRepository.findById(r.paymentId()).orElseThrow();
        assertEquals(0, stored.getRetryCount());
        assertNotNull(stored.getNextRetryAt());
    }

    @Test
    void ambiguousReply_isNeverGuessedAsFailed() {
        Account customer = newCustomer("1000.00");
        biller.submitOutcome = FakeBillerGateway.Outcome.AMBIGUOUS;

        PaymentResponse r = paymentService.pay(request(customer, newKey(), "100.00"));

        assertEquals(PaymentStatus.UNKNOWN, r.status());
        assertMoney("102.50", walletLedgerService.getHeldBalance(walletId(customer)));
    }

    @Test
    void sameKeySamePayload_returnsTheOriginal_withoutASecondCharge() {
        Account customer = newCustomer("1000.00");
        String key = newKey();

        PaymentResponse first = paymentService.pay(request(customer, key, "100.00"));
        PaymentResponse second = paymentService.pay(request(customer, key, "100.00"));

        assertEquals(first.paymentId(), second.paymentId());
        assertEquals(1, biller.submitCalls.get());
        assertMoney("897.50", walletLedgerService.getAvailableBalance(walletId(customer)));
    }

    @Test
    void sameKeyDifferentPayload_isA409Conflict() {
        Account customer = newCustomer("1000.00");
        String key = newKey();
        paymentService.pay(request(customer, key, "100.00"));

        PaylinkException e = assertThrows(PaylinkException.class,
                () -> paymentService.pay(request(customer, key, "200.00")));

        assertEquals(HttpStatus.CONFLICT, e.getStatus());
        assertEquals("IDEMPOTENCY_PAYLOAD_MISMATCH", e.getErrorCode());
    }

    @Test
    void agentPaysForCustomer_customerIsDebited_agentEarnsTheCommission() {
        Account customer = newCustomer("1000.00");
        Account agent = newAgent();

        PaymentResponse r = paymentService.pay(requestByAgent(customer, agent, newKey(), "100.00"));

        assertEquals(PaymentStatus.COMPLETED, r.status());
        assertMoney("897.50", walletLedgerService.getAvailableBalance(walletId(customer)));
        assertMoney("1.00", walletLedgerService.getAvailableBalance(walletId(agent)));
    }

    @Test
    void sixthAttemptInOneMinute_isRejected_andTheAccountGetsAVelocityBlock() {
        Account customer = newCustomer("1000.00");

        for (int i = 1; i <= 5; i++) {
            assertEquals(PaymentStatus.COMPLETED, paymentService.pay(request(customer, newKey(), "5.00")).status());
        }
        PaymentResponse sixth = paymentService.pay(request(customer, newKey(), "5.00"));

        assertEquals(PaymentStatus.REJECTED, sixth.status());
        assertTrue(sixth.failureReason().startsWith("VELOCITY_LIMIT_EXCEEDED"), sixth.failureReason());
        // The block written inside the fraud rule is rolled back with TX2; TX3 must recreate it.
        assertTrue(accountService.isAccountBlocked(customer.getId()));
    }

    @Test
    void invalidRequests_createNoPayment() {
        Account customer = newCustomer("1000.00");

        PaylinkException tooSmall = assertThrows(PaylinkException.class,
                () -> paymentService.pay(request(customer, newKey(), "1.00")));
        assertEquals("INVALID_AMOUNT", tooSmall.getErrorCode());

        PaylinkException threeDecimals = assertThrows(PaylinkException.class,
                () -> paymentService.pay(request(customer, newKey(), "10.001")));
        assertEquals("INVALID_AMOUNT", threeDecimals.getErrorCode());
    }
}
