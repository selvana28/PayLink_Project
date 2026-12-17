package com.paylnk.paylink.domain.entity;

import com.paylnk.paylink.domain.enums.DiscrepancyType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "reconciliation_items")
public class ReconciliationItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "run_id", nullable = false)
    private Long runId;

    @Column(name = "payment_id")
    private Long paymentId;

    @Column(name = "external_reference", length = 120)
    private String externalReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "discrepancy_type", nullable = false, length = 30)
    private DiscrepancyType discrepancyType;

    @Column(name = "expected_amount", precision = 19, scale = 2)
    private BigDecimal expectedAmount;

    @Column(name = "actual_amount", precision = 19, scale = 2)
    private BigDecimal actualAmount;

    @Column(name = "expected_status", length = 40)
    private String expectedStatus;

    @Column(name = "actual_status", length = 40)
    private String actualStatus;

    @Column(name = "resolved", nullable = false)
    private Boolean resolved = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ReconciliationItem() {
    }

    public ReconciliationItem(Long runId,
            Long paymentId,
            String externalReference,
            DiscrepancyType discrepancyType,
            BigDecimal expectedAmount,
            BigDecimal actualAmount,
            String expectedStatus,
            String actualStatus,
            Boolean resolved,
            Instant createdAt) {
        this.runId = runId;
        this.paymentId = paymentId;
        this.externalReference = externalReference;
        this.discrepancyType = discrepancyType;
        this.expectedAmount = expectedAmount;
        this.actualAmount = actualAmount;
        this.expectedStatus = expectedStatus;
        this.actualStatus = actualStatus;
        this.resolved = resolved != null ? resolved : false;
        this.createdAt = createdAt != null ? createdAt : Instant.now();
    }

    public Long getId() {
        return id;
    }

    public Long getRunId() {
        return runId;
    }

    public Long getPaymentId() {
        return paymentId;
    }

    public String getExternalReference() {
        return externalReference;
    }

    public DiscrepancyType getDiscrepancyType() {
        return discrepancyType;
    }

    public BigDecimal getExpectedAmount() {
        return expectedAmount;
    }

    public BigDecimal getActualAmount() {
        return actualAmount;
    }

    public String getExpectedStatus() {
        return expectedStatus;
    }

    public String getActualStatus() {
        return actualStatus;
    }

    public Boolean getResolved() {
        return resolved;
    }

    public void setResolved(Boolean resolved) {
        this.resolved = resolved;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}