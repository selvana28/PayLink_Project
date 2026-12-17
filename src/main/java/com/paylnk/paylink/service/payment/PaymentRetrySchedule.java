package com.paylnk.paylink.service.payment;

import java.time.Duration;
import java.time.Instant;

/** Retry timing for UNKNOWN payments: 1 min after UNKNOWN, then 5 min, then 15 min (diagram 04). */
public final class PaymentRetrySchedule {

    public static final int MAX_RETRIES = 3;
    public static final Duration FIRST_RETRY_DELAY = Duration.ofMinutes(1);

    private PaymentRetrySchedule() {
    }

    /** When the next retry is due after retry number {@code retriesDone} has just failed; null = no more retries. */
    public static Instant nextRetryAfter(int retriesDone, Instant now) {
        return switch (retriesDone) {
            case 1 -> now.plus(Duration.ofMinutes(5));
            case 2 -> now.plus(Duration.ofMinutes(15));
            default -> null;
        };
    }
}
