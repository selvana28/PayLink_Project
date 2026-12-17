package com.paylnk.paylink.service.fee;

import com.paylnk.paylink.domain.enums.FeeType;
import com.paylnk.paylink.dto.FeeCalculationRequest;

import java.math.BigDecimal;

// Strategy interface per fee calculation type
public interface FeeCalculationStrategy {

    FeeType supportedType();

    BigDecimal calculate(FeeCalculationRequest request);
}