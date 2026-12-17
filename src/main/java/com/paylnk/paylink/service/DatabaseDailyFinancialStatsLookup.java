package com.paylnk.paylink.service;

import com.paylnk.paylink.domain.enums.PaymentStatus;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

@Service
public class DatabaseDailyFinancialStatsLookup implements AdminStatsService.DailyFinancialStatsLookup {

    private final EntityManager entityManager;

    public DatabaseDailyFinancialStatsLookup(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    @Transactional(readOnly = true)
    public AdminStatsService.DailyFinancialTotals getTotalsForDate(LocalDate date) {
        if (date == null) {
            return AdminStatsService.DailyFinancialTotals.empty();
        }

        Instant startInclusive = date.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant endExclusive = date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();

        Object[] row = entityManager.createQuery("""
                        SELECT COUNT(p),
                               COALESCE(SUM(p.totalAmount), 0),
                               COALESCE(SUM(p.feeAmount), 0),
                               COALESCE(SUM(p.commissionAmount), 0)
                        FROM Payment p
                        WHERE p.createdAt >= :startInclusive
                          AND p.createdAt < :endExclusive
                          AND p.status = :completedStatus
                        """, Object[].class)
                .setParameter("startInclusive", startInclusive)
                .setParameter("endExclusive", endExclusive)
                .setParameter("completedStatus", PaymentStatus.COMPLETED)
                .getSingleResult();

        long paymentCount = ((Number) row[0]).longValue();
        BigDecimal totalPayments = asBigDecimal(row[1]);
        BigDecimal totalFees = asBigDecimal(row[2]);
        BigDecimal totalCommissions = asBigDecimal(row[3]);

        return new AdminStatsService.DailyFinancialTotals(
                paymentCount,
                normalize(totalPayments),
                normalize(totalFees),
                normalize(totalCommissions));
    }

    private BigDecimal asBigDecimal(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value instanceof BigDecimal bd) {
            return bd;
        }
        return new BigDecimal(value.toString());
    }

    private BigDecimal normalize(BigDecimal value) {
        if (value == null) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
