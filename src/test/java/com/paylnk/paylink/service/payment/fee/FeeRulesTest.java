package com.paylnk.paylink.service.payment.fee;

import com.paylnk.paylink.biller.catalog.domain.FeeType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** FR-16 / FR-17 and Q6-Q8 of requirements.md, rule by rule. Pure logic, no Spring, no database. */
class FeeRulesTest {

    private static final FeeRules.Tiers TIERS =
            new FeeRules.Tiers(bd("200.00"), bd("2.00"), bd("4.00"));
    private static final BigDecimal RATE = bd("0.40");

    private static BigDecimal bd(String s) {
        return new BigDecimal(s);
    }

    /** [fee, commission, total] */
    private static BigDecimal[] calc(FeeType type, String value, String min, boolean promo, String amount, boolean agent) {
        BigDecimal fee = FeeRules.fee(type, bd(value), min == null ? null : bd(min), promo, bd(amount), TIERS);
        return new BigDecimal[]{fee, FeeRules.commission(fee, agent, RATE), bd(amount).add(fee)};
    }

    private static BigDecimal[] fixed(String amount, boolean agent, boolean promo) {
        return calc(FeeType.FIXED, "2.50", null, promo, amount, agent);
    }

    private static BigDecimal percent(String amount) {
        return calc(FeeType.PERCENTAGE, "1.50", "1.00", false, amount, false)[0];
    }

    private static BigDecimal tiered(String amount) {
        return calc(FeeType.TIERED, "0.00", null, false, amount, false)[0];
    }

    private static void assertMoney(String expected, BigDecimal actual) {
        assertEquals(expected, actual.toPlainString());
    }

    @Test
    void fixedFee_electricityAndWater() {
        BigDecimal[] r = fixed("100.00", false, false);
        assertMoney("2.50", r[0]);
        assertMoney("102.50", r[2]);
        assertMoney("0.00", r[1]);
    }

    @Test
    void agentEarnsFortyPercentOfTheFee() {
        assertMoney("1.00", fixed("100.00", true, false)[1]);
    }

    @Test
    void percentageFee_isOnePointFivePercent() {
        assertMoney("1.50", percent("100.00"));
        assertMoney("2.25", percent("150.00"));
    }

    @Test
    void percentageFee_hasAMinimumOfOneEgp() {
        assertMoney("1.00", percent("10.00"));   // 0.15 -> raised to 1.00
        assertMoney("1.00", percent("5.00"));    // 0.075
    }

    @Test
    void percentageFee_roundsHalfUp() {
        // 5.00 * 2.5 % = 0.125 -> 0.13 (half-even would give 0.12)
        assertMoney("0.13", calc(FeeType.PERCENTAGE, "2.5", null, false, "5.00", false)[0]);
    }

    @Test
    void tieredFee_exactly200IsInTheLowerTier() {
        assertMoney("2.00", tiered("200.00"));
        assertMoney("4.00", tiered("200.01"));
        assertMoney("2.00", tiered("5.00"));
    }

    @Test
    void promotion_makesFeeAndCommissionZero() {
        BigDecimal[] r = fixed("100.00", true, true);
        assertMoney("0.00", r[0]);
        assertMoney("0.00", r[1]);
        assertMoney("100.00", r[2]);
    }

    @Test
    void commissionIsRoundedHalfUpToTwoDecimals() {
        // 2.99 * 0.40 = 1.196 -> 1.20
        assertMoney("1.20", calc(FeeType.FIXED, "2.99", null, false, "10.00", true)[1]);
    }
}
