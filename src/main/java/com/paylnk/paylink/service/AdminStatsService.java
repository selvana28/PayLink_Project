package com.paylnk.paylink.service;

import com.paylnk.paylink.domain.entity.ReconciliationItem;
import com.paylnk.paylink.domain.entity.ReconciliationRun;
import com.paylnk.paylink.repository.ReconciliationItemRepository;
import com.paylnk.paylink.repository.ReconciliationRunRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

@Service
public class AdminStatsService {

    public interface DailyFinancialStatsLookup {
        DailyFinancialTotals getTotalsForDate(LocalDate date);
    }

    public record DailyFinancialTotals(
            long paymentCount,
            BigDecimal totalPaymentsAmount,
            BigDecimal totalFeesAmount,
            BigDecimal totalCommissionsAmount) {
        public static DailyFinancialTotals empty() {
            BigDecimal zero = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            return new DailyFinancialTotals(0L, zero, zero, zero);
        }
    }

    public record DailyAdminStats(
            LocalDate date,
            long paymentCount,
            BigDecimal totalPaymentsAmount,
            BigDecimal totalFeesAmount,
            BigDecimal totalCommissionsAmount,
            long reconciliationRunCount,
            long discrepancyCount,
            long unresolvedDiscrepancyCount) {
    }

    private final DailyFinancialStatsLookup financialStatsLookup;
    private final ReconciliationRunRepository runRepository;
    private final ReconciliationItemRepository itemRepository;

    public AdminStatsService(DailyFinancialStatsLookup financialStatsLookup,
            ReconciliationRunRepository runRepository,
            ReconciliationItemRepository itemRepository) {
        this.financialStatsLookup = financialStatsLookup;
        this.runRepository = runRepository;
        this.itemRepository = itemRepository;
    }

    public DailyAdminStats getDailyStats(LocalDate date) {
        LocalDate targetDate = date != null ? date : LocalDate.now();

        DailyFinancialTotals totals = financialStatsLookup != null
                ? financialStatsLookup.getTotalsForDate(targetDate)
                : DailyFinancialTotals.empty();
        if (totals == null) {
            totals = DailyFinancialTotals.empty();
        }

        List<ReconciliationRun> allRuns = runRepository != null ? runRepository.findAll() : List.of();
        List<ReconciliationRun> runsForDate = allRuns.stream()
                .filter(run -> targetDate.equals(run.getRunDate()))
                .toList();

        long discrepancyCount = 0L;
        long unresolvedCount = 0L;

        if (itemRepository != null && !runsForDate.isEmpty()) {
            var runIds = runsForDate.stream()
                    .map(ReconciliationRun::getId)
                    .filter(id -> id != null)
                    .collect(java.util.stream.Collectors.toSet());

            List<ReconciliationItem> items = itemRepository.findAll().stream()
                    .filter(item -> item.getRunId() != null && runIds.contains(item.getRunId()))
                    .toList();

            discrepancyCount = items.size();
            unresolvedCount = items.stream()
                    .filter(item -> !Boolean.TRUE.equals(item.getResolved()))
                    .count();
        }

        return new DailyAdminStats(
                targetDate,
                totals.paymentCount(),
                normalize(totals.totalPaymentsAmount()),
                normalize(totals.totalFeesAmount()),
                normalize(totals.totalCommissionsAmount()),
                runsForDate.size(),
                discrepancyCount,
                unresolvedCount);
    }

    private BigDecimal normalize(BigDecimal value) {
        if (value == null) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}