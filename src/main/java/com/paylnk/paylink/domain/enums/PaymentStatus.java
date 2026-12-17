package com.paylnk.paylink.domain.enums;

/**
 * Payment lifecycle (diagram 06).
 * COMPLETED, REJECTED and REFUNDED are final states.
 */
public enum PaymentStatus {
    INITIATED, REJECTED, FUNDS_HELD, SENT_TO_BILLER, COMPLETED, FAILED, UNKNOWN, REFUNDED;

    /** The 9 legal transitions of diagram 06. The switch has no default on purpose:
     *  adding a status forces a compile error until its transitions are decided. */
    public boolean canTransitionTo(PaymentStatus to) {
        return switch (this) {
            case INITIATED -> to == REJECTED || to == FUNDS_HELD;
            case FUNDS_HELD -> to == SENT_TO_BILLER;
            case SENT_TO_BILLER -> to == COMPLETED || to == FAILED || to == UNKNOWN;
            case UNKNOWN -> to == COMPLETED || to == FAILED;
            case FAILED -> to == REFUNDED;
            case REJECTED, COMPLETED, REFUNDED -> false;
        };
    }
}
