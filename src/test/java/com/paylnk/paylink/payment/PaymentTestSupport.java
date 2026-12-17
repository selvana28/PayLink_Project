package com.paylnk.paylink.payment;

import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.entity.LedgerEntry;
import com.paylnk.paylink.domain.enums.AccountRole;
import com.paylnk.paylink.domain.enums.LedgerEntryType;
import com.paylnk.paylink.domain.enums.VerificationLevel;
import com.paylnk.paylink.dto.PayRequest;
import com.paylnk.paylink.repository.LedgerEntryRepository;
import com.paylnk.paylink.repository.PaymentRepository;
import com.paylnk.paylink.repository.PaymentTransitionRepository;
import com.paylnk.paylink.service.AccountService;
import com.paylnk.paylink.service.WalletLedgerService;
import com.paylnk.paylink.service.payment.PaymentService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Same style as HardCase4ConcurrencyTest: real Spring context, real PostgreSQL, real biller catalog and fee
 * engine (service 1 = the seeded ElectroCo electricity service: fee 2.50, agent commission 40 %).
 * The recovery scheduler is pushed far into the future so only the tests trigger the jobs.
 */
@SpringBootTest(properties = "paylink.recovery.initial-delay-ms=3600000")
abstract class PaymentTestSupport {

    private static final AtomicLong PHONE_SEQ = new AtomicLong(System.nanoTime() % 1_000_000_000L);

    @Autowired protected AccountService accountService;
    @Autowired protected WalletLedgerService walletLedgerService;
    @Autowired protected PaymentService paymentService;
    @Autowired protected PaymentRepository paymentRepository;
    @Autowired protected PaymentTransitionRepository transitionRepository;
    @Autowired protected LedgerEntryRepository ledgerEntryRepository;

    protected Account newCustomer(String balance) {
        Account customer = accountService.registerAccount("Test Customer", "010" + PHONE_SEQ.incrementAndGet(),
                null, "Pass123!", AccountRole.CUSTOMER, VerificationLevel.VERIFIED);
        if (new BigDecimal(balance).signum() > 0) {
            walletLedgerService.topUp(walletId(customer), new BigDecimal(balance),
                    "INIT-" + UUID.randomUUID(), "REF-INIT-" + UUID.randomUUID());
        }
        return customer;
    }

    protected Account newAgent() {
        return accountService.registerAccount("Test Agent", "011" + PHONE_SEQ.incrementAndGet(),
                null, "Pass123!", AccountRole.AGENT, VerificationLevel.VERIFIED);
    }

    protected Long walletId(Account account) {
        return walletLedgerService.getWalletByAccountId(account.getId()).getId();
    }

    protected PayRequest request(Account payer, String idempotencyKey, String amount) {
        return new PayRequest(1L, "0100000001", new BigDecimal(amount), idempotencyKey, payer.getId(), null, null);
    }

    protected PayRequest requestByAgent(Account payer, Account agent, String idempotencyKey, String amount) {
        return new PayRequest(1L, "0100000001", new BigDecimal(amount), idempotencyKey, payer.getId(),
                agent.getId(), null);
    }

    protected String newKey() {
        return "KEY-" + UUID.randomUUID();
    }

    protected long countEntries(Long paymentId, LedgerEntryType type) {
        return ledgerEntryRepository.findByPaymentIdOrderByIdAsc(paymentId).stream()
                .filter((LedgerEntry e) -> e.getEntryType() == type).count();
    }

    protected void assertMoney(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }
}
