package com.paylnk.paylink.biller.integration;

import com.paylnk.paylink.biller.integration.api.BillerCallback;
import com.paylnk.paylink.biller.integration.api.BillerNotSupportedException;
import com.paylnk.paylink.biller.integration.api.BillerPaymentRequest;
import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;
import com.paylnk.paylink.biller.integration.api.BillerPaymentStatus;
import com.paylnk.paylink.biller.integration.callback.BillerCallbackController;
import com.paylnk.paylink.biller.integration.callback.BillerCallbackReceivedEvent;
import com.paylnk.paylink.biller.integration.callback.BillerCallbackRecord;
import com.paylnk.paylink.biller.integration.callback.BillerCallbackRepository;
import com.paylnk.paylink.biller.integration.callback.BillerCallbackService;
import com.paylnk.paylink.biller.integration.callback.CallbackOutcome;
import com.paylnk.paylink.biller.integration.electroco.ElectroCoAdapter;
import com.paylnk.paylink.biller.integration.factory.BillerAdapterFactory;
import com.paylnk.paylink.biller.integration.topupnet.TopUpNetAdapter;
import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.enums.ActorType;
import com.paylnk.paylink.exception.PaylinkException;
import com.paylnk.paylink.mockbillers.TopUpNetMockServer;
import com.paylnk.paylink.service.AuditService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Hard case 6 with the REAL TopUpNet adapter (DuplicateCallbackTest uses a fake adapter):
 * real token check, real JSON parsing, controller header handling, conflicting duplicates,
 * and a callback produced by the TopUpNet mock itself.
 */
@Timeout(30)
class TopUpNetCallbackFlowTest {

    private static final String TOKEN = "flow-token";

    private final Map<String, String[]> table = new ConcurrentHashMap<>();
    private final List<Object> published = new CopyOnWriteArrayList<>();
    private final List<String> audit = new CopyOnWriteArrayList<>();
    private final List<String> duplicateDetails = new CopyOnWriteArrayList<>();
    private HttpServer receiver;
    private TopUpNetMockServer mock;

    @AfterEach
    void cleanUp() {
        if (receiver != null) {
            receiver.stop(0);
        }
        if (mock != null) {
            mock.close();
        }
    }

    private BillerCallbackService service() {
        BillerCallbackRepository repo = (BillerCallbackRepository) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{BillerCallbackRepository.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "insertIfFirst":
                            return table.putIfAbsent(args[0] + "|" + args[1], new String[]{(String) args[2]}) == null ? 1 : 0;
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
                duplicateDetails.add(details);
            }
        };
        BillerAdapterFactory factory = new BillerAdapterFactory(List.of(
                new TopUpNetAdapter("http://localhost:1", TOKEN, 500),
                new ElectroCoAdapter("http://localhost:1", 500, "s")));
        return new BillerCallbackService(factory, repo, published::add, recordingAudit);
    }

    private static String body(String reference, String status) {
        return "{\"topup_id\":\"TU-9\",\"reference\":\"" + reference + "\",\"status\":\"" + status + "\"}";
    }

    private static Map<String, String> token() {
        return Map.of("x-callback-token", TOKEN);
    }

    @Test
    void theSameSuccessCallbackTwiceCompletesThePaymentOnceAndLogsTheSecond() {
        BillerCallbackService service = service();

        assertEquals(CallbackOutcome.ACCEPTED, service.process("TOPUPNET", body("PAY-HC6-1", "success"), token()));
        assertEquals(CallbackOutcome.DUPLICATE_IGNORED, service.process("TOPUPNET", body("PAY-HC6-1", "success"), token()));

        assertEquals(1, published.size(), "the payment module must be told exactly once");
        assertEquals(List.of("BILLER_CALLBACK_RECEIVED", "BILLER_CALLBACK_DUPLICATE_IGNORED"), audit);
        assertTrue(duplicateDetails.get(0).contains("\"conflicting\":false"), duplicateDetails.get(0));
    }

    @Test
    void aConflictingSecondCallbackIsIgnoredAndTheFirstResultWins() {
        BillerCallbackService service = service();

        service.process("TOPUPNET", body("PAY-HC6-2", "success"), token());
        CallbackOutcome second = service.process("TOPUPNET", body("PAY-HC6-2", "failed"), token());

        assertEquals(CallbackOutcome.DUPLICATE_IGNORED, second);
        assertEquals(1, published.size());
        BillerCallback told = ((BillerCallbackReceivedEvent) published.get(0)).callback();
        assertEquals(BillerPaymentStatus.CONFIRMED, told.status(), "a late 'failed' must not undo a success");
        assertTrue(duplicateDetails.get(0).contains("\"conflicting\":true"), duplicateDetails.get(0));
        assertTrue(duplicateDetails.get(0).contains("\"duplicateCallbackStatus\":\"REFUSED\""), duplicateDetails.get(0));
    }

    @Test
    void aForgedCallbackIsRejectedAndDoesNotPoisonTheRealOne() {
        BillerCallbackService service = service();

        PaylinkException e = assertThrows(PaylinkException.class, () -> service.process(
                "TOPUPNET", body("PAY-HC6-3", "failed"), Map.of("x-callback-token", "wrong")));
        assertEquals("INVALID_CALLBACK_TOKEN", e.getErrorCode());
        assertTrue(table.isEmpty(), "a rejected callback must not be recorded");
        assertTrue(published.isEmpty());

        assertEquals(CallbackOutcome.ACCEPTED, service.process("TOPUPNET", body("PAY-HC6-3", "success"), token()));
    }

    @Test
    void callbacksForDifferentPaymentsAreEachAcceptedOnce() {
        BillerCallbackService service = service();

        assertEquals(CallbackOutcome.ACCEPTED, service.process("TOPUPNET", body("PAY-HC6-4", "success"), token()));
        assertEquals(CallbackOutcome.ACCEPTED, service.process("TOPUPNET", body("PAY-HC6-5", "success"), token()));
        assertEquals(2, published.size());
    }

    @Test
    void aBillerThatDoesNotSendCallbacksCannotReceiveThem() {
        BillerCallbackService service = service();

        PaylinkException e = assertThrows(PaylinkException.class,
                () -> service.process("ELECTROCO", body("PAY-HC6-6", "success"), token()));
        assertEquals("CALLBACK_NOT_SUPPORTED", e.getErrorCode());
        assertThrows(BillerNotSupportedException.class,
                () -> service.process("NOSUCHBILLER", body("PAY-HC6-6", "success"), token()));
        assertTrue(published.isEmpty());
    }

    @Test
    void theControllerLowerCasesHeadersSoARealHttpTokenHeaderIsAccepted() {
        BillerCallbackController controller = new BillerCallbackController(service());
        Map<String, String> headers = new HashMap<>();
        headers.put("X-Callback-Token", TOKEN); // how a real HTTP client spells it

        assertEquals("ACCEPTED", controller.receive("TOPUPNET", body("PAY-HC6-7", "success"), headers).getBody().get("result"));
        // second delivery, even through a differently-cased URL, is still the same payment
        assertEquals("DUPLICATE_IGNORED",
                controller.receive("topupnet", body("PAY-HC6-7", "success"), headers).getBody().get("result"));
        assertEquals(1, published.size());
    }

    @Test
    void aCallbackSentByTheTopUpNetMockItselfIsAcceptedOnceEvenWhenDeliveredTwice() throws Exception {
        CountDownLatch delivered = new CountDownLatch(1);
        AtomicReference<String> rawBody = new AtomicReference<>();
        Map<String, String> receivedHeaders = new ConcurrentHashMap<>();
        receiver = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        receiver.createContext("/cb", exchange -> {
            rawBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.getRequestHeaders().forEach((k, v) -> receivedHeaders.put(k.toLowerCase(), v.get(0)));
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
            delivered.countDown();
        });
        receiver.start();

        mock = new TopUpNetMockServer(0, TOKEN).start();
        mock.behavior().sendCallback = true;
        mock.behavior().callbackDelayMs = 50;
        TopUpNetAdapter adapter = new TopUpNetAdapter(mock.baseUrl(), TOKEN, 5_000);

        BillerPaymentResult submitted = adapter.submitPayment(new BillerPaymentRequest("PAY-HC6-8", "01012345678",
                new BigDecimal("50.00"), "http://localhost:" + receiver.getAddress().getPort() + "/cb"));
        assertEquals(BillerPaymentStatus.PENDING, submitted.status());
        assertTrue(delivered.await(5, TimeUnit.SECONDS), "TopUpNet mock never called the callback URL");
        assertNotNull(rawBody.get());

        BillerCallbackService service = service();
        assertEquals(CallbackOutcome.ACCEPTED, service.process("TOPUPNET", rawBody.get(), receivedHeaders));
        assertEquals(CallbackOutcome.DUPLICATE_IGNORED, service.process("TOPUPNET", rawBody.get(), receivedHeaders));

        BillerCallback told = ((BillerCallbackReceivedEvent) published.get(0)).callback();
        assertEquals("PAY-HC6-8", told.paymentReference());
        assertEquals(BillerPaymentStatus.CONFIRMED, told.status());
        assertEquals(1, published.size());
    }
}
