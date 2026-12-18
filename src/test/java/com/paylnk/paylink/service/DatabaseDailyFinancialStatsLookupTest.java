package com.paylnk.paylink.service;

import com.paylnk.paylink.domain.enums.PaymentStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DatabaseDailyFinancialStatsLookupTest {

    @Mock
    private EntityManager entityManager;

    @Mock
    private TypedQuery<Object[]> query;

    @InjectMocks
    private DatabaseDailyFinancialStatsLookup lookup;

    @Test
    void shouldQueryCompletedTotalsForDateAndNormalizeScale() {
        when(entityManager.createQuery(anyString(), eq(Object[].class))).thenReturn(query);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        when(query.getSingleResult()).thenReturn(new Object[]{
                3L,
                new BigDecimal("450.5"),
                new BigDecimal("7.50"),
                new BigDecimal("3.00")
        });

        AdminStatsService.DailyFinancialTotals totals = lookup.getTotalsForDate(LocalDate.of(2026, 12, 17));

        assertEquals(3L, totals.paymentCount());
        assertEquals(new BigDecimal("450.50"), totals.totalPaymentsAmount());
        assertEquals(new BigDecimal("7.50"), totals.totalFeesAmount());
        assertEquals(new BigDecimal("3.00"), totals.totalCommissionsAmount());

        verify(query).setParameter("completedStatus", PaymentStatus.COMPLETED);
        verify(query).setParameter(eq("startInclusive"), any(Instant.class));
        verify(query).setParameter(eq("endExclusive"), any(Instant.class));
    }

    @Test
    void shouldReturnEmptyTotalsWhenDateIsNull() {
        AdminStatsService.DailyFinancialTotals totals = lookup.getTotalsForDate(null);

        assertEquals(0L, totals.paymentCount());
        assertEquals(new BigDecimal("0.00"), totals.totalPaymentsAmount());
    }
}
