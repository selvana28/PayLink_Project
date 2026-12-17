package com.paylnk.paylink.service.fee;

import com.paylnk.paylink.config.FeeAndCommissionProperties;
import com.paylnk.paylink.domain.enums.FeeType;
import com.paylnk.paylink.dto.FeeCalculationRequest;
import com.paylnk.paylink.dto.FeeCalculationResult;
import com.paylnk.paylink.dto.FeeTierDto;
import com.paylnk.paylink.service.CommissionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FeeCalculatorServiceTest {

    private FeeCalculatorService feeCalculatorService;

    @BeforeEach
    void setUp() {
        List<FeeCalculationStrategy> strategies = List.of(
                new FixedFeeStrategy(),
                new PercentageFeeStrategy(),
                new TieredFeeStrategy());
        feeCalculatorService = new DefaultFeeCalculatorService(
                strategies,
                new CommissionService(new FeeAndCommissionProperties()));
    }

    @Test
    void shouldCalculateFixedFeeWithoutAgent() {
        // Fixed fee on bill without agent
        FeeCalculationRequest request = new FeeCalculationRequest(
                1L,
                null,
                new BigDecimal("350.00"),
                FeeType.FIXED,
                new BigDecimal("2.50"),
                null,
                List.of(),
                false,
                null,
                null,
                Instant.parse("2026-12-16T10:00:00Z"));

        FeeCalculationResult result = feeCalculatorService.calculate(request);

        assertEquals(new BigDecimal("350.00"), result.billAmount());
        assertEquals(new BigDecimal("2.50"), result.feeAmount());
        assertEquals(new BigDecimal("0.00"), result.commissionAmount());
        assertEquals(new BigDecimal("352.50"), result.totalAmount());
        assertFalse(result.promotionApplied());
    }

    @Test
    void shouldApplyMinimumFeeWhenPercentageIsBelowFloor() {
        // Percentage result below minimum floor
        FeeCalculationRequest request = new FeeCalculationRequest(
                2L,
                null,
                new BigDecimal("40.00"),
                FeeType.PERCENTAGE,
                new BigDecimal("1.50"),
                new BigDecimal("1.00"),
                List.of(),
                false,
                null,
                null,
                Instant.parse("2026-12-16T10:00:00Z"));

        FeeCalculationResult result = feeCalculatorService.calculate(request);

        assertEquals(new BigDecimal("1.00"), result.feeAmount());
        assertEquals(new BigDecimal("41.00"), result.totalAmount());
    }

    @Test
    void shouldCalculatePercentageFeeAboveFloor() {
        // Percentage result above minimum floor
        FeeCalculationRequest request = new FeeCalculationRequest(
                2L,
                null,
                new BigDecimal("200.00"),
                FeeType.PERCENTAGE,
                new BigDecimal("1.50"),
                new BigDecimal("1.00"),
                List.of(),
                false,
                null,
                null,
                Instant.parse("2026-12-16T10:00:00Z"));

        FeeCalculationResult result = feeCalculatorService.calculate(request);

        assertEquals(new BigDecimal("3.00"), result.feeAmount());
        assertEquals(new BigDecimal("203.00"), result.totalAmount());
    }

    @Test
    void shouldCalculateTieredFeeAtAndAboveBoundary() {
        // Tier boundary check
        List<FeeTierDto> tiers = List.of(
                new FeeTierDto(1, new BigDecimal("200.00"), new BigDecimal("2.00")),
                new FeeTierDto(2, null, new BigDecimal("4.00")));

        FeeCalculationRequest atBoundary = new FeeCalculationRequest(
                3L, null, new BigDecimal("200.00"), FeeType.TIERED,
                BigDecimal.ZERO, null, tiers, false, null, null, Instant.now());
        FeeCalculationRequest aboveBoundary = new FeeCalculationRequest(
                3L, null, new BigDecimal("200.01"), FeeType.TIERED,
                BigDecimal.ZERO, null, tiers, false, null, null, Instant.now());

        assertEquals(new BigDecimal("2.00"), feeCalculatorService.calculate(atBoundary).feeAmount());
        assertEquals(new BigDecimal("4.00"), feeCalculatorService.calculate(aboveBoundary).feeAmount());
    }

    @Test
    void shouldCalculateFortyPercentAgentCommission() {
        // Agent commission is 40% of fee
        FeeCalculationRequest request = new FeeCalculationRequest(
                1L,
                99L,
                new BigDecimal("100.00"),
                FeeType.FIXED,
                new BigDecimal("2.50"),
                null,
                List.of(),
                false,
                null,
                null,
                Instant.now());

        FeeCalculationResult result = feeCalculatorService.calculate(request);

        assertEquals(new BigDecimal("2.50"), result.feeAmount());
        assertEquals(new BigDecimal("1.00"), result.commissionAmount());
        assertEquals(new BigDecimal("102.50"), result.totalAmount());
    }

    @Test
    void shouldWaiveFeeAndCommissionDuringActivePromotion() {
        // Active promotion waives fee and commission
        Instant now = Instant.parse("2026-12-16T12:00:00Z");
        FeeCalculationRequest request = new FeeCalculationRequest(
                1L,
                99L,
                new BigDecimal("100.00"),
                FeeType.FIXED,
                new BigDecimal("2.50"),
                null,
                List.of(),
                true,
                Instant.parse("2026-12-15T00:00:00Z"),
                Instant.parse("2026-12-20T00:00:00Z"),
                now);

        FeeCalculationResult result = feeCalculatorService.calculate(request);

        assertEquals(new BigDecimal("0.00"), result.feeAmount());
        assertEquals(new BigDecimal("0.00"), result.commissionAmount());
        assertEquals(new BigDecimal("100.00"), result.totalAmount());
        assertTrue(result.promotionApplied());
    }
}