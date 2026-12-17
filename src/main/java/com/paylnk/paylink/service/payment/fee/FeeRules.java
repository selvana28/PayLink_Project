package com.paylnk.paylink.service.payment.fee;

import com.paylnk.paylink.biller.catalog.domain.FeeType;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * The fee and commission rules of FR-16 / FR-17 (requirements.md, Q6-Q8), as pure functions.
 * Exact BigDecimal, 2 decimals, half-up.
 *
 *  FIXED       fee = value                                   (electricity, water: 2.50)
 *  PERCENTAGE  fee = amount * value / 100, at least minFee   (mobile top-up: 1.5 %, min 1.00)
 *  TIERED      fee = low up to AND INCLUDING the threshold, high above it   (internet: 2 / 4, split at 200)
 *  promotion   fee = 0 for the promoted biller while the promotion is active
 *  commission  agent present: rate * fee (default 40 %), otherwise 0. A fee of 0 therefore means no commission.
 */
public final class FeeRules {

    private static final int SCALE = 2;
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    /** TIERED thresholds; they live in system_config so an admin can change them (US-24). */
    public record Tiers(BigDecimal threshold, BigDecimal low, BigDecimal high) {
    }

    private FeeRules() {
    }

    public static BigDecimal fee(FeeType feeType, BigDecimal feeValue, BigDecimal minFee, boolean promotionActive,
                                 BigDecimal billAmount, Tiers tiers) {
        if (promotionActive) {
            return money(BigDecimal.ZERO);
        }
        BigDecimal fee = switch (feeType) {
            case FIXED -> feeValue;
            case PERCENTAGE -> {
                BigDecimal pct = billAmount.multiply(feeValue).divide(HUNDRED, SCALE, RoundingMode.HALF_UP);
                yield minFee != null && pct.compareTo(minFee) < 0 ? minFee : pct;
            }
            case TIERED -> billAmount.compareTo(tiers.threshold()) <= 0 ? tiers.low() : tiers.high();
        };
        return money(fee);
    }

    public static BigDecimal commission(BigDecimal fee, boolean agentPresent, BigDecimal rate) {
        return agentPresent ? money(fee.multiply(rate)) : money(BigDecimal.ZERO);
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(SCALE, RoundingMode.HALF_UP);
    }
}
