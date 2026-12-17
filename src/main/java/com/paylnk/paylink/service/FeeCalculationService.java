package com.paylnk.paylink.service;

import com.paylnk.paylink.config.FeeAndCommissionProperties;
import com.paylnk.paylink.domain.enums.FeeType;
import com.paylnk.paylink.dto.FeeCalculationRequest;
import com.paylnk.paylink.dto.FeeTierDto;
import com.paylnk.paylink.service.fee.FeeCalculatorService;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

// Config-driven facade: maps a biller category to the default rules in application properties and delegates
// the actual calculation (Strategy pattern + promotion) to FeeCalculatorService, so there is a single fee engine.
@Service
public class FeeCalculationService {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final FeeAndCommissionProperties properties;
    private final FeeCalculatorService calculator;

    public FeeCalculationService(FeeAndCommissionProperties properties, FeeCalculatorService calculator) {
        this.properties = properties;
        this.calculator = calculator;
    }

    public BigDecimal calculateFee(String serviceOrBillerCategory,
            String billerCode,
            BigDecimal amount,
            Instant atTime) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Amount must be non-negative");
        }

        Instant timestamp = atTime != null ? atTime : Instant.now();
        String category = serviceOrBillerCategory != null
                ? serviceOrBillerCategory.trim().toUpperCase(Locale.ROOT)
                : "";

        FeeType type = FeeType.FIXED;
        BigDecimal feeValue = properties.getFixedUtilityFee();
        BigDecimal minFee = null;
        List<FeeTierDto> tiers = List.of();

        if ("MOBILE_TOPUP".equals(category) || "MOBILE".equals(category)) {
            type = FeeType.PERCENTAGE;
            // properties hold a fraction (0.015); the percentage strategy expects percent (1.5)
            feeValue = properties.getMobilePercentage().multiply(HUNDRED);
            minFee = properties.getMobileMinFee();
        } else if ("INTERNET".equals(category)) {
            type = FeeType.TIERED;
            feeValue = null;
            tiers = List.of(
                    new FeeTierDto(1, properties.getInternetThreshold(), properties.getInternetLowFee()),
                    new FeeTierDto(2, null, properties.getInternetHighFee()));
        }

        FeeCalculationRequest request = new FeeCalculationRequest(
                null,
                null,
                amount,
                type,
                feeValue,
                minFee,
                tiers,
                isPromotionActive(billerCode, timestamp),
                null,
                null,
                timestamp);

        return calculator.calculate(request).feeAmount();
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
