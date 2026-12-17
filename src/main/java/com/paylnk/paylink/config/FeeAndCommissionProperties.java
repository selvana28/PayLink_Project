package com.paylnk.paylink.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;

@Component
@ConfigurationProperties(prefix = "paylink.fees")
public class FeeAndCommissionProperties {

    private BigDecimal fixedUtilityFee = new BigDecimal("2.50");
    private BigDecimal mobilePercentage = new BigDecimal("0.015");
    private BigDecimal mobileMinFee = new BigDecimal("1.00");
    private BigDecimal internetThreshold = new BigDecimal("200.00");
    private BigDecimal internetLowFee = new BigDecimal("2.00");
    private BigDecimal internetHighFee = new BigDecimal("4.00");
    private BigDecimal agentCommissionRate = new BigDecimal("0.40");

    private PromotionConfig promotion = new PromotionConfig();

    public BigDecimal getFixedUtilityFee() {
        return fixedUtilityFee;
    }

    public void setFixedUtilityFee(BigDecimal fixedUtilityFee) {
        this.fixedUtilityFee = fixedUtilityFee;
    }

    public BigDecimal getMobilePercentage() {
        return mobilePercentage;
    }

    public void setMobilePercentage(BigDecimal mobilePercentage) {
        this.mobilePercentage = mobilePercentage;
    }

    public BigDecimal getMobileMinFee() {
        return mobileMinFee;
    }

    public void setMobileMinFee(BigDecimal mobileMinFee) {
        this.mobileMinFee = mobileMinFee;
    }

    public BigDecimal getInternetThreshold() {
        return internetThreshold;
    }

    public void setInternetThreshold(BigDecimal internetThreshold) {
        this.internetThreshold = internetThreshold;
    }

    public BigDecimal getInternetLowFee() {
        return internetLowFee;
    }

    public void setInternetLowFee(BigDecimal internetLowFee) {
        this.internetLowFee = internetLowFee;
    }

    public BigDecimal getInternetHighFee() {
        return internetHighFee;
    }

    public void setInternetHighFee(BigDecimal internetHighFee) {
        this.internetHighFee = internetHighFee;
    }

    public BigDecimal getAgentCommissionRate() {
        return agentCommissionRate;
    }

    public void setAgentCommissionRate(BigDecimal agentCommissionRate) {
        this.agentCommissionRate = agentCommissionRate;
    }

    public PromotionConfig getPromotion() {
        return promotion;
    }

    public void setPromotion(PromotionConfig promotion) {
        this.promotion = promotion;
    }

    public static class PromotionConfig {
        private boolean enabled = false;
        private String billerCode;
        private Instant startAt;
        private Instant endAt;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getBillerCode() {
            return billerCode;
        }

        public void setBillerCode(String billerCode) {
            this.billerCode = billerCode;
        }

        public Instant getStartAt() {
            return startAt;
        }

        public void setStartAt(Instant startAt) {
            this.startAt = startAt;
        }

        public Instant getEndAt() {
            return endAt;
        }

        public void setEndAt(Instant endAt) {
            this.endAt = endAt;
        }
    }
}