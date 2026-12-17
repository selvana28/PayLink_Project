package com.paylnk.paylink.controller;

import com.paylnk.paylink.domain.entity.ReconciliationItem;
import com.paylnk.paylink.domain.entity.ReconciliationRun;
import com.paylnk.paylink.dto.AdminActionRequest;
import com.paylnk.paylink.dto.ReconciliationRunRequest;
import com.paylnk.paylink.service.ReconciliationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1/reconciliation")
public class ReconciliationController {

    private final ReconciliationService reconciliationService;

    public ReconciliationController(ReconciliationService reconciliationService) {
        this.reconciliationService = reconciliationService;
    }

    @PostMapping("/runs")
    public ResponseEntity<ReconciliationRun> runReconciliation(@Valid @RequestBody ReconciliationRunRequest request) {
        ReconciliationRun run = (request.csvContent() != null && !request.csvContent().isBlank())
                ? reconciliationService.reconcileCsv(
                        request.billerId(), request.runDate(), request.fileName(), request.csvContent())
                : reconciliationService.reconcile(
                        request.billerId(), request.runDate(), request.fileName(), request.records());
        return ResponseEntity.status(HttpStatus.CREATED).body(run);
    }

    @GetMapping("/runs")
    public ResponseEntity<List<ReconciliationRun>> listRuns(
            @RequestParam(required = false) Long billerId,
            @RequestParam(required = false) LocalDate runDate) {
        return ResponseEntity.ok(reconciliationService.listRuns(billerId, runDate));
    }

    @GetMapping("/runs/{runId}")
    public ResponseEntity<ReconciliationRun> getRun(@PathVariable Long runId) {
        return ResponseEntity.ok(reconciliationService.getRun(runId));
    }

    @GetMapping("/runs/{runId}/items")
    public ResponseEntity<List<ReconciliationItem>> listItems(
            @PathVariable Long runId,
            @RequestParam(defaultValue = "false") boolean unresolvedOnly) {
        return ResponseEntity.ok(reconciliationService.listItems(runId, unresolvedOnly));
    }

    @PostMapping("/items/{itemId}/resolve")
    public ResponseEntity<ReconciliationItem> resolveItem(
            @PathVariable Long itemId,
            @RequestBody AdminActionRequest request) {
        return ResponseEntity.ok(reconciliationService.resolveDiscrepancy(
                itemId, request.actorAccountId(), request.reason()));
    }
}
