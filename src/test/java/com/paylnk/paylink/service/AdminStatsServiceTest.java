package com.paylnk.paylink.service;

import com.paylnk.paylink.domain.entity.ReconciliationItem;
import com.paylnk.paylink.domain.entity.ReconciliationRun;
import com.paylnk.paylink.domain.enums.DiscrepancyType;
import com.paylnk.paylink.domain.enums.RunStatus;
import com.paylnk.paylink.repository.ReconciliationItemRepository;
import com.paylnk.paylink.repository.ReconciliationRunRepository;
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
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminStatsServiceTest {

    @Mock
    private AdminStatsService.DailyFinancialStatsLookup financialStatsLookup;

    @Mock
    private ReconciliationRunRepository runRepository;

    @Mock
    private ReconciliationItemRepository itemRepository;

    @InjectMocks
    private AdminStatsService adminStatsService;

    @Test
    void shouldAggregateDailyFinancialTotalsAndReconciliationCounts() {
        LocalDate date = LocalDate.of(2026, 12, 16);
        when(financialStatsLookup.getTotalsForDate(date))
                .thenReturn(new AdminStatsService.DailyFinancialTotals(
                        5L,
                        new BigDecimal("1500.00"),
                        new BigDecimal("25.00"),
                        new BigDecimal("10.00")));

        ReconciliationRun matchingRun = new ReconciliationRun(
                1L, date, RunStatus.COMPLETED, 4, 2, "run.csv", Instant.now(), Instant.now());
        ReflectionTestUtils.setField(matchingRun, "id", 50L);

        ReconciliationRun otherDateRun = new ReconciliationRun(
                1L, date.minusDays(1), RunStatus.COMPLETED, 2, 0, "old.csv", Instant.now(), Instant.now());
        ReflectionTestUtils.setField(otherDateRun, "id", 51L);

        when(runRepository.findAll()).thenReturn(List.of(matchingRun, otherDateRun));

        ReconciliationItem unresolved = new ReconciliationItem(
                50L, 10L, "REF-1", DiscrepancyType.STATUS_MISMATCH,
                new BigDecimal("100.00"), new BigDecimal("100.00"),
                "FAILED", "COMPLETED", false, Instant.now());

        ReconciliationItem resolved = new ReconciliationItem(
                50L, 11L, "REF-2", DiscrepancyType.AMOUNT_MISMATCH,
                new BigDecimal("200.00"), new BigDecimal("150.00"),
                "COMPLETED", "COMPLETED", true, Instant.now());

        when(itemRepository.findAll()).thenReturn(List.of(unresolved, resolved));

        AdminStatsService.DailyAdminStats stats = adminStatsService.getDailyStats(date);

        assertEquals(date, stats.date());
        assertEquals(5L, stats.paymentCount());
        assertEquals(new BigDecimal("1500.00"), stats.totalPaymentsAmount());
        assertEquals(new BigDecimal("25.00"), stats.totalFeesAmount());
        assertEquals(new BigDecimal("10.00"), stats.totalCommissionsAmount());
        assertEquals(1L, stats.reconciliationRunCount());
        assertEquals(2L, stats.discrepancyCount());
        assertEquals(1L, stats.unresolvedDiscrepancyCount());
    }

    @Test
    void shouldReturnZeroTotalsWhenNoActivityExistsForDate() {
        LocalDate date = LocalDate.of(2026, 12, 16);
        when(financialStatsLookup.getTotalsForDate(date))
                .thenReturn(AdminStatsService.DailyFinancialTotals.empty());
        when(runRepository.findAll()).thenReturn(List.of());

        AdminStatsService.DailyAdminStats stats = adminStatsService.getDailyStats(date);

        assertEquals(0L, stats.paymentCount());
        assertEquals(new BigDecimal("0.00"), stats.totalPaymentsAmount());
        assertEquals(new BigDecimal("0.00"), stats.totalFeesAmount());
        assertEquals(new BigDecimal("0.00"), stats.totalCommissionsAmount());
        assertEquals(0L, stats.reconciliationRunCount());
        assertEquals(0L, stats.discrepancyCount());
        assertEquals(0L, stats.unresolvedDiscrepancyCount());
    }
}