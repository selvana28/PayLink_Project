package com.paylnk.paylink.service;

import com.paylnk.paylink.config.FeeAndCommissionProperties;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Service
public class CommissionService {

    private final FeeAndCommissionProperties properties;

    public CommissionService(FeeAndCommissionProperties properties) {
        this.properties = properties;
    }

    public BigDecimal calculateAgentCommission(BigDecimal serviceFee,
            Long agentId,
            boolean paymentCompleted) {
        if (!paymentCompleted || agentId == null || serviceFee == null) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        if (serviceFee.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }

        return calculateAgentCommission(serviceFee, true, properties.getAgentCommissionRate());
    }

    public BigDecimal calculateAgentCommission(BigDecimal serviceFee,
            boolean agentPresent,
            BigDecimal commissionRate) {
        if (!agentPresent || serviceFee == null || serviceFee.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal effectiveRate = commissionRate != null ? commissionRate : properties.getAgentCommissionRate();
        return serviceFee
                .multiply(effectiveRate)
                .setScale(2, RoundingMode.HALF_UP);
    }
}