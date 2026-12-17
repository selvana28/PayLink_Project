package com.paylnk.paylink.service.fee;

import com.paylnk.paylink.domain.enums.FeeType;
import com.paylnk.paylink.dto.FeeCalculationRequest;
import com.paylnk.paylink.dto.FeeTierDto;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;

// Tiered fee strategy matching ordered amount thresholds
@Component
public class TieredFeeStrategy implements FeeCalculationStrategy {

    @Override
    public FeeType supportedType() {
        return FeeType.TIERED;
    }

    @Override
    public BigDecimal calculate(FeeCalculationRequest request) {
        List<FeeTierDto> tiers = request.tiers();
        if (tiers == null || tiers.isEmpty()) {
            throw new IllegalArgumentException("Tiered fee configuration requires at least one tier");
        }

        List<FeeTierDto> orderedTiers = tiers.stream()
                .sorted(Comparator.comparingInt(FeeTierDto::tierOrder))
                .toList();

        BigDecimal amount = request.billAmount();
        for (FeeTierDto tier : orderedTiers) {
            if (tier.maxAmountThreshold() == null || amount.compareTo(tier.maxAmountThreshold()) <= 0) {
                return tier.tierFee().setScale(2, RoundingMode.HALF_UP);
            }
        }

        throw new IllegalStateException("No matching fee tier found for amount: " + amount);
    }
}