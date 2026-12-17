package com.paylnk.paylink.biller.integration;

import com.paylnk.paylink.biller.integration.api.BillerAdapter;
import com.paylnk.paylink.biller.integration.api.BillerCallback;
import com.paylnk.paylink.biller.integration.api.BillerInquiryRequest;
import com.paylnk.paylink.biller.integration.api.BillerInquiryResult;
import com.paylnk.paylink.biller.integration.api.BillerPaymentRequest;
import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;
import com.paylnk.paylink.biller.integration.api.BillerPaymentStatus;
import com.paylnk.paylink.biller.integration.callback.BillerCallbackReceivedEvent;
import com.paylnk.paylink.biller.integration.callback.BillerCallbackRecord;
import com.paylnk.paylink.biller.integration.callback.BillerCallbackRepository;
import com.paylnk.paylink.biller.integration.callback.BillerCallbackService;
import com.paylnk.paylink.biller.integration.callback.CallbackOutcome;
import com.paylnk.paylink.biller.integration.factory.BillerAdapterFactory;
import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.enums.ActorType;
import com.paylnk.paylink.service.AuditService;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Hard case 6: the biller sends the same "success" callback twice (or ten times at once).
 * The payment must complete once; every later callback is ignored and logged.
 */
class DuplicateCallbackTest {

    private final Map<String, String[]> table = new ConcurrentHashMap<>();
    private final List<Object> published = new CopyOnWriteArrayList<>();
    private final List<String> audit = new CopyOnWriteArrayList<>();

    private BillerCallbackService service() {
        BillerCallbackRepository repo = (BillerCallbackRepository) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{BillerCallbackRepository.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "insertIfFirst": {
                            String key = args[0] + "|" + args[1];
                            // putIfAbsent is atomic, like the unique index
                            return table.putIfAbsent(key, new String[]{(String) args[2]}) == null ? 1 : 0;
                        }
                        case "findByBillerCodeAndPaymentReference": {
                            String[] row = table.get(args[0] + "|" + args[1]);
                            if (row == null) {
                                return Optional.empty();
                            }
                            BillerCallbackRecord record = new BillerCallbackRecord();
                            Field status = BillerCallbackRecord.class.getDeclaredField("status");
                            status.setAccessible(true);
                            status.set(record, row[0]);
                            return Optional.of(record);
                        }
                        default:
                            throw new UnsupportedOperationException(method.getName());
                    }
                });

        AuditService recordingAudit = new AuditService(null) {
            @Override
            public void log(Account a, ActorType t, String action, String et, String id, String reason,
                            String o, String n, String details) {
                audit.add(action);
            }

            @Override
            public void logIndependent(Account a, ActorType t, String action, String et, String id,
                                       String reason, String details) {
                audit.add(action);
            }
        };
        BillerAdapterFactory factory = new BillerAdapterFactory(List.of(new CallbackAdapter()));
        return new BillerCallbackService(factory, repo, published::add, recordingAudit);
    }

    @Test
    void theSecondIdenticalCallbackIsIgnoredAndLogged() {
        BillerCallbackService service = service();

        CallbackOutcome first = service.process("TOPUPNET", "{}", Map.of());
        CallbackOutcome second = service.process("TOPUPNET", "{}", Map.of());

        assertEquals(CallbackOutcome.ACCEPTED, first);
        assertEquals(CallbackOutcome.DUPLICATE_IGNORED, second);
        assertEquals(1, published.stream().filter(e -> e instanceof BillerCallbackReceivedEvent).count(),
                "the payment module must be told exactly once");
        assertEquals(List.of("BILLER_CALLBACK_RECEIVED", "BILLER_CALLBACK_DUPLICATE_IGNORED"), audit);
    }

    @Test
    void tenCallbacksAtTheSameInstantStillCompleteThePaymentOnce() throws Exception {
        BillerCallbackService service = service();
        int copies = 10;
        ExecutorService pool = Executors.newFixedThreadPool(copies);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<CallbackOutcome>> results = new ArrayList<>();
        for (int i = 0; i < copies; i++) {
            results.add(pool.submit(() -> {
                go.await();
                return service.process("TOPUPNET", "{}", Map.of());
            }));
        }
        go.countDown();
        int accepted = 0;
        int ignored = 0;
        for (Future<CallbackOutcome> f : results) {
            if (f.get() == CallbackOutcome.ACCEPTED) {
                accepted++;
            } else {
                ignored++;
            }
        }
        pool.shutdown();

        assertEquals(1, accepted);
        assertEquals(copies - 1, ignored);
        assertEquals(1, published.size());
    }

    @Test
    void aCallbackForAnotherPaymentIsNotMistakenForADuplicate() {
        BillerCallbackService service = service();
        service.process("TOPUPNET", "{}", Map.of());
        // different reference -> a different adapter instance answer
        BillerCallbackService other = new BillerCallbackService(
                new BillerAdapterFactory(List.of(new CallbackAdapter("PAY-2"))), repoShare(), published::add, auditStub());
        assertEquals(CallbackOutcome.ACCEPTED, other.process("TOPUPNET", "{}", Map.of()));
        assertEquals(2, published.size());
    }

    // The third test reuses the same fake table through a second service instance.
    private BillerCallbackRepository repoShare() {
        return (BillerCallbackRepository) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{BillerCallbackRepository.class}, (p, m, a) ->
                        m.getName().equals("insertIfFirst")
                                ? (table.putIfAbsent(a[0] + "|" + a[1], new String[]{(String) a[2]}) == null ? 1 : 0)
                                : Optional.empty());
    }

    private AuditService auditStub() {
        return new AuditService(null) {
            @Override
            public void log(Account a, ActorType t, String action, String et, String id, String reason,
                            String o, String n, String details) {
                audit.add(action);
            }
        };
    }

    private static final class CallbackAdapter implements BillerAdapter {
        private final String reference;

        CallbackAdapter() {
            this("PAY-1");
        }

        CallbackAdapter(String reference) {
            this.reference = reference;
        }

        public String billerCode() {
            return "TOPUPNET";
        }

        public BillerInquiryResult inquire(BillerInquiryRequest r) {
            throw new UnsupportedOperationException();
        }

        public BillerPaymentResult submitPayment(BillerPaymentRequest r) {
            throw new UnsupportedOperationException();
        }

        public BillerPaymentResult queryStatus(String ref) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean supportsCallbacks() {
            return true;
        }

        @Override
        public BillerCallback parseCallback(String rawBody, Map<String, String> headers) {
            return new BillerCallback("TOPUPNET", reference, BillerPaymentStatus.CONFIRMED, "TN-1", null, rawBody);
        }
    }
}