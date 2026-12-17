package com.paylnk.paylink.service;

import com.paylnk.paylink.config.FeeAndCommissionProperties;
import com.paylnk.paylink.service.fee.DefaultFeeCalculatorService;
import com.paylnk.paylink.service.fee.FeeCalculatorService;
import com.paylnk.paylink.service.fee.FixedFeeStrategy;
import com.paylnk.paylink.service.fee.PercentageFeeStrategy;
import com.paylnk.paylink.service.fee.TieredFeeStrategy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FeeCalculationServiceTest {

    private FeeAndCommissionProperties properties;
    private FeeCalculationService feeCalculationService;

    @BeforeEach
    void setUp() {
        properties = new FeeAndCommissionProperties();
        FeeCalculatorService calculator = new DefaultFeeCalculatorService(
                List.of(new FixedFeeStrategy(), new PercentageFeeStrategy(), new TieredFeeStrategy()),
                new CommissionService(properties));
        feeCalculationService = new FeeCalculationService(properties, calculator);
    }

    @Test
    void shouldReturnFixedUtilityFeeRegardlessOfAmount() {
        Instant now = Instant.parse("2026-12-17T10:00:00Z");

        BigDecimal smallBillFee = feeCalculationService.calculateFee(
                "ELECTRICITY", "ELEC_01", new BigDecimal("150.00"), now);
        BigDecimal largeBillFee = feeCalculationService.calculateFee(
                "WATER", "WATER_01", new BigDecimal("950.75"), now);

        assertEquals(0, new BigDecimal("2.50").compareTo(smallBillFee));
        assertEquals(0, new BigDecimal("2.50").compareTo(largeBillFee));
    }

    @Test
    void shouldApplyMinimumFeeForSmallMobileTopupAndPercentageForLargerAmounts() {
        Instant now = Instant.parse("2026-12-17T10:00:00Z");

        BigDecimal minFee = feeCalculationService.calculateFee(
                "MOBILE_TOPUP", "VODAFONE", new BigDecimal("30.00"), now);
        assertEquals(0, new BigDecimal("1.00").compareTo(minFee));

        BigDecimal percentageFee = feeCalculationService.calculateFee(
                "MOBILE_TOPUP", "VODAFONE", new BigDecimal("500.00"), now);
        assertEquals(0, new BigDecimal("7.50").compareTo(percentageFee));
    }

    @Test
    void shouldRoundHalfUpOnMobileTopupCalculation() {
        Instant now = Instant.parse("2026-12-17T10:00:00Z");

        BigDecimal roundedDown = feeCalculationService.calculateFee(
                "MOBILE_TOPUP", "WE", new BigDecimal("233.34"), now);
        assertEquals(0, new BigDecimal("3.50").compareTo(roundedDown));

        BigDecimal roundedUp = feeCalculationService.calculateFee(
                "MOBILE_TOPUP", "WE", new BigDecimal("233.67"), now);
        assertEquals(0, new BigDecimal("3.51").compareTo(roundedUp));
    }

    @Test
    void shouldApplyTieredInternetFeeAtThresholdAndAbove() {
        Instant now = Instant.parse("2026-12-17T10:00:00Z");

        BigDecimal atBoundary = feeCalculationService.calculateFee(
                "INTERNET", "ISP_01", new BigDecimal("200.00"), now);
        BigDecimal aboveBoundary = feeCalculationService.calculateFee(
                "INTERNET", "ISP_01", new BigDecimal("200.01"), now);

        assertEquals(0, new BigDecimal("2.00").compareTo(atBoundary));
        assertEquals(0, new BigDecimal("4.00").compareTo(aboveBoundary));
    }

    @Test
    void shouldSetFeeToZeroDuringActivePromotionWindowForMatchingBiller() {
        Instant start = Instant.parse("2026-12-01T00:00:00Z");
        Instant end = Instant.parse("2026-12-31T23:59:59Z");
        Instant duringPromo = Instant.parse("2026-12-17T12:00:00Z");
        Instant outsidePromo = Instant.parse("2027-01-05T12:00:00Z");

        FeeAndCommissionProperties.PromotionConfig promo = new FeeAndCommissionProperties.PromotionConfig();
        promo.setEnabled(true);
        promo.setBillerCode("ELEC_01");
        promo.setStartAt(start);
        promo.setEndAt(end);
        properties.setPromotion(promo);

        assertEquals(0, BigDecimal.ZERO.compareTo(
                feeCalculationService.calculateFee("ELECTRICITY", "ELEC_01", new BigDecimal("500.00"), duringPromo)));
        assertEquals(0, new BigDecimal("2.50").compareTo(
                feeCalculationService.calculateFee("ELECTRICITY", "ELEC_01", new BigDecimal("500.00"), outsidePromo)));
        assertEquals(0, new BigDecimal("2.50").compareTo(
                feeCalculationService.calculateFee("ELECTRICITY", "OTHER_BILLER", new BigDecimal("500.00"),
                        duringPromo)));
    }

    @Test
    void shouldThrowExceptionWhenAmountIsNegative() {
        assertThrows(IllegalArgumentException.class, () -> feeCalculationService.calculateFee("ELECTRICITY", "ELEC_01",
                new BigDecimal("-10.00"), Instant.now()));
    }
}