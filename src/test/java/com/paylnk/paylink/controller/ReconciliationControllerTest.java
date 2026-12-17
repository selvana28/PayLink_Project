package com.paylnk.paylink.controller;

import com.paylnk.paylink.domain.entity.ReconciliationItem;
import com.paylnk.paylink.domain.entity.ReconciliationRun;
import com.paylnk.paylink.domain.enums.DiscrepancyType;
import com.paylnk.paylink.domain.enums.RunStatus;
import com.paylnk.paylink.dto.AdminActionRequest;
import com.paylnk.paylink.dto.ReconciliationRunRequest;
import com.paylnk.paylink.service.ReconciliationService;
import com.paylnk.paylink.service.SettlementRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReconciliationControllerTest {

    @Mock
    private ReconciliationService reconciliationService;

    @InjectMocks
    private ReconciliationController controller;

    @Test
    void shouldRunReconciliationFromCsvWhenCsvContentProvided() {
        LocalDate date = LocalDate.of(2026, 12, 17);
        ReconciliationRun expected = new ReconciliationRun(
                1L, date, RunStatus.COMPLETED, 2, 0, "file.csv", Instant.now(), Instant.now());
        when(reconciliationService.reconcileCsv(1L, date, "file.csv", "ref,amount,status\nR1,10,PAID"))
                .thenReturn(expected);

        ResponseEntity<ReconciliationRun> response = controller.runReconciliation(
                new ReconciliationRunRequest(1L, date, "file.csv", null, "ref,amount,status\nR1,10,PAID"));

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        assertEquals(expected, response.getBody());
    }

    @Test
    void shouldRunReconciliationFromRecordsAndResolveItem() {
        LocalDate date = LocalDate.of(2026, 12, 17);
        List<SettlementRecord> records = List.of(new SettlementRecord("R1", new BigDecimal("10.00"), "PAID"));
        ReconciliationRun expected = new ReconciliationRun(
                1L, date, RunStatus.COMPLETED, 1, 0, "run.json", Instant.now(), Instant.now());
        when(reconciliationService.reconcile(1L, date, "run.json", records)).thenReturn(expected);

        ResponseEntity<ReconciliationRun> runRes = controller.runReconciliation(
                new ReconciliationRunRequest(1L, date, "run.json", records, null));
        assertEquals(HttpStatus.CREATED, runRes.getStatusCode());

        ReconciliationItem item = new ReconciliationItem(
                1L, 10L, "R1", DiscrepancyType.STATUS_MISMATCH,
                new BigDecimal("10.00"), new BigDecimal("10.00"), "FAILED", "COMPLETED", true, Instant.now());
        when(reconciliationService.resolveDiscrepancy(5L, 9L, "Checked with biller")).thenReturn(item);

        ResponseEntity<ReconciliationItem> resolveRes = controller.resolveItem(
                5L, new AdminActionRequest(9L, "Checked with biller"));
        assertEquals(HttpStatus.OK, resolveRes.getStatusCode());
        assertEquals(true, resolveRes.getBody().getResolved());
        verify(reconciliationService).resolveDiscrepancy(5L, 9L, "Checked with biller");
    }
}
