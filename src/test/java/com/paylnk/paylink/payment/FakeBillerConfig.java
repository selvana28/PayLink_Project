package com.paylnk.paylink.payment;

import com.paylnk.paylink.biller.catalog.repository.BillerServiceRepository;
import com.paylnk.paylink.biller.catalog.service.BillerCatalogService;
import com.paylnk.paylink.biller.integration.factory.BillerAdapterFactory;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@TestConfiguration
class FakeBillerConfig {

    @Bean
    @Primary
    FakeBillerGateway fakeBiller(BillerServiceRepository services, BillerCatalogService catalog,
                                 BillerAdapterFactory factory) {
        return new FakeBillerGateway(services, catalog, factory);
    }
}
