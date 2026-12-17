package com.paylnk.paylink.service.payment.fee;

import com.paylnk.paylink.biller.catalog.domain.BillerService;
import com.paylnk.paylink.biller.catalog.repository.BillerServiceRepository;
import com.paylnk.paylink.biller.catalog.service.FeeQuotePort;
import com.paylnk.paylink.exception.ResourceNotFoundException;
import com.paylnk.paylink.service.SystemConfigService;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * The implementation of the catalog's FeeQuotePort. ONE engine for the inquiry screen (catalog controller) and
 * the payment (PaymentService), so the total a customer is shown is the total that is held.
 * It reads fee_type / fee_value / min_fee of the biller service and the biller's promotion from the catalog,
 * plus a few values from system_config (seeded by V6); nothing is hard-coded.
 */
@Component
public class CatalogFeeQuoter implements FeeQuotePort {

    public static final String COMMISSION_RATE_KEY = "AGENT_COMMISSION_RATE";
    static final String TIER_THRESHOLD_KEY = "FEE_TIERED_THRESHOLD";
    static final String TIER_LOW_KEY = "FEE_TIERED_LOW";
    static final String TIER_HIGH_KEY = "FEE_TIERED_HIGH";

    private final BillerServiceRepository services;
    private final SystemConfigService config;

    public CatalogFeeQuoter(BillerServiceRepository services, SystemConfigService config) {
        this.services = services;
        this.config = config;
    }

    @Override
    public FeeQuote quote(Long serviceId, BigDecimal billAmount) {
        BillerService s = services.findWithBillerById(serviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Service not found: " + serviceId));
        BigDecimal fee = FeeRules.fee(s.getFeeType(), s.getFeeValue(), s.getMinFee(),
                s.getBiller().isPromotionActive(Instant.now()), billAmount, tiers());
        return new FeeQuote(fee, billAmount.add(fee).setScale(2));
    }

    /** Agent commission on a fee already quoted. */
    public BigDecimal commission(BigDecimal fee, boolean agentPresent) {
        return FeeRules.commission(fee, agentPresent, config.getDecimal(COMMISSION_RATE_KEY, new BigDecimal("0.40")));
    }

    private FeeRules.Tiers tiers() {
        return new FeeRules.Tiers(
                config.getDecimal(TIER_THRESHOLD_KEY, new BigDecimal("200.00")),
                config.getDecimal(TIER_LOW_KEY, new BigDecimal("2.00")),
                config.getDecimal(TIER_HIGH_KEY, new BigDecimal("4.00")));
    }
}
