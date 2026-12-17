package com.paylnk.paylink.payment;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/** Payment tests against a controllable FAKE biller (everything else is real). */
@Import(FakeBillerConfig.class)
abstract class PaymentTestBase extends PaymentTestSupport {

    @Autowired protected FakeBillerGateway biller;

    @BeforeEach
    void resetFakeBiller() {
        biller.reset();
    }
}
