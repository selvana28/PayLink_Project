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
import com.paylnk.paylink.repository.ReconciliationItemRepository;
import com.paylnk.paylink.repository.ReconciliationRunRepository;
import com.paylnk.paylink.service.payment.PaymentOutcomeHandler;
import com.paylnk.paylink.service.payment.PaymentSubmissionTx;
import com.paylnk.paylink.service.payment.TxResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.BeanWrapperImpl;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReconciliationServiceTest {

    @Mock
    private ReconciliationRunRepository runRepository;

    @Mock
    private ReconciliationItemRepository itemRepository;

    @Mock
    private ReconciliationPaymentLookup paymentLookup;

    @Mock
    private PaymentSubmissionTx paymentSubmissionTx;

    @Mock
    private PaymentOutcomeHandler paymentOutcomeHandler;

    @Mock
    private AccountService accountService;

    @Mock
    private AuditService auditService;

    private ReconciliationService reconciliationService;

    @BeforeEach
    void setUp() {
        reconciliationService = new ReconciliationService(
                runRepository,
                itemRepository,
                paymentLookup,
                paymentSubmissionTx,
                paymentOutcomeHandler,
                accountService,
                auditService);
    }

    @Test
    void shouldCompleteRunWithZeroDiscrepanciesWhenRecordsMatch() {
        LocalDate date = LocalDate.of(2026, 12, 16);
        when(runRepository.save(any(ReconciliationRun.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(paymentLookup.findPaymentsForReconciliation(1L, date))
                .thenReturn(List.of(
                        new ReconciliationPaymentLookup.PaymentSnapshot(
                                100L, "REF-1", new BigDecimal("250.00"), "COMPLETED")));

        List<SettlementRecord> settlement = List.of(
                new SettlementRecord("REF-1", new BigDecimal("250.00"), "COMPLETED"));

        ReconciliationRun run = reconciliationService.reconcile(1L, date, "settlement-1.csv", settlement);

        assertEquals(RunStatus.COMPLETED, run.getStatus());
        assertEquals(1, run.getTotalMatched());
        assertEquals(0, run.getTotalDiscrepancies());
        verify(itemRepository, never()).saveAll(anyList());
    }

    @Test
    void shouldGenerateFileNameWhenNoneProvidedBecauseColumnIsNotNull() {
        LocalDate date = LocalDate.of(2026, 12, 16);
        when(runRepository.save(any(ReconciliationRun.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(paymentLookup.findPaymentsForReconciliation(1L, date)).thenReturn(List.of());

        ReconciliationRun run = reconciliationService.reconcile(1L, date, List.of());

        assertEquals("settlement-biller-1-2026-12-16", run.getFileReference());
    }

    @Test
    void shouldFlagDiscrepanciesIncludingPaylinkFailedBillerCompleted() {
        LocalDate date = LocalDate.of(2026, 12, 16);
        when(runRepository.save(any(ReconciliationRun.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(itemRepository.saveAll(anyList()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(paymentLookup.findPaymentsForReconciliation(2L, date))
                .thenReturn(List.of(
                        new ReconciliationPaymentLookup.PaymentSnapshot(
                                201L, "REF-FAIL", new BigDecimal("100.00"), "FAILED"),
                        new ReconciliationPaymentLookup.PaymentSnapshot(
                                202L, "REF-ONLY-PAYLINK", new BigDecimal("75.00"), "SENT_TO_BILLER")));

        List<SettlementRecord> settlement = List.of(
                new SettlementRecord("REF-FAIL", new BigDecimal("100.00"), "COMPLETED"),
                new SettlementRecord("REF-ONLY-BILLER", new BigDecimal("50.00"), "PAID"));

        ReconciliationRun run = reconciliationService.reconcile(2L, date, "settlement-2.csv", settlement);

        assertEquals(RunStatus.COMPLETED, run.getStatus());
        assertEquals(0, run.getTotalMatched());
        assertEquals(3, run.getTotalDiscrepancies());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ReconciliationItem>> captor = ArgumentCaptor.forClass(List.class);
        verify(itemRepository).saveAll(captor.capture());
        List<ReconciliationItem> savedItems = captor.getValue();

        assertEquals(3, savedItems.size());
        assertTrue(savedItems.stream().anyMatch(
                i -> "REF-FAIL".equals(i.getExternalReference())
                        && i.getDiscrepancyType() == DiscrepancyType.STATUS_MISMATCH
                        && Boolean.FALSE.equals(i.getResolved())));
        assertTrue(savedItems.stream().anyMatch(
                i -> "REF-ONLY-BILLER".equals(i.getExternalReference())
                        && i.getDiscrepancyType() == DiscrepancyType.MISSING_IN_PAYLINK));
        assertTrue(savedItems.stream().anyMatch(
                i -> "REF-ONLY-PAYLINK".equals(i.getExternalReference())
                        && i.getDiscrepancyType() == DiscrepancyType.MISSING_IN_BILLER));
        assertFalse(savedItems.isEmpty());
    }

    @Test
    void shouldTreatBillerPaidAsMatchWithPaylinkCompleted() {
        LocalDate date = LocalDate.of(2026, 12, 16);
        when(runRepository.save(any(ReconciliationRun.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(paymentLookup.findPaymentsForReconciliation(3L, date))
                .thenReturn(List.of(
                        new ReconciliationPaymentLookup.PaymentSnapshot(
                                301L, "REF-PAID", new BigDecimal("120.00"), "COMPLETED")));

        List<SettlementRecord> settlement = List.of(
                new SettlementRecord("REF-PAID", new BigDecimal("120.00"), "PAID"));

        ReconciliationRun run = reconciliationService.reconcile(3L, date, "settlement-3.csv", settlement);

        assertEquals(1, run.getTotalMatched());
        assertEquals(0, run.getTotalDiscrepancies());
        verify(itemRepository, never()).saveAll(anyList());
    }

    @Test
    void shouldFlagAmountMismatchEvenWhenStatusesMatch() {
        LocalDate date = LocalDate.of(2026, 12, 16);
        when(runRepository.save(any(ReconciliationRun.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(itemRepository.saveAll(anyList()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(paymentLookup.findPaymentsForReconciliation(4L, date))
                .thenReturn(List.of(
                        new ReconciliationPaymentLookup.PaymentSnapshot(
                                401L, "REF-AMT", new BigDecimal("100.00"), "COMPLETED")));

        List<SettlementRecord> settlement = List.of(
                new SettlementRecord("REF-AMT", new BigDecimal("90.00"), "SUCCESS"));

        ReconciliationRun run = reconciliationService.reconcile(4L, date, "settlement-4.csv", settlement);

        assertEquals(0, run.getTotalMatched());
        assertEquals(1, run.getTotalDiscrepancies());
    }

    @Test
    void shouldCompleteUnknownPaymentWhenConfirmedInSettlementWithMatchingAmount() {
        LocalDate date = LocalDate.of(2026, 12, 16);
        when(runRepository.save(any(ReconciliationRun.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(paymentLookup.findPaymentsForReconciliation(5L, date))
                .thenReturn(List.of(
                        new ReconciliationPaymentLookup.PaymentSnapshot(
                                501L, "PAY-UNK-1", new BigDecimal("120.00"), "UNKNOWN")));
        when(paymentSubmissionTx.complete(
                501L, "PAY-UNK-1", EnumSet.of(PaymentStatus.UNKNOWN), "RECONCILIATION_CONFIRMED"))
                .thenReturn(TxResult.APPLIED);

        ReconciliationRun run = reconciliationService.reconcile(
                5L, date, "settlement-5.csv",
                List.of(new SettlementRecord("PAY-UNK-1", new BigDecimal("120.00"), "PAID")));

        assertEquals(1, run.getTotalMatched());
        assertEquals(0, run.getTotalDiscrepancies());
        verify(paymentSubmissionTx).complete(
                501L, "PAY-UNK-1", EnumSet.of(PaymentStatus.UNKNOWN), "RECONCILIATION_CONFIRMED");
        verify(itemRepository, never()).saveAll(anyList());
    }

    @Test
    void shouldFailAndRefundUnknownPaymentWhenMissingInBillerSettlement() {
        LocalDate date = LocalDate.of(2026, 12, 16);
        when(runRepository.save(any(ReconciliationRun.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(paymentLookup.findPaymentsForReconciliation(6L, date))
                .thenReturn(List.of(
                        new ReconciliationPaymentLookup.PaymentSnapshot(
                                601L, "PAY-UNK-MISS", new BigDecimal("85.00"), "UNKNOWN")));
        when(paymentOutcomeHandler.failAndRefund(
                eq(601L), any(String.class), eq(EnumSet.of(PaymentStatus.UNKNOWN)), eq("RECONCILIATION_NO_PAYMENT")))
                .thenReturn(TxResult.APPLIED);

        ReconciliationRun run = reconciliationService.reconcile(6L, date, "settlement-6.csv", List.of());

        assertEquals(0, run.getTotalMatched());
        assertEquals(0, run.getTotalDiscrepancies());
        verify(paymentOutcomeHandler).failAndRefund(
                eq(601L), any(String.class), eq(EnumSet.of(PaymentStatus.UNKNOWN)), eq("RECONCILIATION_NO_PAYMENT"));
        verify(itemRepository, never()).saveAll(anyList());
    }

    @Test
    void shouldParseCsvAndReconcile() {
        LocalDate date = LocalDate.of(2026, 12, 16);
        when(runRepository.save(any(ReconciliationRun.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(paymentLookup.findPaymentsForReconciliation(7L, date))
                .thenReturn(List.of(
                        new ReconciliationPaymentLookup.PaymentSnapshot(
                                701L, "REF-CSV-1", new BigDecimal("50.00"), "COMPLETED")));

        String csv = "biller_reference,amount,status\nREF-CSV-1,50.00,SUCCESS\n";
        ReconciliationRun run = reconciliationService.reconcileCsv(7L, date, "daily.csv", csv);

        assertEquals(1, run.getTotalMatched());
        assertEquals(0, run.getTotalDiscrepancies());
    }

    @Test
    void shouldResolveDiscrepancyForSupportAndAudit() {
        Account support = new Account();
        support.setRole(AccountRole.SUPPORT);
        ReconciliationItem item = new ReconciliationItem(
                10L, 201L, "REF-FAIL", DiscrepancyType.STATUS_MISMATCH,
                new BigDecimal("100.00"), new BigDecimal("100.00"),
                "FAILED", "COMPLETED", false, Instant.now());

        when(accountService.getAccount(99L)).thenReturn(support);
        when(itemRepository.findById(55L)).thenReturn(Optional.of(item));
        when(itemRepository.save(any(ReconciliationItem.class))).thenAnswer(inv -> inv.getArgument(0));

        ReconciliationItem resolved = reconciliationService.resolveDiscrepancy(55L, 99L, "Verified with biller");

        assertTrue(resolved.getResolved());
        verify(auditService).log(eq(support), eq(ActorType.USER), eq("RECONCILIATION_ITEM_RESOLVED"),
                eq("RECONCILIATION_ITEM"), any(String.class), eq("Verified with biller"),
                eq("false"), eq("true"), eq(null));
    }

    @Test
    void shouldRejectDiscrepancyResolutionFromNonSupportUser() {
        Account customer = new Account();
        customer.setRole(AccountRole.CUSTOMER);
        when(accountService.getAccount(77L)).thenReturn(customer);

        assertThrows(PaylinkException.class,
                () -> reconciliationService.resolveDiscrepancy(55L, 77L, "Trying to resolve"));
    }

    // ------------------------------------------------------------------------------------------
    // Stage 2 / Person 2 additions: gaps found while auditing against the reconciliation requirements
    // ------------------------------------------------------------------------------------------

    private static final LocalDate AUDIT_DATE = LocalDate.of(2026, 12, 16);

    private void stubRunSave() {
        when(runRepository.save(any(ReconciliationRun.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    private ReconciliationPaymentLookup.PaymentSnapshot snap(
            Long id, String ref, String amount, String status) {
        return new ReconciliationPaymentLookup.PaymentSnapshot(id, ref, new BigDecimal(amount), status);
    }

    private List<ReconciliationItem> captureSavedItems() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ReconciliationItem>> captor = ArgumentCaptor.forClass(List.class);
        verify(itemRepository).saveAll(captor.capture());
        return captor.getValue();
    }

    // Reads a property by name so a renamed getter fails only these tests, not the whole class at compile time.
    private static Object prop(ReconciliationItem item, String name) {
        return new BeanWrapperImpl(item).getPropertyValue(name);
    }

    private static TxResult notApplied() {
        return Arrays.stream(TxResult.values()).filter(r -> r != TxResult.APPLIED).findFirst().orElse(null);
    }

    // ---- Hard Case #7: PayLink FAILED, settlement file says the biller took the money ----

    @Test
    void hardCase7_shouldFlagFailedPaylinkPaymentListedAsPaidInSettlementWithDetailsForSupport() {
        stubRunSave();
        when(paymentLookup.findPaymentsForReconciliation(20L, AUDIT_DATE))
                .thenReturn(List.of(snap(211L, "REF-HC7", "100.00", "FAILED")));

        ReconciliationRun run = reconciliationService.reconcile(20L, AUDIT_DATE, "hc7.csv",
                List.of(new SettlementRecord("REF-HC7", new BigDecimal("100.00"), "PAID")));

        assertEquals(RunStatus.COMPLETED, run.getStatus());
        assertEquals(0, run.getTotalMatched());
        assertEquals(1, run.getTotalDiscrepancies());

        List<ReconciliationItem> items = captureSavedItems();
        assertEquals(1, items.size());
        ReconciliationItem item = items.get(0);
        assertEquals(DiscrepancyType.STATUS_MISMATCH, item.getDiscrepancyType());
        assertEquals("REF-HC7", item.getExternalReference());
        assertEquals(211L, prop(item, "paymentId"));
        assertEquals("FAILED", prop(item, "expectedStatus"));
        assertEquals("PAID", prop(item, "actualStatus"));
        assertEquals(new BigDecimal("100.00"), prop(item, "expectedAmount"));
        assertEquals(new BigDecimal("100.00"), prop(item, "actualAmount"));
        assertEquals(Boolean.FALSE, item.getResolved());

        // Only flagged for support: reconciliation must not auto-complete or refund a FAILED payment.
        verifyNoInteractions(paymentSubmissionTx, paymentOutcomeHandler);
    }

    @Test
    void hardCase7_shouldNotFlagFailedPaylinkPaymentWhenSettlementAlsoReportsFailure() {
        stubRunSave();
        when(paymentLookup.findPaymentsForReconciliation(21L, AUDIT_DATE))
                .thenReturn(List.of(snap(212L, "REF-BOTH-FAILED", "60.00", "FAILED")));

        ReconciliationRun run = reconciliationService.reconcile(21L, AUDIT_DATE, "hc7b.csv",
                List.of(new SettlementRecord("REF-BOTH-FAILED", new BigDecimal("60.00"), "DECLINED")));

        assertEquals(1, run.getTotalMatched());
        assertEquals(0, run.getTotalDiscrepancies());
        verify(itemRepository, never()).saveAll(anyList());
    }

    @Test
    void shouldListOnlyUnresolvedItemsSoSupportSeesFlaggedPayments() {
        ReconciliationRun run = new ReconciliationRun(
                20L, AUDIT_DATE, RunStatus.COMPLETED, 0, 1, "hc7.csv", Instant.now(), Instant.now());
        ReconciliationItem flagged = new ReconciliationItem(
                10L, 211L, "REF-HC7", DiscrepancyType.STATUS_MISMATCH,
                new BigDecimal("100.00"), new BigDecimal("100.00"), "FAILED", "PAID", false, Instant.now());
        when(runRepository.findById(10L)).thenReturn(Optional.of(run));
        when(itemRepository.findByRunIdAndResolved(10L, false)).thenReturn(List.of(flagged));

        List<ReconciliationItem> result = reconciliationService.listItems(10L, true);

        assertEquals(List.of(flagged), result);
        verify(itemRepository, never()).findByRunId(any());
    }

    // ---- Missing payment / UNKNOWN payment discrepancies ----

    @Test
    void shouldRecordMissingInPaylinkWithOnlyBillerSideDetails() {
        stubRunSave();
        when(paymentLookup.findPaymentsForReconciliation(22L, AUDIT_DATE)).thenReturn(List.of());

        ReconciliationRun run = reconciliationService.reconcile(22L, AUDIT_DATE, "miss1.csv",
                List.of(new SettlementRecord("REF-GHOST", new BigDecimal("50.00"), "PAID")));

        assertEquals(0, run.getTotalMatched());
        assertEquals(1, run.getTotalDiscrepancies());
        ReconciliationItem item = captureSavedItems().get(0);
        assertEquals(DiscrepancyType.MISSING_IN_PAYLINK, item.getDiscrepancyType());
        assertEquals("REF-GHOST", item.getExternalReference());
        assertEquals(null, prop(item, "paymentId"));
        assertEquals(null, prop(item, "expectedAmount"));
        assertEquals(new BigDecimal("50.00"), prop(item, "actualAmount"));
        assertEquals(null, prop(item, "expectedStatus"));
        assertEquals("PAID", prop(item, "actualStatus"));
    }

    @Test
    void shouldRecordCompletedPaymentMissingFromSettlementWithoutRefunding() {
        stubRunSave();
        when(paymentLookup.findPaymentsForReconciliation(23L, AUDIT_DATE))
                .thenReturn(List.of(snap(231L, "REF-NOT-SETTLED", "75.00", "COMPLETED")));

        ReconciliationRun run = reconciliationService.reconcile(23L, AUDIT_DATE, "miss2.csv", List.of());

        assertEquals(1, run.getTotalDiscrepancies());
        ReconciliationItem item = captureSavedItems().get(0);
        assertEquals(DiscrepancyType.MISSING_IN_BILLER, item.getDiscrepancyType());
        assertEquals(231L, prop(item, "paymentId"));
        assertEquals(new BigDecimal("75.00"), prop(item, "expectedAmount"));
        assertEquals(null, prop(item, "actualAmount"));
        assertEquals("COMPLETED", prop(item, "expectedStatus"));
        assertEquals(null, prop(item, "actualStatus"));
        verifyNoInteractions(paymentOutcomeHandler);
    }

    @Test
    void shouldFlagUnknownPaymentMissingFromSettlementWhenFailAndRefundIsNotApplied() {
        stubRunSave();
        when(paymentLookup.findPaymentsForReconciliation(24L, AUDIT_DATE))
                .thenReturn(List.of(snap(241L, "PAY-UNK-STUCK", "85.00", "UNKNOWN")));
        when(paymentOutcomeHandler.failAndRefund(
                eq(241L), any(String.class), eq(EnumSet.of(PaymentStatus.UNKNOWN)), eq("RECONCILIATION_NO_PAYMENT")))
                .thenReturn(notApplied());

        ReconciliationRun run = reconciliationService.reconcile(24L, AUDIT_DATE, "miss3.csv", List.of());

        assertEquals(1, run.getTotalDiscrepancies());
        ReconciliationItem item = captureSavedItems().get(0);
        assertEquals(DiscrepancyType.MISSING_IN_BILLER, item.getDiscrepancyType());
        assertEquals("UNKNOWN", prop(item, "expectedStatus"));
    }

    @Test
    void shouldFailAndRefundUnknownPaymentWhenSettlementReportsBillerRefusal() {
        stubRunSave();
        when(paymentLookup.findPaymentsForReconciliation(25L, AUDIT_DATE))
                .thenReturn(List.of(snap(251L, "PAY-UNK-REFUSED", "120.00", "UNKNOWN")));
        when(paymentOutcomeHandler.failAndRefund(
                eq(251L), any(String.class), eq(EnumSet.of(PaymentStatus.UNKNOWN)), eq("RECONCILIATION_REFUSED")))
                .thenReturn(TxResult.APPLIED);

        ReconciliationRun run = reconciliationService.reconcile(25L, AUDIT_DATE, "unk-refused.csv",
                List.of(new SettlementRecord("PAY-UNK-REFUSED", new BigDecimal("120.00"), "REFUSED")));

        assertEquals(1, run.getTotalMatched());
        assertEquals(0, run.getTotalDiscrepancies());
        verify(paymentOutcomeHandler).failAndRefund(
                eq(251L), any(String.class), eq(EnumSet.of(PaymentStatus.UNKNOWN)), eq("RECONCILIATION_REFUSED"));
        verify(paymentSubmissionTx, never()).complete(any(), any(), any(), any());
        verify(itemRepository, never()).saveAll(anyList());
    }

    @Test
    void shouldNotResolveUnknownPaymentWhenSettlementAmountDiffersAndFlagBothMismatches() {
        stubRunSave();
        when(paymentLookup.findPaymentsForReconciliation(26L, AUDIT_DATE))
                .thenReturn(List.of(snap(261L, "PAY-UNK-AMT", "120.00", "UNKNOWN")));

        ReconciliationRun run = reconciliationService.reconcile(26L, AUDIT_DATE, "unk-amt.csv",
                List.of(new SettlementRecord("PAY-UNK-AMT", new BigDecimal("100.00"), "PAID")));

        assertEquals(0, run.getTotalMatched());
        assertEquals(2, run.getTotalDiscrepancies());
        Set<DiscrepancyType> types = captureSavedItems().stream()
                .map(ReconciliationItem::getDiscrepancyType)
                .collect(Collectors.toSet());
        assertEquals(Set.of(DiscrepancyType.AMOUNT_MISMATCH, DiscrepancyType.STATUS_MISMATCH), types);
        // A payment whose amount disagrees must never be auto-completed or auto-refunded.
        verifyNoInteractions(paymentSubmissionTx, paymentOutcomeHandler);
    }

    @Test
    void shouldFlagUnknownPaymentWhenAutoCompletionIsNotApplied() {
        stubRunSave();
        when(paymentLookup.findPaymentsForReconciliation(27L, AUDIT_DATE))
                .thenReturn(List.of(snap(271L, "PAY-UNK-RACE", "40.00", "UNKNOWN")));
        when(paymentSubmissionTx.complete(
                eq(271L), eq("PAY-UNK-RACE"), eq(EnumSet.of(PaymentStatus.UNKNOWN)), eq("RECONCILIATION_CONFIRMED")))
                .thenReturn(notApplied());

        ReconciliationRun run = reconciliationService.reconcile(27L, AUDIT_DATE, "unk-race.csv",
                List.of(new SettlementRecord("PAY-UNK-RACE", new BigDecimal("40.00"), "PAID")));

        assertEquals(0, run.getTotalMatched());
        assertEquals(1, run.getTotalDiscrepancies());
        ReconciliationItem item = captureSavedItems().get(0);
        assertEquals(DiscrepancyType.STATUS_MISMATCH, item.getDiscrepancyType());
        assertEquals("UNKNOWN", prop(item, "expectedStatus"));
        assertEquals("PAID", prop(item, "actualStatus"));
    }

    // ---- Amount mismatch ----

    @Test
    void shouldRecordAmountMismatchItemWithBothAmountsAndOnlyThatDiscrepancy() {
        stubRunSave();
        when(paymentLookup.findPaymentsForReconciliation(28L, AUDIT_DATE))
                .thenReturn(List.of(snap(281L, "REF-AMT-DETAIL", "100.00", "COMPLETED")));

        ReconciliationRun run = reconciliationService.reconcile(28L, AUDIT_DATE, "amt.csv",
                List.of(new SettlementRecord("REF-AMT-DETAIL", new BigDecimal("90.00"), "SUCCESS")));

        assertEquals(0, run.getTotalMatched());
        assertEquals(1, run.getTotalDiscrepancies());
        List<ReconciliationItem> items = captureSavedItems();
        assertEquals(1, items.size());
        ReconciliationItem item = items.get(0);
        assertEquals(DiscrepancyType.AMOUNT_MISMATCH, item.getDiscrepancyType());
        assertEquals(281L, prop(item, "paymentId"));
        assertEquals(new BigDecimal("100.00"), prop(item, "expectedAmount"));
        assertEquals(new BigDecimal("90.00"), prop(item, "actualAmount"));
        assertEquals(Boolean.FALSE, item.getResolved());
    }

    @Test
    void shouldRecordSeparateAmountAndStatusMismatchItemsForTheSamePayment() {
        stubRunSave();
        when(paymentLookup.findPaymentsForReconciliation(29L, AUDIT_DATE))
                .thenReturn(List.of(snap(291L, "REF-BOTH", "100.00", "FAILED")));

        ReconciliationRun run = reconciliationService.reconcile(29L, AUDIT_DATE, "both.csv",
                List.of(new SettlementRecord("REF-BOTH", new BigDecimal("90.00"), "PAID")));

        assertEquals(0, run.getTotalMatched());
        assertEquals(2, run.getTotalDiscrepancies());
        Set<DiscrepancyType> types = captureSavedItems().stream()
                .map(ReconciliationItem::getDiscrepancyType)
                .collect(Collectors.toSet());
        assertEquals(Set.of(DiscrepancyType.AMOUNT_MISMATCH, DiscrepancyType.STATUS_MISMATCH), types);
    }

    // ---- Exact decimal handling (BigDecimal, no floating-point errors) ----

    @Test
    void shouldTreatNumericallyEqualAmountsWithDifferentScaleAsMatching() {
        stubRunSave();
        when(paymentLookup.findPaymentsForReconciliation(30L, AUDIT_DATE))
                .thenReturn(List.of(
                        new ReconciliationPaymentLookup.PaymentSnapshot(
                                301L, "REF-S1", new BigDecimal("100.0"), "COMPLETED"),
                        new ReconciliationPaymentLookup.PaymentSnapshot(
                                302L, "REF-S2", new BigDecimal("250"), "COMPLETED"),
                        new ReconciliationPaymentLookup.PaymentSnapshot(
                                303L, "REF-S3", new BigDecimal("1E+2"), "COMPLETED")));

        ReconciliationRun run = reconciliationService.reconcile(30L, AUDIT_DATE, "scale.csv", List.of(
                new SettlementRecord("REF-S1", new BigDecimal("100"), "COMPLETED"),
                new SettlementRecord("REF-S2", new BigDecimal("250.000"), "COMPLETED"),
                new SettlementRecord("REF-S3", new BigDecimal("100.00"), "COMPLETED")));

        assertEquals(3, run.getTotalMatched());
        assertEquals(0, run.getTotalDiscrepancies());
        verify(itemRepository, never()).saveAll(anyList());
    }

    @Test
    void shouldMatchAmountsThatWouldNotAddUpExactlyAsDoubles() {
        stubRunSave();
        BigDecimal paylinkAmount = new BigDecimal("0.1").add(new BigDecimal("0.2"));
        when(paymentLookup.findPaymentsForReconciliation(31L, AUDIT_DATE))
                .thenReturn(List.of(new ReconciliationPaymentLookup.PaymentSnapshot(
                        311L, "REF-0.3", paylinkAmount, "COMPLETED")));

        ReconciliationRun run = reconciliationService.reconcile(31L, AUDIT_DATE, "double.csv",
                List.of(new SettlementRecord("REF-0.3", new BigDecimal("0.30"), "COMPLETED")));

        assertEquals(1, run.getTotalMatched());
        assertEquals(0, run.getTotalDiscrepancies());
    }

    @Test
    void shouldDetectOneCentDifferenceAndKeepExactAmountsOnTheItem() {
        stubRunSave();
        when(paymentLookup.findPaymentsForReconciliation(32L, AUDIT_DATE))
                .thenReturn(List.of(snap(321L, "REF-1C", "100.00", "COMPLETED")));

        ReconciliationRun run = reconciliationService.reconcile(32L, AUDIT_DATE, "cent.csv",
                List.of(new SettlementRecord("REF-1C", new BigDecimal("100.01"), "COMPLETED")));

        assertEquals(0, run.getTotalMatched());
        assertEquals(1, run.getTotalDiscrepancies());
        ReconciliationItem item = captureSavedItems().get(0);
        assertEquals(DiscrepancyType.AMOUNT_MISMATCH, item.getDiscrepancyType());
        assertEquals(new BigDecimal("100.00"), prop(item, "expectedAmount"));
        assertEquals(new BigDecimal("100.01"), prop(item, "actualAmount"));
    }

    @Test
    void shouldNotLosePrecisionOnAmountsLargerThanADoubleCanRepresent() {
        stubRunSave();
        when(paymentLookup.findPaymentsForReconciliation(33L, AUDIT_DATE))
                .thenReturn(List.of(
                        snap(331L, "REF-BIG-OK", "12345678901234567.89", "COMPLETED"),
                        snap(332L, "REF-BIG-OFF", "12345678901234567.89", "COMPLETED")));

        ReconciliationRun run = reconciliationService.reconcile(33L, AUDIT_DATE, "big.csv", List.of(
                new SettlementRecord("REF-BIG-OK", new BigDecimal("12345678901234567.89"), "COMPLETED"),
                new SettlementRecord("REF-BIG-OFF", new BigDecimal("12345678901234567.88"), "COMPLETED")));

        // As doubles both pairs would compare equal; with BigDecimal only the first one matches.
        assertEquals(1, run.getTotalMatched());
        assertEquals(1, run.getTotalDiscrepancies());
        ReconciliationItem item = captureSavedItems().get(0);
        assertEquals(DiscrepancyType.AMOUNT_MISMATCH, item.getDiscrepancyType());
        assertEquals("REF-BIG-OFF", item.getExternalReference());
        assertEquals(new BigDecimal("12345678901234567.89"), prop(item, "expectedAmount"));
        assertEquals(new BigDecimal("12345678901234567.88"), prop(item, "actualAmount"));
    }

    @Test
    void shouldStoreDiscrepancyAmountsNormalizedToTwoDecimals() {
        stubRunSave();
        when(paymentLookup.findPaymentsForReconciliation(34L, AUDIT_DATE))
                .thenReturn(List.of(snap(341L, "REF-NORM", "100", "COMPLETED")));

        reconciliationService.reconcile(34L, AUDIT_DATE, "norm.csv",
                List.of(new SettlementRecord("REF-NORM", new BigDecimal("90.5"), "COMPLETED")));

        ReconciliationItem item = captureSavedItems().get(0);
        assertEquals(new BigDecimal("100.00"), prop(item, "expectedAmount"));
        assertEquals(new BigDecimal("90.50"), prop(item, "actualAmount"));
    }

    @Test
    void shouldParseCsvAmountsAsExactBigDecimalsWithoutFloatingPointConversion() {
        List<SettlementRecord> records = reconciliationService.parseSettlementCsv(
                "biller_reference,amount,status\nR1,19.99,PAID\nR2,0.10,SUCCESS\nR3,12345678901234567.89,PAID\n");

        assertEquals(3, records.size());
        assertEquals(new BigDecimal("19.99"), records.get(0).amount());
        assertEquals(new BigDecimal("0.10"), records.get(1).amount());
        assertEquals(new BigDecimal("12345678901234567.89"), records.get(2).amount());
    }

    @Test
    void shouldRejectCsvLinesWithNonNumericAmountOrMissingColumns() {
        assertThrows(PaylinkException.class,
                () -> reconciliationService.parseSettlementCsv("R1,abc,PAID"));
        assertThrows(PaylinkException.class,
                () -> reconciliationService.parseSettlementCsv("R1,10.00"));
    }

    @Test
    void shouldFlagAmountMismatchEndToEndWhenSettlementArrivesAsCsv() {
        stubRunSave();
        when(paymentLookup.findPaymentsForReconciliation(35L, AUDIT_DATE))
                .thenReturn(List.of(snap(351L, "REF-CSV-AMT", "100.00", "COMPLETED")));

        ReconciliationRun run = reconciliationService.reconcileCsv(35L, AUDIT_DATE, "csv-amt.csv",
                "biller_reference,amount,status\nREF-CSV-AMT,100.01,PAID\n");

        assertEquals(0, run.getTotalMatched());
        assertEquals(1, run.getTotalDiscrepancies());
        ReconciliationItem item = captureSavedItems().get(0);
        assertEquals(DiscrepancyType.AMOUNT_MISMATCH, item.getDiscrepancyType());
        assertEquals(new BigDecimal("100.01"), prop(item, "actualAmount"));
    }
}
