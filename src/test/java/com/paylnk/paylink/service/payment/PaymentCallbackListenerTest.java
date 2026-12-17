package com.paylnk.paylink.service.payment;

import com.paylnk.paylink.biller.integration.api.BillerCallback;
import com.paylnk.paylink.biller.integration.api.BillerPaymentStatus;
import com.paylnk.paylink.biller.integration.callback.BillerCallbackReceivedEvent;
import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.enums.ActorType;
import com.paylnk.paylink.service.AuditService;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How a recorded biller callback is translated for the payment flow. No Spring, no database. */
class PaymentCallbackListenerTest {

    private final List<Object[]> handled = new ArrayList<>();
    private final List<String> audited = new ArrayList<>();
    private RuntimeException handlerThrows;

    private final PaymentCallbackHandler handler = new PaymentCallbackHandler(null, null, null) {
        @Override
        public TxResult handle(String ref, boolean success, String receipt, String reason) {
            handled.add(new Object[]{ref, success, receipt, reason});
            if (handlerThrows != null) throw handlerThrows;
            return TxResult.APPLIED;
        }
    };

    private final AuditService audit = new AuditService(null) {
        @Override
        public void logIndependent(Account actor, ActorType type, String action, String entityType,
                                   String entityId, String reason, String detailsJson) {
            audited.add(action + "|" + entityId);
        }
    };

    private final PaymentCallbackListener listener = new PaymentCallbackListener(handler, audit);

    private static BillerCallbackReceivedEvent event(BillerPaymentStatus status, String txId, String reason) {
        return new BillerCallbackReceivedEvent(
                new BillerCallback("TOPUPNET", "PAY-9", status, txId, reason, "{}"));
    }

    @Test
    void success_completesThePaymentWithAPrefixedReceipt() {
        listener.onBillerCallback(event(BillerPaymentStatus.CONFIRMED, "TU-9001", null));
        assertEquals(1, handled.size());
        assertEquals("PAY-9", handled.get(0)[0]);
        assertEquals(true, handled.get(0)[1]);
        assertEquals("TOPUPNET:TU-9001", handled.get(0)[2]);
    }

    @Test
    void success_withoutBillerTransactionId_stillCompletes() {
        listener.onBillerCallback(event(BillerPaymentStatus.CONFIRMED, null, null));
        assertEquals("TOPUPNET:PAY-9", handled.get(0)[2]);
    }

    @Test
    void failure_failsThePaymentWithTheBillersReason() {
        listener.onBillerCallback(event(BillerPaymentStatus.REFUSED, null, "Operator rejected the top-up"));
        assertEquals(false, handled.get(0)[1]);
        assertEquals("Operator rejected the top-up", handled.get(0)[3]);
    }

    @Test
    void statusesThatCannotSettleAPayment_areIgnored() {
        listener.onBillerCallback(event(BillerPaymentStatus.PENDING, "TU-1", null));
        assertTrue(handled.isEmpty());
    }

    @Test
    void aFailureWhileApplying_neverReachesTheBiller_butIsAudited() {
        handlerThrows = new IllegalStateException("db down");
        assertDoesNotThrow(() -> listener.onBillerCallback(event(BillerPaymentStatus.CONFIRMED, "TU-1", null)));
        assertEquals(List.of("BILLER_CALLBACK_NOT_APPLIED|PAY-9"), audited);
    }
}
