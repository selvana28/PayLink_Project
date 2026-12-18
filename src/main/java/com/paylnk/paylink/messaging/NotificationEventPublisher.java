package com.paylnk.paylink.messaging;

import com.paylnk.paylink.event.PaymentEvent;

// Abstraction for publishing payment and refund events
public interface NotificationEventPublisher {

    void publishPaymentEvent(PaymentEvent event);
}