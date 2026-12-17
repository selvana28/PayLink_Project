package com.paylnk.paylink.event;

// Domain event types emitted from payment and refund flows
public enum PaymentEventType {
    PAYMENT_COMPLETED,
    PAYMENT_FAILED,
    REFUND_COMPLETED
}