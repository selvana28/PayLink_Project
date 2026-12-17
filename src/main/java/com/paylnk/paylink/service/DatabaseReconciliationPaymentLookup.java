package com.paylnk.paylink.service;

import com.paylnk.paylink.domain.entity.Payment;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

@Service
public class DatabaseReconciliationPaymentLookup implements ReconciliationPaymentLookup {

    private final EntityManager entityManager;

    public DatabaseReconciliationPaymentLookup(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    @Transactional(readOnly = true)
    public List<PaymentSnapshot> findPaymentsForReconciliation(Long billerId, LocalDate runDate) {
        if (billerId == null || runDate == null) {
            return List.of();
        }

        List<Long> serviceIds = entityManager.createQuery("""
                        SELECT s.id
                        FROM BillerService s
                        WHERE s.biller.id = :billerId
                        """, Long.class)
                .setParameter("billerId", billerId)
                .getResultList();

        if (serviceIds.isEmpty()) {
            return List.of();
        }

        Instant startInclusive = runDate.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant endExclusive = runDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();

        List<Payment> payments = entityManager.createQuery("""
                        SELECT p
                        FROM Payment p
                        WHERE p.billerServiceId IN :serviceIds
                          AND p.createdAt >= :startInclusive
                          AND p.createdAt < :endExclusive
                        ORDER BY p.id ASC
                        """, Payment.class)
                .setParameter("serviceIds", serviceIds)
                .setParameter("startInclusive", startInclusive)
                .setParameter("endExclusive", endExclusive)
                .getResultList();

        return payments.stream()
                .map(this::toSnapshot)
                .toList();
    }

    private PaymentSnapshot toSnapshot(Payment payment) {
        String billerRef = (payment.getReceiptReference() != null && !payment.getReceiptReference().isBlank())
                ? payment.getReceiptReference()
                : payment.getPaymentReference();
        String statusName = payment.getStatus() != null ? payment.getStatus().name() : null;
        return new PaymentSnapshot(
                payment.getId(),
                billerRef,
                payment.getTotalAmount(),
                statusName);
    }
}
