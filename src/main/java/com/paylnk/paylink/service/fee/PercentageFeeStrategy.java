package com.paylnk.paylink.service.fee;

import com.paylnk.paylink.domain.enums.FeeType;
import com.paylnk.paylink.dto.FeeCalculationRequest;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

// Percentage fee strategy with optional minimum floor
@Component
public class PercentageFeeStrategy implements FeeCalculationStrategy {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    @Override
    public FeeType supportedType() {
        return FeeType.PERCENTAGE;
    }

    @Override
    public BigDecimal calculate(FeeCalculationRequest request) {
        if (request.feeValue() == null || request.feeValue().compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Percentage fee rate must be non-negative");
        }

        BigDecimal rawFee = request.billAmount()
                .multiply(request.feeValue())
                .divide(HUNDRED, 2, RoundingMode.HALF_UP);

        if (request.minFee() != null && rawFee.compareTo(request.minFee()) < 0) {
            return request.minFee().setScale(2, RoundingMode.HALF_UP);
        }
        return rawFee;
    }
}