package com.paylnk.paylink.payment;

import static org.junit.jupiter.api.Assertions.*;

import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.enums.LedgerEntryType;
import com.paylnk.paylink.domain.enums.PaymentStatus;
import com.paylnk.paylink.dto.PaymentResponse;
import com.paylnk.paylink.exception.PaylinkException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.jdbc.Sql;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.*;

/**
 * Hard Case 1: duplicate payment requests.
 * UNIQUE(customer_wallet_id, idempotency_key) decides who creates the payment; everyone else gets the
 * stored original result. Exactly one payment, one HOLD, one CHARGE, one call to the biller.
 */
@Sql(statements = {
        "DELETE FROM payment_transitions",
        "DELETE FROM refund_requests",
        "DELETE FROM ledger_entries",
        "DELETE FROM payments"
}, executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class HardCase1DuplicateRequestsTest extends PaymentTestBase {

    private static final int THREADS = 6;

    @Test
    void identicalRequestsInParallel_createExactlyOnePayment() throws Exception {
        Account customer = newCustomer("1000.00");
        String key = newKey();

        List<Object> outcomes = runInParallel(THREADS, i -> paymentService.pay(request(customer, key, "100.00")));

        List<Long> ids = new ArrayList<>();
        for (Object o : outcomes) {
            assertTrue(o instanceof PaymentResponse, "unexpected result: " + o);
            ids.add(((PaymentResponse) o).paymentId());
        }
        assertEquals(1, ids.stream().distinct().count(), "every caller must get the same payment");

        Long paymentId = ids.get(0);
        assertEquals(PaymentStatus.COMPLETED, paymentRepository.findById(paymentId).orElseThrow().getStatus());
        assertEquals(1, biller.submitCalls.get(), "the biller must be contacted exactly once");
        assertEquals(2, countEntries(paymentId, LedgerEntryType.HOLD), "one HOLD = AVAILABLE row + HELD row");
        assertEquals(1, countEntries(paymentId, LedgerEntryType.CHARGE));
        assertMoney("897.50", walletLedgerService.getAvailableBalance(walletId(customer)));
        assertMoney("0.00", walletLedgerService.getHeldBalance(walletId(customer)));
    }

    @Test
    void sameKeyWithDifferentPayloadsInParallel_oneWins_theOtherGets409() throws Exception {
        Account customer = newCustomer("1000.00");
        String key = newKey();

        List<Object> outcomes = runInParallel(2, i ->
                paymentService.pay(request(customer, key, i == 0 ? "100.00" : "200.00")));

        long responses = outcomes.stream().filter(o -> o instanceof PaymentResponse).count();
        long conflicts = outcomes.stream()
                .filter(o -> o instanceof PaylinkException e && e.getStatus() == HttpStatus.CONFLICT).count();
        assertEquals(1, responses);
        assertEquals(1, conflicts);
        assertEquals(1, biller.submitCalls.get());
    }

    // ------------------------------------------------------------------------------------------

    interface Call {
        Object run(int index) throws Exception;
    }

    /** Starts all calls at the same instant and collects either the result or the thrown exception. */
    private List<Object> runInParallel(int threads, Call call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Object> outcomes = Collections.synchronizedList(new ArrayList<>());
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            final int index = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    go.await();
                    outcomes.add(call.run(index));
                } catch (Exception e) {
                    outcomes.add(e);
                }
            }));
        }
        ready.await();
        go.countDown();
        for (Future<?> f : futures) {
            f.get(60, TimeUnit.SECONDS);
        }
        pool.shutdown();
        return outcomes;
    }
}