package com.paylnk.paylink.service.fee;

import com.paylnk.paylink.domain.enums.FeeType;
import com.paylnk.paylink.dto.FeeCalculationRequest;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

// Fixed flat fee strategy
@Component
public class FixedFeeStrategy implements FeeCalculationStrategy {

    @Override
    public FeeType supportedType() {
        return FeeType.FIXED;
    }

    @Override
    public BigDecimal calculate(FeeCalculationRequest request) {
        if (request.feeValue() == null || request.feeValue().compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Fixed fee value must be non-negative");
        }
        return request.feeValue().setScale(2, RoundingMode.HALF_UP);
    }
}