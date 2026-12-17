package com.paylnk.paylink.service;

import com.paylnk.paylink.domain.entity.Payment;
import com.paylnk.paylink.domain.enums.PaymentStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DatabaseReconciliationPaymentLookupTest {

    @Mock
    private EntityManager entityManager;

    @Mock
    private TypedQuery<Long> serviceIdQuery;

    @Mock
    private TypedQuery<Payment> paymentQuery;

    @InjectMocks
    private DatabaseReconciliationPaymentLookup lookup;

    @Test
    void shouldMapReceiptReferenceOrFallbackToPaymentReference() {
        when(entityManager.createQuery(anyString(), eq(Long.class))).thenReturn(serviceIdQuery);
        when(serviceIdQuery.setParameter(anyString(), any())).thenReturn(serviceIdQuery);
        when(serviceIdQuery.getResultList()).thenReturn(List.of(1L));

        Instant now = Instant.now();
        Payment completed = Payment.initiate(
                "PAY-10", "KEY-10", "H-10", now.plusSeconds(3600),
                1L, null, 1L, "0100", new BigDecimal("100.00"),
                new BigDecimal("2.50"), BigDecimal.ZERO, new BigDecimal("102.50"), now);
        ReflectionTestUtils.setField(completed, "id", 10L);
        ReflectionTestUtils.setField(completed, "receiptReference", "EL-10");
        ReflectionTestUtils.setField(completed, "status", PaymentStatus.COMPLETED);

        Payment unknown = Payment.initiate(
                "PAY-11", "KEY-11", "H-11", now.plusSeconds(3600),
                1L, null, 1L, "0100", new BigDecimal("50.00"),
                new BigDecimal("2.50"), BigDecimal.ZERO, new BigDecimal("52.50"), now);
        ReflectionTestUtils.setField(unknown, "id", 11L);
        ReflectionTestUtils.setField(unknown, "status", PaymentStatus.UNKNOWN);

        when(entityManager.createQuery(anyString(), eq(Payment.class))).thenReturn(paymentQuery);
        when(paymentQuery.setParameter(anyString(), any())).thenReturn(paymentQuery);
        when(paymentQuery.getResultList()).thenReturn(List.of(completed, unknown));

        List<ReconciliationPaymentLookup.PaymentSnapshot> snapshots =
                lookup.findPaymentsForReconciliation(1L, LocalDate.of(2026, 12, 17));

        assertEquals(2, snapshots.size());
        assertEquals("EL-10", snapshots.get(0).billerReference());
        assertEquals("COMPLETED", snapshots.get(0).status());
        assertEquals("PAY-11", snapshots.get(1).billerReference());
        assertEquals("UNKNOWN", snapshots.get(1).status());
    }
}
