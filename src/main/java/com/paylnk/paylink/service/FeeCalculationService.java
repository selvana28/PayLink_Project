package com.paylnk.paylink.service;

import com.paylnk.paylink.config.FeeAndCommissionProperties;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Locale;

@Service
public class FeeCalculationService {

    private final FeeAndCommissionProperties properties;

    public FeeCalculationService(FeeAndCommissionProperties properties) {
        this.properties = properties;
    }

    public BigDecimal calculateFee(String serviceOrBillerCategory,
            String billerCode,
            BigDecimal amount,
            Instant atTime) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Amount must be non-negative");
        }

        Instant timestamp = atTime != null ? atTime : Instant.now();
        if (isPromotionActive(billerCode, timestamp)) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }

        String normalized = serviceOrBillerCategory != null
                ? serviceOrBillerCategory.trim().toUpperCase(Locale.ROOT)
                : "";

        BigDecimal fee;
        if ("ELECTRICITY".equals(normalized) || "WATER".equals(normalized)) {
            fee = properties.getFixedUtilityFee();
        } else if ("MOBILE_TOPUP".equals(normalized) || "MOBILE".equals(normalized)) {
            BigDecimal percentageFee = amount.multiply(properties.getMobilePercentage())
                    .setScale(2, RoundingMode.HALF_UP);
            fee = percentageFee.max(properties.getMobileMinFee());
        } else if ("INTERNET".equals(normalized)) {
            if (amount.compareTo(properties.getInternetThreshold()) <= 0) {
                fee = properties.getInternetLowFee();
            } else {
                fee = properties.getInternetHighFee();
            }
        } else {
            fee = properties.getFixedUtilityFee();
        }

        return fee.setScale(2, RoundingMode.HALF_UP);
    }

    public boolean isPromotionActive(String billerCode, Instant atTime) {
        FeeAndCommissionProperties.PromotionConfig promo = properties.getPromotion();
        if (promo == null || !promo.isEnabled() || billerCode == null || promo.getBillerCode() == null) {
            return false;
        }
        if (!promo.getBillerCode().trim().equalsIgnoreCase(billerCode.trim())) {
            return false;
        }
        Instant effectiveTime = atTime != null ? atTime : Instant.now();
        boolean afterStart = promo.getStartAt() == null || !effectiveTime.isBefore(promo.getStartAt());
        boolean beforeEnd = promo.getEndAt() == null || !effectiveTime.isAfter(promo.getEndAt());
        return afterStart && beforeEnd;
    }
}