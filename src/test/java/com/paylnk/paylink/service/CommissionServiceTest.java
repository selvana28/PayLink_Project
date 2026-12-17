package com.paylnk.paylink.service;

import com.paylnk.paylink.config.FeeAndCommissionProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CommissionServiceTest {

    private CommissionService commissionService;

    @BeforeEach
    void setUp() {
        commissionService = new CommissionService(new FeeAndCommissionProperties());
    }

    @Test
    void shouldCalculateFortyPercentCommissionWhenCompletedWithAgent() {
        BigDecimal commission = commissionService.calculateAgentCommission(
                new BigDecimal("10.00"), 101L, true);

        assertEquals(0, new BigDecimal("4.00").compareTo(commission));
    }

    @Test
    void shouldRoundCommissionHalfUpToTwoDecimalPlaces() {
        assertEquals(0, new BigDecimal("0.06").compareTo(
                commissionService.calculateAgentCommission(new BigDecimal("0.14"), 101L, true)));
    }

    @Test
    void shouldReturnZeroCommissionWhenFeeIsZeroOrPaymentNotCompletedOrNoAgent() {
        assertEquals(0, BigDecimal.ZERO.compareTo(
                commissionService.calculateAgentCommission(BigDecimal.ZERO, 101L, true)));
        assertEquals(0, BigDecimal.ZERO.compareTo(
                commissionService.calculateAgentCommission(new BigDecimal("10.00"), 101L, false)));
        assertEquals(0, BigDecimal.ZERO.compareTo(
                commissionService.calculateAgentCommission(new BigDecimal("10.00"), null, true)));
    }
}