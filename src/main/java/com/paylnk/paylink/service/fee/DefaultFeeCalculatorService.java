package com.paylnk.paylink.service.fee;

import com.paylnk.paylink.domain.enums.FeeType;
import com.paylnk.paylink.dto.FeeCalculationRequest;
import com.paylnk.paylink.dto.FeeCalculationResult;
import com.paylnk.paylink.service.CommissionService;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

// Coordinates fee strategy selection, active promotions, and 40% agent commission
@Service
public class DefaultFeeCalculatorService implements FeeCalculatorService {

    private final Map<FeeType, FeeCalculationStrategy> strategies;
    private final CommissionService commissionService;

    public DefaultFeeCalculatorService(List<FeeCalculationStrategy> strategyList, CommissionService commissionService) {
        this.commissionService = commissionService;
        this.strategies = strategyList.stream()
                .collect(Collectors.toMap(FeeCalculationStrategy::supportedType, Function.identity()));
    }

    @Override
    public FeeCalculationResult calculate(FeeCalculationRequest request) {
        if (request == null || request.billAmount() == null || request.billAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Bill amount must be positive");
        }

        BigDecimal normalizedBillAmount = request.billAmount().setScale(2, RoundingMode.HALF_UP);
        Instant evaluationTime = request.evaluatedAt() != null ? request.evaluatedAt() : Instant.now();

        boolean promotionActive = isPromotionActive(request, evaluationTime);
        BigDecimal feeAmount;

        if (promotionActive) {
            feeAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        } else {
            FeeCalculationStrategy strategy = strategies.get(request.feeType());
            if (strategy == null) {
                throw new IllegalArgumentException("Unsupported fee type: " + request.feeType());
            }
            feeAmount = strategy.calculate(request).setScale(2, RoundingMode.HALF_UP);
        }

        // Commission rate comes from configuration (paylink.fees.agent-commission-rate) via CommissionService
        BigDecimal commissionAmount = commissionService.calculateAgentCommission(
                feeAmount, request.agentAccountId(), true);

        BigDecimal totalAmount = normalizedBillAmount.add(feeAmount).setScale(2, RoundingMode.HALF_UP);

        return new FeeCalculationResult(
                normalizedBillAmount,
                feeAmount,
                commissionAmount,
                totalAmount,
                promotionActive);
    }

    private boolean isPromotionActive(FeeCalculationRequest request, Instant now) {
        if (!request.promoFeeZero()) {
            return false;
        }
        boolean afterStart = request.promoStartAt() == null || !now.isBefore(request.promoStartAt());
        boolean beforeEnd = request.promoEndAt() == null || !now.isAfter(request.promoEndAt());
        return afterStart && beforeEnd;
    }
}