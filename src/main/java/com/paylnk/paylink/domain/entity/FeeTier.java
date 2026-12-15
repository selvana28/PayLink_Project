package com.paylnk.paylink.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;

// Tier rule for tiered fee services
@Entity
@Table(name = "fee_tiers")
public class FeeTier {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "biller_service_id", nullable = false)
    private Long billerServiceId;

    @Column(name = "tier_order", nullable = false)
    private Integer tierOrder;

    @Column(name = "max_amount_threshold", precision = 18, scale = 2)
    private BigDecimal maxAmountThreshold;

    @Column(name = "tier_fee", nullable = false, precision = 18, scale = 2)
    private BigDecimal tierFee;

    public Long getId() {
        return id;
    }

    public Long getBillerServiceId() {
        return billerServiceId;
    }

    public void setBillerServiceId(Long billerServiceId) {
        this.billerServiceId = billerServiceId;
    }

    public Integer getTierOrder() {
        return tierOrder;
    }

    public void setTierOrder(Integer tierOrder) {
        this.tierOrder = tierOrder;
    }

    public BigDecimal getMaxAmountThreshold() {
        return maxAmountThreshold;
    }

    public void setMaxAmountThreshold(BigDecimal maxAmountThreshold) {
        this.maxAmountThreshold = maxAmountThreshold;
    }

    public BigDecimal getTierFee() {
        return tierFee;
    }

    public void setTierFee(BigDecimal tierFee) {
        this.tierFee = tierFee;
    }
}