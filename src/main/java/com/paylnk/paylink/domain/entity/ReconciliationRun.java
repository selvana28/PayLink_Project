package com.paylnk.paylink.domain.entity;

import com.paylnk.paylink.domain.enums.RunStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "reconciliation_runs")
public class ReconciliationRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "biller_id", nullable = false)
    private Long billerId;

    @Column(name = "settlement_date", nullable = false)
    private LocalDate runDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private RunStatus status;

    @Column(name = "total_matched", nullable = false)
    private Integer totalMatched = 0;

    @Column(name = "total_discrepancies", nullable = false)
    private Integer totalDiscrepancies = 0;

    @Column(name = "file_name", nullable = false, length = 200)
    private String fileReference;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant startedAt;

    // No column for this in V5 / ER diagram: kept in memory only for the current run
    @Transient
    private Instant completedAt;

    protected ReconciliationRun() {
    }

    public ReconciliationRun(Long billerId,
            LocalDate runDate,
            RunStatus status,
            Integer totalMatched,
            Integer totalDiscrepancies,
            String fileReference,
            Instant startedAt,
            Instant completedAt) {
        this.billerId = billerId;
        this.runDate = runDate;
        this.status = status;
        this.totalMatched = totalMatched != null ? totalMatched : 0;
        this.totalDiscrepancies = totalDiscrepancies != null ? totalDiscrepancies : 0;
        this.fileReference = fileReference;
        this.startedAt = startedAt != null ? startedAt : Instant.now();
        this.completedAt = completedAt;
    }

    public Long getId() {
        return id;
    }

    public Long getBillerId() {
        return billerId;
    }

    public LocalDate getRunDate() {
        return runDate;
    }

    public RunStatus getStatus() {
        return status;
    }

    public void setStatus(RunStatus status) {
        this.status = status;
    }

    public Integer getTotalMatched() {
        return totalMatched;
    }

    public void setTotalMatched(Integer totalMatched) {
        this.totalMatched = totalMatched;
    }

    public Integer getTotalDiscrepancies() {
        return totalDiscrepancies;
    }

    public void setTotalDiscrepancies(Integer totalDiscrepancies) {
        this.totalDiscrepancies = totalDiscrepancies;
    }

    public String getFileReference() {
        return fileReference;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(Instant completedAt) {
        this.completedAt = completedAt;
    }
}