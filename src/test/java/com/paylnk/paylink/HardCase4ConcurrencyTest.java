package com.paylnk.paylink;

import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.entity.Wallet;
import com.paylnk.paylink.domain.enums.AccountRole;
import com.paylnk.paylink.domain.enums.VerificationLevel;
import com.paylnk.paylink.exception.InsufficientFundsException;
import com.paylnk.paylink.service.AccountService;
import com.paylnk.paylink.service.WalletLedgerService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
class HardCase4ConcurrencyTest {

    @Autowired
    private AccountService accountService;

    @Autowired
    private WalletLedgerService walletLedgerService;

    @Test
    void concurrentHolds_shouldSerializeViaRowLock_andPreventOverdraft() throws InterruptedException {
        // 1. Register a customer and top-up wallet with 100.00 EGP
        String uniquePhone = "015" + System.nanoTime() % 100000000L;
        Account customer = accountService.registerAccount(
                "Concurrency Test User",
                uniquePhone,
                null,
                "Pass123!",
                AccountRole.CUSTOMER,
                VerificationLevel.BASIC
        );
        Wallet wallet = walletLedgerService.getWalletByAccountId(customer.getId());
        walletLedgerService.topUp(
                wallet.getId(),
                new BigDecimal("100.00"),
                "INIT-" + UUID.randomUUID(),
                "REF-INIT-" + UUID.randomUUID()
        );

        // 2. Fire 2 simultaneous HOLD requests of 80.00 EGP each
        int threadCount = 2;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);

        List<String> results = Collections.synchronizedList(new ArrayList<>());

        for (int i = 1; i <= threadCount; i++) {
            final int attempt = i;
            executor.submit(() -> {
                readyLatch.countDown();
                try {
                    startLatch.await();
                    walletLedgerService.placeHold(
                            wallet.getId(),
                            (long) attempt,
                            new BigDecimal("80.00"),
                            "PAY-CONCURRENT-" + UUID.randomUUID()
                    );
                    results.add("SUCCESS");
                } catch (InsufficientFundsException e) {
                    results.add("INSUFFICIENT_FUNDS");
                } catch (Exception e) {
                    results.add("ERROR: " + e.getMessage());
                }
            });
        }

        readyLatch.await();
        startLatch.countDown(); // Release both threads at the exact same instant
        executor.shutdown();
        while (!executor.isTerminated()) {
            Thread.sleep(50);
        }

        // 3. Assert: Exactly 1 succeeds, 1 fails with INSUFFICIENT_FUNDS, Available = 20.00, Held = 80.00
        long successCount = results.stream().filter("SUCCESS"::equals).count();
        long rejectedCount = results.stream().filter("INSUFFICIENT_FUNDS"::equals).count();

        assertEquals(1, successCount, "Exactly one concurrent hold must succeed");
        assertEquals(1, rejectedCount, "The second concurrent hold must be rejected");
        assertEquals(0, new BigDecimal("20.00").compareTo(walletLedgerService.getAvailableBalance(wallet.getId())));
        assertEquals(0, new BigDecimal("80.00").compareTo(walletLedgerService.getHeldBalance(wallet.getId())));
    }
}