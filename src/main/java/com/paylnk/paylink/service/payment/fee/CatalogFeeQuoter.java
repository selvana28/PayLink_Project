package com.paylnk.paylink.service.payment.fee;

import com.paylnk.paylink.biller.catalog.domain.BillerService;
import com.paylnk.paylink.biller.catalog.repository.BillerServiceRepository;
import com.paylnk.paylink.biller.catalog.service.FeeQuotePort;
import com.paylnk.paylink.domain.entity.FeeTier;
import com.paylnk.paylink.domain.enums.FeeType;
import com.paylnk.paylink.dto.FeeCalculationRequest;
import com.paylnk.paylink.dto.FeeCalculationResult;
import com.paylnk.paylink.dto.FeeTierDto;
import com.paylnk.paylink.exception.ResourceNotFoundException;
import com.paylnk.paylink.repository.FeeTierRepository;
import com.paylnk.paylink.service.CommissionService;
import com.paylnk.paylink.service.SystemConfigService;
import com.paylnk.paylink.service.fee.FeeCalculatorService;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * The implementation of the catalog's FeeQuotePort. ONE engine for the inquiry screen (catalog controller) and
 * the payment (PaymentService), so the total a customer is shown is the total that is held.
 * Delegates calculation to Person 4's FeeCalculatorService (Strategy pattern) and CommissionService,
 * reading fee_tiers (falling back to system_config) and the biller's active promotion.
 */
@Component
public class CatalogFeeQuoter implements FeeQuotePort {

    public static final String COMMISSION_RATE_KEY = "AGENT_COMMISSION_RATE";
    static final String TIER_THRESHOLD_KEY = "FEE_TIERED_THRESHOLD";
    static final String TIER_LOW_KEY = "FEE_TIERED_LOW";
    static final String TIER_HIGH_KEY = "FEE_TIERED_HIGH";

    private final BillerServiceRepository services;
    private final SystemConfigService config;
    private final FeeCalculatorService feeCalculatorService;
    private final CommissionService commissionService;
    private final FeeTierRepository feeTierRepository;

    public CatalogFeeQuoter(BillerServiceRepository services,
                            SystemConfigService config,
                            FeeCalculatorService feeCalculatorService,
                            CommissionService commissionService,
                            FeeTierRepository feeTierRepository) {
        this.services = services;
        this.config = config;
        this.feeCalculatorService = feeCalculatorService;
        this.commissionService = commissionService;
        this.feeTierRepository = feeTierRepository;
    }

    @Override
    public FeeQuote quote(Long serviceId, BigDecimal billAmount) {
        BillerService s = services.findWithBillerById(serviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Service not found: " + serviceId));
        Instant now = Instant.now();
        boolean promotionActive = s.getBiller().isPromotionActive(now);
        FeeType feeType = mapFeeType(s.getFeeType());
        List<FeeTierDto> tiers = feeType == FeeType.TIERED ? resolveTiers(serviceId) : List.of();

        FeeCalculationRequest request = new FeeCalculationRequest(
                serviceId,
                null,
                billAmount,
                feeType,
                s.getFeeValue(),
                s.getMinFee(),
                tiers,
                promotionActive,
                s.getBiller().getPromoStartAt(),
                s.getBiller().getPromoEndAt(),
                now);
        FeeCalculationResult result = feeCalculatorService.calculate(request);
        return new FeeQuote(result.feeAmount(), result.totalAmount());
    }

    /** Agent commission on a fee already quoted. */
    public BigDecimal commission(BigDecimal fee, boolean agentPresent) {
        BigDecimal rate = config.getDecimal(COMMISSION_RATE_KEY, new BigDecimal("0.40"));
        return commissionService.calculateAgentCommission(fee, agentPresent, rate);
    }

    private List<FeeTierDto> resolveTiers(Long serviceId) {
        List<FeeTier> dbTiers = feeTierRepository.findByBillerServiceIdOrderByTierOrderAsc(serviceId);
        if (dbTiers != null && !dbTiers.isEmpty()) {
            return dbTiers.stream()
                    .map(t -> new FeeTierDto(t.getTierOrder(), t.getMaxAmountThreshold(), t.getTierFee()))
                    .toList();
        }
        return List.of(
                new FeeTierDto(1, config.getDecimal(TIER_THRESHOLD_KEY, new BigDecimal("200.00")),
                        config.getDecimal(TIER_LOW_KEY, new BigDecimal("2.00"))),
                new FeeTierDto(2, null, config.getDecimal(TIER_HIGH_KEY, new BigDecimal("4.00"))));
    }

    private FeeType mapFeeType(com.paylnk.paylink.biller.catalog.domain.FeeType catalogFeeType) {
        return switch (catalogFeeType) {
            case FIXED -> FeeType.FIXED;
            case PERCENTAGE -> FeeType.PERCENTAGE;
            case TIERED -> FeeType.TIERED;
        };
    }
}
