package com.paylnk.paylink.service.fee;

import com.paylnk.paylink.dto.FeeCalculationRequest;
import com.paylnk.paylink.dto.FeeCalculationResult;

// Contract called by payment service to compute fees and commission
public interface FeeCalculatorService {

    FeeCalculationResult calculate(FeeCalculationRequest request);
}