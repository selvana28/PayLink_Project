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
import jakarta.persistence.Transient;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "reconciliation_items")
public class ReconciliationItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "reconciliation_run_id", nullable = false)
    private Long runId;

    @Column(name = "payment_id")
    private Long paymentId;

    @Column(name = "biller_reference", length = 120)
    private String externalReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "discrepancy_type", nullable = false, length = 40)
    private DiscrepancyType discrepancyType;

    @Column(name = "system_amount", precision = 18, scale = 2)
    private BigDecimal expectedAmount;

    @Column(name = "biller_amount", precision = 18, scale = 2)
    private BigDecimal actualAmount;

    @Column(name = "paylink_status", length = 20)
    private String expectedStatus;

    @Column(name = "biller_status", length = 30)
    private String actualStatus;

    @Column(name = "resolved", nullable = false)
    private Boolean resolved = false;

    // reconciliation_items has no created_at column in V5 / ER diagram
    @Transient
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