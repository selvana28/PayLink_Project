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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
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
}
