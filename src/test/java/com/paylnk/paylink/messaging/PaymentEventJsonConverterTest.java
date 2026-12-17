package com.paylnk.paylink.messaging;

import com.paylnk.paylink.domain.enums.NotificationChannel;
import com.paylnk.paylink.event.PaymentEvent;
import com.paylnk.paylink.event.PaymentEventType;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.support.converter.MessageConverter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

// Guards the event contract: what the publisher sends must be readable by the listener
class PaymentEventJsonConverterTest {

    private final MessageConverter converter = new NotificationRabbitConfig().paylinkMessageConverter();

    @Test
    void shouldRoundTripPaymentEventAsJson() {
        PaymentEvent original = new PaymentEvent(
                PaymentEventType.PAYMENT_FAILED,
                77L,
                10L,
                20L,
                new BigDecimal("352.50"),
                "EGP",
                List.of(NotificationChannel.SMS, NotificationChannel.PUSH),
                Instant.parse("2026-12-17T10:00:00Z"),
                "Biller refused the payment");

        Message message = converter.toMessage(original, new MessageProperties());
        Object restored = converter.fromMessage(message);

        assertInstanceOf(PaymentEvent.class, restored);
        assertEquals(original, restored);
    }
}
