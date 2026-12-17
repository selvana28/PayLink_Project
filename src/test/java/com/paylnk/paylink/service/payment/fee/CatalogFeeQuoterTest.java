package com.paylnk.paylink.service.payment.fee;

import com.paylnk.paylink.biller.catalog.domain.Biller;
import com.paylnk.paylink.biller.catalog.domain.BillerService;
import com.paylnk.paylink.biller.catalog.domain.FeeType;
import com.paylnk.paylink.biller.catalog.repository.BillerServiceRepository;
import com.paylnk.paylink.biller.catalog.service.FeeQuotePort;
import com.paylnk.paylink.config.FeeAndCommissionProperties;
import com.paylnk.paylink.domain.entity.FeeTier;
import com.paylnk.paylink.repository.FeeTierRepository;
import com.paylnk.paylink.service.CommissionService;
import com.paylnk.paylink.service.SystemConfigService;
import com.paylnk.paylink.service.fee.DefaultFeeCalculatorService;
import com.paylnk.paylink.service.fee.FeeCalculatorService;
import com.paylnk.paylink.service.fee.FixedFeeStrategy;
import com.paylnk.paylink.service.fee.PercentageFeeStrategy;
import com.paylnk.paylink.service.fee.TieredFeeStrategy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CatalogFeeQuoterTest {

    @Mock
    private BillerServiceRepository serviceRepository;

    @Mock
    private SystemConfigService systemConfigService;

    @Mock
    private FeeTierRepository feeTierRepository;

    private CatalogFeeQuoter catalogFeeQuoter;

    @BeforeEach
    void setUp() {
        CommissionService commissionService = new CommissionService(new FeeAndCommissionProperties());
        FeeCalculatorService feeCalculatorService = new DefaultFeeCalculatorService(
                List.of(new FixedFeeStrategy(), new PercentageFeeStrategy(), new TieredFeeStrategy()),
                commissionService);
        catalogFeeQuoter = new CatalogFeeQuoter(
                serviceRepository, systemConfigService, feeCalculatorService, commissionService, feeTierRepository);
    }

    @Test
    void shouldUseDatabaseFeeTiersWhenPresentForTieredService() {
        Biller biller = new Biller();
        biller.setPromoFeeZero(false);
        BillerService service = new BillerService();
        service.setId(4L);
        service.setBiller(biller);
        service.setFeeType(FeeType.TIERED);
        service.setFeeValue(BigDecimal.ZERO);

        FeeTier tier1 = new FeeTier();
        tier1.setBillerServiceId(4L);
        tier1.setTierOrder(1);
        tier1.setMaxAmountThreshold(new BigDecimal("150.00"));
        tier1.setTierFee(new BigDecimal("1.50"));

        FeeTier tier2 = new FeeTier();
        tier2.setBillerServiceId(4L);
        tier2.setTierOrder(2);
        tier2.setMaxAmountThreshold(null);
        tier2.setTierFee(new BigDecimal("5.00"));

        when(serviceRepository.findWithBillerById(4L)).thenReturn(Optional.of(service));
        when(feeTierRepository.findByBillerServiceIdOrderByTierOrderAsc(4L)).thenReturn(List.of(tier1, tier2));

        FeeQuotePort.FeeQuote lowQuote = catalogFeeQuoter.quote(4L, new BigDecimal("150.00"));
        FeeQuotePort.FeeQuote highQuote = catalogFeeQuoter.quote(4L, new BigDecimal("150.01"));

        assertEquals(new BigDecimal("1.50"), lowQuote.fee());
        assertEquals(new BigDecimal("151.50"), lowQuote.total());
        assertEquals(new BigDecimal("5.00"), highQuote.fee());
        assertEquals(new BigDecimal("155.01"), highQuote.total());
    }

    @Test
    void shouldFallBackToSystemConfigTiersWhenFeeTiersTableEmpty() {
        Biller biller = new Biller();
        biller.setPromoFeeZero(false);
        BillerService service = new BillerService();
        service.setId(4L);
        service.setBiller(biller);
        service.setFeeType(FeeType.TIERED);
        service.setFeeValue(BigDecimal.ZERO);

        when(serviceRepository.findWithBillerById(4L)).thenReturn(Optional.of(service));
        when(feeTierRepository.findByBillerServiceIdOrderByTierOrderAsc(4L)).thenReturn(List.of());
        when(systemConfigService.getDecimal("FEE_TIERED_THRESHOLD", new BigDecimal("200.00")))
                .thenReturn(new BigDecimal("200.00"));
        when(systemConfigService.getDecimal("FEE_TIERED_LOW", new BigDecimal("2.00")))
                .thenReturn(new BigDecimal("2.00"));
        when(systemConfigService.getDecimal("FEE_TIERED_HIGH", new BigDecimal("4.00")))
                .thenReturn(new BigDecimal("4.00"));

        FeeQuotePort.FeeQuote quote = catalogFeeQuoter.quote(4L, new BigDecimal("250.00"));
        assertEquals(new BigDecimal("4.00"), quote.fee());
        assertEquals(new BigDecimal("254.00"), quote.total());
    }

    @Test
    void shouldWaiveFeeDuringActivePromotionAndCalculateConfiguredCommission() {
        Biller biller = new Biller();
        biller.setPromoFeeZero(true);
        biller.setPromoStartAt(Instant.now().minusSeconds(600));
        biller.setPromoEndAt(Instant.now().plusSeconds(600));

        BillerService service = new BillerService();
        service.setId(1L);
        service.setBiller(biller);
        service.setFeeType(FeeType.FIXED);
        service.setFeeValue(new BigDecimal("2.50"));

        when(serviceRepository.findWithBillerById(1L)).thenReturn(Optional.of(service));
        when(systemConfigService.getDecimal("AGENT_COMMISSION_RATE", new BigDecimal("0.40")))
                .thenReturn(new BigDecimal("0.40"));

        FeeQuotePort.FeeQuote quote = catalogFeeQuoter.quote(1L, new BigDecimal("100.00"));
        assertEquals(new BigDecimal("0.00"), quote.fee());
        assertEquals(new BigDecimal("100.00"), quote.total());
        assertEquals(new BigDecimal("1.00"), catalogFeeQuoter.commission(new BigDecimal("2.50"), true));
        assertEquals(new BigDecimal("0.00"), catalogFeeQuoter.commission(new BigDecimal("2.50"), false));
    }
}
