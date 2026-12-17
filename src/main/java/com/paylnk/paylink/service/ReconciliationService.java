package com.paylnk.paylink.service;

import com.paylnk.paylink.domain.entity.ReconciliationItem;
import com.paylnk.paylink.domain.entity.ReconciliationRun;
import com.paylnk.paylink.domain.enums.DiscrepancyType;
import com.paylnk.paylink.domain.enums.RunStatus;
import com.paylnk.paylink.repository.ReconciliationItemRepository;
import com.paylnk.paylink.repository.ReconciliationRunRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class ReconciliationService {

    private final ReconciliationRunRepository runRepository;
    private final ReconciliationItemRepository itemRepository;
    private final ReconciliationPaymentLookup paymentLookup;

    public ReconciliationService(ReconciliationRunRepository runRepository,
            ReconciliationItemRepository itemRepository,
            ReconciliationPaymentLookup paymentLookup) {
        this.runRepository = runRepository;
        this.itemRepository = itemRepository;
        this.paymentLookup = paymentLookup;
    }

    @Transactional
    public ReconciliationRun reconcile(Long billerId,
            LocalDate runDate,
            List<SettlementRecord> settlementRecords) {
        return reconcile(billerId, runDate, null, settlementRecords);
    }

    @Transactional
    public ReconciliationRun reconcile(Long billerId,
            LocalDate runDate,
            String fileReference,
            List<SettlementRecord> settlementRecords) {
        LocalDate effectiveDate = runDate != null ? runDate : LocalDate.now();
        Instant startedAt = Instant.now();

        ReconciliationRun run = new ReconciliationRun(
                billerId,
                effectiveDate,
                RunStatus.RUNNING,
                0,
                0,
                fileReference,
                startedAt,
                null);
        run = runRepository.save(run);

        try {
            List<ReconciliationPaymentLookup.PaymentSnapshot> paylinkPayments = paymentLookup != null
                    ? paymentLookup.findPaymentsForReconciliation(billerId, effectiveDate)
                    : List.of();

            Map<String, ReconciliationPaymentLookup.PaymentSnapshot> paylinkByRef = new HashMap<>();
            for (ReconciliationPaymentLookup.PaymentSnapshot payment : paylinkPayments) {
                if (payment.billerReference() != null && !payment.billerReference().isBlank()) {
                    paylinkByRef.put(payment.billerReference().trim(), payment);
                }
            }

            List<SettlementRecord> safeSettlement = settlementRecords != null ? settlementRecords : List.of();
            Set<String> seenSettlementRefs = new HashSet<>();
            List<ReconciliationItem> itemsToSave = new ArrayList<>();
            int matchedCount = 0;

            for (SettlementRecord record : safeSettlement) {
                if (record == null || record.billerReference() == null || record.billerReference().isBlank()) {
                    continue;
                }
                String ref = record.billerReference().trim();
                seenSettlementRefs.add(ref);

                BigDecimal billerAmount = normalizeMoney(record.amount());
                String billerStatus = normalizeStatus(record.status());

                ReconciliationPaymentLookup.PaymentSnapshot paylinkPayment = paylinkByRef.get(ref);
                if (paylinkPayment == null) {
                    itemsToSave.add(buildItem(
                            run.getId(),
                            null,
                            ref,
                            DiscrepancyType.MISSING_IN_PAYLINK,
                            null,
                            billerAmount,
                            null,
                            billerStatus));
                    continue;
                }

                BigDecimal paylinkAmount = normalizeMoney(paylinkPayment.amount());
                String paylinkStatus = normalizeStatus(paylinkPayment.status());

                boolean amountMismatch = paylinkAmount.compareTo(billerAmount) != 0;
                boolean statusMismatch = isStatusMismatch(paylinkStatus, billerStatus);

                if (!amountMismatch && !statusMismatch) {
                    matchedCount++;
                }

                if (amountMismatch) {
                    itemsToSave.add(buildItem(
                            run.getId(),
                            paylinkPayment.paymentId(),
                            ref,
                            DiscrepancyType.AMOUNT_MISMATCH,
                            paylinkAmount,
                            billerAmount,
                            paylinkStatus,
                            billerStatus));
                }

                if (statusMismatch) {
                    itemsToSave.add(buildItem(
                            run.getId(),
                            paylinkPayment.paymentId(),
                            ref,
                            DiscrepancyType.STATUS_MISMATCH,
                            paylinkAmount,
                            billerAmount,
                            paylinkStatus,
                            billerStatus));
                }
            }

            for (ReconciliationPaymentLookup.PaymentSnapshot paylinkPayment : paylinkPayments) {
                String ref = paylinkPayment.billerReference();
                if (ref == null || ref.isBlank()) {
                    continue;
                }
                String normalizedRef = ref.trim();
                if (!seenSettlementRefs.contains(normalizedRef)) {
                    BigDecimal paylinkAmount = normalizeMoney(paylinkPayment.amount());
                    String paylinkStatus = normalizeStatus(paylinkPayment.status());
                    itemsToSave.add(buildItem(
                            run.getId(),
                            paylinkPayment.paymentId(),
                            normalizedRef,
                            DiscrepancyType.MISSING_IN_BILLER,
                            paylinkAmount,
                            null,
                            paylinkStatus,
                            null));
                }
            }

            if (!itemsToSave.isEmpty()) {
                itemRepository.saveAll(itemsToSave);
            }

            run.setTotalMatched(matchedCount);
            run.setTotalDiscrepancies(itemsToSave.size());
            run.setStatus(RunStatus.COMPLETED);
            run.setCompletedAt(Instant.now());
            return runRepository.save(run);
        } catch (RuntimeException ex) {
            run.setStatus(RunStatus.FAILED);
            run.setCompletedAt(Instant.now());
            runRepository.save(run);
            throw ex;
        }
    }

    private boolean isStatusMismatch(String paylinkStatus, String billerStatus) {
        boolean billerSettled = "COMPLETED".equals(billerStatus) || "PAID".equals(billerStatus)
                || "SUCCESS".equals(billerStatus);
        boolean paylinkFailed = "FAILED".equals(paylinkStatus);
        if (billerSettled && paylinkFailed) {
            return true;
        }
        return !paylinkStatus.equals(billerStatus);
    }

    private ReconciliationItem buildItem(Long runId,
            Long paymentId,
            String externalReference,
            DiscrepancyType type,
            BigDecimal expectedAmount,
            BigDecimal actualAmount,
            String expectedStatus,
            String actualStatus) {
        return new ReconciliationItem(
                runId,
                paymentId,
                externalReference,
                type,
                expectedAmount,
                actualAmount,
                expectedStatus,
                actualStatus,
                false,
                Instant.now());
    }

    private BigDecimal normalizeMoney(BigDecimal value) {
        if (value == null) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private String normalizeStatus(String status) {
        return status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
    }
}