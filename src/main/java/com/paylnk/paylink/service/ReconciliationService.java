package com.paylnk.paylink.service;

import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.entity.ReconciliationItem;
import com.paylnk.paylink.domain.entity.ReconciliationRun;
import com.paylnk.paylink.domain.enums.AccountRole;
import com.paylnk.paylink.domain.enums.ActorType;
import com.paylnk.paylink.domain.enums.DiscrepancyType;
import com.paylnk.paylink.domain.enums.PaymentStatus;
import com.paylnk.paylink.domain.enums.RunStatus;
import com.paylnk.paylink.exception.PaylinkException;
import com.paylnk.paylink.exception.ResourceNotFoundException;
import com.paylnk.paylink.repository.ReconciliationItemRepository;
import com.paylnk.paylink.repository.ReconciliationRunRepository;
import com.paylnk.paylink.service.payment.PaymentOutcomeHandler;
import com.paylnk.paylink.service.payment.PaymentSubmissionTx;
import com.paylnk.paylink.service.payment.TxResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class ReconciliationService {

    private static final Set<PaymentStatus> ONLY_UNKNOWN = EnumSet.of(PaymentStatus.UNKNOWN);

    private final ReconciliationRunRepository runRepository;
    private final ReconciliationItemRepository itemRepository;
    private final ReconciliationPaymentLookup paymentLookup;
    private final PaymentSubmissionTx paymentSubmissionTx;
    private final PaymentOutcomeHandler paymentOutcomeHandler;
    private final AccountService accountService;
    private final AuditService auditService;

    public ReconciliationService(ReconciliationRunRepository runRepository,
            ReconciliationItemRepository itemRepository,
            ReconciliationPaymentLookup paymentLookup) {
        this(runRepository, itemRepository, paymentLookup, null, null, null, null);
    }

    @Autowired
    public ReconciliationService(ReconciliationRunRepository runRepository,
            ReconciliationItemRepository itemRepository,
            ReconciliationPaymentLookup paymentLookup,
            PaymentSubmissionTx paymentSubmissionTx,
            PaymentOutcomeHandler paymentOutcomeHandler,
            AccountService accountService,
            AuditService auditService) {
        this.runRepository = runRepository;
        this.itemRepository = itemRepository;
        this.paymentLookup = paymentLookup;
        this.paymentSubmissionTx = paymentSubmissionTx;
        this.paymentOutcomeHandler = paymentOutcomeHandler;
        this.accountService = accountService;
        this.auditService = auditService;
    }

    public ReconciliationRun reconcile(Long billerId,
            LocalDate runDate,
            List<SettlementRecord> settlementRecords) {
        return reconcile(billerId, runDate, null, settlementRecords);
    }

    public ReconciliationRun reconcileCsv(Long billerId,
            LocalDate runDate,
            String fileReference,
            String csvContent) {
        List<SettlementRecord> records = parseSettlementCsv(csvContent);
        return reconcile(billerId, runDate, fileReference, records);
    }

    public List<SettlementRecord> parseSettlementCsv(String csvContent) {
        if (csvContent == null || csvContent.isBlank()) {
            return List.of();
        }
        List<SettlementRecord> records = new ArrayList<>();
        String[] lines = csvContent.replace("\r", "").split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) {
                continue;
            }
            String[] parts = line.split(",");
            if (parts.length < 3) {
                throw new PaylinkException("INVALID_SETTLEMENT_CSV",
                        "Invalid settlement CSV line " + (i + 1) + ": expected reference,amount,status",
                        HttpStatus.BAD_REQUEST);
            }
            String ref = parts[0].trim();
            String amountStr = parts[1].trim();
            String status = parts[2].trim();
            if (i == 0 && ("biller_reference".equalsIgnoreCase(ref)
                    || "billerReference".equalsIgnoreCase(ref)
                    || "reference".equalsIgnoreCase(ref))) {
                continue;
            }
            BigDecimal amount;
            try {
                amount = new BigDecimal(amountStr);
            } catch (NumberFormatException ex) {
                throw new PaylinkException("INVALID_SETTLEMENT_CSV",
                        "Invalid amount on CSV line " + (i + 1) + ": " + amountStr,
                        HttpStatus.BAD_REQUEST);
            }
            records.add(new SettlementRecord(ref, amount, status));
        }
        return records;
    }

    // Intentionally NOT @Transactional: UNKNOWN resolution delegates to PaymentSubmissionTx / PaymentOutcomeHandler
    // which each manage their own isolated TX5 / TX6 + refund transactions.
    public ReconciliationRun reconcile(Long billerId,
            LocalDate runDate,
            String fileReference,
            List<SettlementRecord> settlementRecords) {
        LocalDate effectiveDate = runDate != null ? runDate : LocalDate.now();
        Instant startedAt = Instant.now();
        String effectiveFileName = resolveFileName(billerId, effectiveDate, fileReference);

        ReconciliationRun run = new ReconciliationRun(
                billerId,
                effectiveDate,
                RunStatus.RUNNING,
                0,
                0,
                effectiveFileName,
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

                // Diagrams 02 & 06: settlement file resolves UNKNOWN payments when amounts agree
                if ("UNKNOWN".equals(paylinkStatus) && !amountMismatch) {
                    String resolvedStatus = tryResolveUnknownFromSettlement(
                            paylinkPayment.paymentId(), ref, billerStatus);
                    if (resolvedStatus != null) {
                        paylinkStatus = resolvedStatus;
                    }
                }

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

                    // Diagrams 02 & 06: UNKNOWN with no payment in the biller file -> FAILED + release hold
                    if ("UNKNOWN".equals(paylinkStatus)
                            && tryFailUnknownMissingInBiller(paylinkPayment.paymentId())) {
                        continue;
                    }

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

    @Transactional
    public ReconciliationItem resolveDiscrepancy(Long itemId, Long actorAccountId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new PaylinkException("REASON_REQUIRED", "A resolution reason is required", HttpStatus.BAD_REQUEST);
        }
        Account actor = null;
        if (accountService != null) {
            if (actorAccountId == null) {
                throw new PaylinkException("ACTOR_REQUIRED", "actorAccountId is required", HttpStatus.BAD_REQUEST);
            }
            actor = accountService.getAccount(actorAccountId);
            if (actor.getRole() != AccountRole.SUPPORT && actor.getRole() != AccountRole.ADMIN) {
                throw new PaylinkException("FORBIDDEN",
                        "Only Support or Admin can resolve reconciliation discrepancies", HttpStatus.FORBIDDEN);
            }
        }

        ReconciliationItem item = itemRepository.findById(itemId)
                .orElseThrow(() -> new ResourceNotFoundException("Reconciliation item not found: " + itemId));

        if (!Boolean.TRUE.equals(item.getResolved())) {
            item.setResolved(true);
            item = itemRepository.save(item);
            if (auditService != null) {
                String safeReason = reason.length() <= 255 ? reason : reason.substring(0, 255);
                auditService.log(actor, actor != null ? ActorType.USER : ActorType.SYSTEM,
                        "RECONCILIATION_ITEM_RESOLVED", "RECONCILIATION_ITEM",
                        String.valueOf(item.getId()), safeReason, "false", "true", null);
            }
        }
        return item;
    }

    @Transactional(readOnly = true)
    public ReconciliationRun getRun(Long runId) {
        return runRepository.findById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Reconciliation run not found: " + runId));
    }

    @Transactional(readOnly = true)
    public List<ReconciliationRun> listRuns(Long billerId, LocalDate runDate) {
        if (billerId != null && runDate != null) {
            return runRepository.findByBillerIdAndRunDate(billerId, runDate);
        }
        if (runDate != null) {
            return runRepository.findByRunDate(runDate);
        }
        return runRepository.findAll();
    }

    @Transactional(readOnly = true)
    public List<ReconciliationItem> listItems(Long runId, boolean unresolvedOnly) {
        getRun(runId);
        return unresolvedOnly
                ? itemRepository.findByRunIdAndResolved(runId, false)
                : itemRepository.findByRunId(runId);
    }

    private String tryResolveUnknownFromSettlement(Long paymentId, String billerRef, String billerStatus) {
        if (paymentId == null) {
            return null;
        }
        String mapped = toPaylinkStatus(billerStatus);
        if ("COMPLETED".equals(mapped) && paymentSubmissionTx != null) {
            TxResult result = paymentSubmissionTx.complete(
                    paymentId, billerRef, ONLY_UNKNOWN, "RECONCILIATION_CONFIRMED");
            if (result == TxResult.APPLIED) {
                return "COMPLETED";
            }
        } else if ("FAILED".equals(mapped) && paymentOutcomeHandler != null) {
            TxResult result = paymentOutcomeHandler.failAndRefund(
                    paymentId, "Reconciliation: biller reported " + billerStatus,
                    ONLY_UNKNOWN, "RECONCILIATION_REFUSED");
            if (result == TxResult.APPLIED) {
                return "FAILED";
            }
        }
        return null;
    }

    private boolean tryFailUnknownMissingInBiller(Long paymentId) {
        if (paymentId == null || paymentOutcomeHandler == null) {
            return false;
        }
        TxResult result = paymentOutcomeHandler.failAndRefund(
                paymentId, "Reconciliation: payment not found in biller settlement file",
                ONLY_UNKNOWN, "RECONCILIATION_NO_PAYMENT");
        return result == TxResult.APPLIED;
    }

    // reconciliation_runs.file_name is NOT NULL (max 200), so fall back to a generated name
    private String resolveFileName(Long billerId, LocalDate date, String fileReference) {
        String name = fileReference != null && !fileReference.isBlank()
                ? fileReference.trim()
                : "settlement-biller-" + billerId + "-" + date;
        return name.length() > 200 ? name.substring(0, 200) : name;
    }

    // Compare statuses in PayLink's vocabulary: biller words like PAID/SUCCESS mean COMPLETED, so they
    // must not be flagged against a COMPLETED payment. Raw statuses are still stored on the item for support.
    private boolean isStatusMismatch(String paylinkStatus, String billerStatus) {
        return !toPaylinkStatus(paylinkStatus).equals(toPaylinkStatus(billerStatus));
    }

    private String toPaylinkStatus(String status) {
        return switch (status) {
            case "PAID", "SUCCESS", "SUCCEEDED", "CONFIRMED", "COMPLETED" -> "COMPLETED";
            case "FAILED", "REFUSED", "DECLINED", "ERROR" -> "FAILED";
            default -> status;
        };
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