package com.paylnk.paylink.payment;

import static com.paylnk.paylink.domain.enums.PaymentStatus.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.paylnk.paylink.domain.enums.PaymentStatus;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Pure unit test (no Spring, no database): the state machine must match diagram 06 exactly. */
class PaymentStatusTest {

    @Test
    void allowsExactlyTheTransitionsInTheStateDiagram() {
        Map<PaymentStatus, Set<PaymentStatus>> expected = Map.of(
                INITIATED, Set.of(REJECTED, FUNDS_HELD),
                FUNDS_HELD, Set.of(SENT_TO_BILLER),
                SENT_TO_BILLER, Set.of(COMPLETED, FAILED, UNKNOWN),
                UNKNOWN, Set.of(COMPLETED, FAILED),
                FAILED, Set.of(REFUNDED));

        // All 8 x 8 pairs: a forgotten or an extra transition fails this test.
        for (PaymentStatus from : values()) {
            for (PaymentStatus to : values()) {
                boolean allowed = expected.getOrDefault(from, Set.of()).contains(to);
                assertEquals(allowed, from.canTransitionTo(to), from + " -> " + to);
            }
        }
    }

    @Test
    void finalStatesAllowNothing() {
        for (PaymentStatus finalState : new PaymentStatus[]{COMPLETED, REJECTED, REFUNDED}) {
            for (PaymentStatus to : values()) {
                assertEquals(false, finalState.canTransitionTo(to), finalState + " is final");
            }
        }
    }
}
