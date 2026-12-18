package com.paylnk.paylink.listener;

import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.entity.Payment;
import com.paylnk.paylink.domain.entity.Wallet;
import com.paylnk.paylink.event.PaymentEvent;
import com.paylnk.paylink.event.PaymentEventType;
import com.paylnk.paylink.messaging.NotificationEventPublisher;
import com.paylnk.paylink.repository.PaymentRepository;
import com.paylnk.paylink.repository.WalletRepository;
import com.paylnk.paylink.service.payment.event.PaymentCompletedEvent;
import com.paylnk.paylink.service.payment.event.PaymentFailedEvent;
import com.paylnk.paylink.service.payment.event.PaymentRefundedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentDomainEventBridgeListenerTest {

    @Mock
    private NotificationEventPublisher notificationEventPublisher;

    @Mock
    private WalletRepository walletRepository;

    @Mock
    private PaymentRepository paymentRepository;

    @InjectMocks
    private PaymentDomainEventBridgeListener bridgeListener;

    private Wallet walletForAccount(Long accountId) {
        Account account = new Account();
        account.setId(accountId);
        Wallet wallet = new Wallet();
        wallet.setAccount(account);
        wallet.setCurrency("EGP");
        return wallet;
    }

    private Payment payment(Long agentAccountId, BigDecimal totalAmount) {
        Instant now = Instant.now();
        return Payment.initiate(
                "PAY-TEST", "KEY-1", "HASH-1", now.plusSeconds(3600),
                10L, agentAccountId, 1L, "0100000001",
                new BigDecimal("100.00"), new BigDecimal("2.50"), BigDecimal.ZERO, totalAmount, now);
    }

    @Test
    void shouldForwardPaymentCompletedEventToPublisher() {
        when(walletRepository.findById(10L)).thenReturn(Optional.of(walletForAccount(20L)));
        when(paymentRepository.findById(100L)).thenReturn(Optional.of(payment(88L, new BigDecimal("102.50"))));

        bridgeListener.onPaymentCompleted(new PaymentCompletedEvent(
                100L, "PAY-100", 10L, new BigDecimal("102.50"), "REC-100"));

        ArgumentCaptor<PaymentEvent> captor = ArgumentCaptor.forClass(PaymentEvent.class);
        verify(notificationEventPublisher).publishPaymentEvent(captor.capture());
        PaymentEvent published = captor.getValue();
        assertEquals(PaymentEventType.PAYMENT_COMPLETED, published.eventType());
        assertEquals(100L, published.paymentId());
        assertEquals(20L, published.accountId());
        assertEquals(88L, published.agentAccountId());
        assertEquals(new BigDecimal("102.50"), published.totalAmount());
        assertEquals("EGP", published.currency());
    }

    @Test
    void shouldForwardPaymentFailedAndRefundedEventsWithReason() {
        when(walletRepository.findById(11L)).thenReturn(Optional.of(walletForAccount(21L)));
        when(paymentRepository.findById(101L)).thenReturn(Optional.of(payment(null, new BigDecimal("52.50"))));

        bridgeListener.onPaymentFailed(new PaymentFailedEvent(101L, "PAY-101", 11L, "AquaCo refused"));
        bridgeListener.onPaymentRefunded(new PaymentRefundedEvent(101L, "PAY-101", 11L,
                new BigDecimal("52.50"), "AquaCo refused"));

        ArgumentCaptor<PaymentEvent> captor = ArgumentCaptor.forClass(PaymentEvent.class);
        verify(notificationEventPublisher, times(2)).publishPaymentEvent(captor.capture());
        assertEquals(PaymentEventType.PAYMENT_FAILED, captor.getAllValues().get(0).eventType());
        assertEquals("AquaCo refused", captor.getAllValues().get(0).failureReason());
        assertEquals(PaymentEventType.REFUND_COMPLETED, captor.getAllValues().get(1).eventType());
        assertEquals(new BigDecimal("52.50"), captor.getAllValues().get(1).totalAmount());
    }

    @Test
    void shouldSwallowRabbitFailureSoPaymentCompletionIsNeverBlocked() {
        when(walletRepository.findById(10L)).thenReturn(Optional.of(walletForAccount(20L)));
        when(paymentRepository.findById(100L)).thenReturn(Optional.empty());
        doThrow(new RuntimeException("RabbitMQ down"))
                .when(notificationEventPublisher).publishPaymentEvent(any(PaymentEvent.class));

        assertDoesNotThrow(() -> bridgeListener.onPaymentCompleted(new PaymentCompletedEvent(
                100L, "PAY-100", 10L, new BigDecimal("102.50"), "REC-100")));
    }
}
