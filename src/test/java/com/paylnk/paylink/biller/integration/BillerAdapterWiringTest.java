package com.paylnk.paylink.biller.integration;

import com.paylnk.paylink.biller.integration.api.BillerAdapter;
import com.paylnk.paylink.biller.integration.api.BillerInquiryRequest;
import com.paylnk.paylink.biller.integration.api.BillerInquiryResult;
import com.paylnk.paylink.biller.integration.api.BillerPaymentRequest;
import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;
import com.paylnk.paylink.biller.integration.aquaco.AquaCoAdapter;
import com.paylnk.paylink.biller.integration.electroco.ElectroCoAdapter;
import com.paylnk.paylink.biller.integration.factory.BillerAdapterFactory;
import com.paylnk.paylink.biller.integration.topupnet.TopUpNetAdapter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Hard case 8 at Spring level: the factory is fed by Spring with every BillerAdapter bean.
 * Adding a biller = one adapter class + its own configuration; the factory and the other adapters are not touched.
 */
class BillerAdapterWiringTest {

    private ApplicationContextRunner existingBillers() {
        return new ApplicationContextRunner()
                .withPropertyValues("paylink.billers.electroco.signing-secret=wiring-secret")
                .withBean(ElectroCoAdapter.class)
                .withBean(AquaCoAdapter.class)
                .withBean(TopUpNetAdapter.class)
                .withBean(BillerAdapterFactory.class);
    }

    @Test
    void springRegistersTheThreeExistingBillersInTheFactory() {
        existingBillers().run(context -> {
            BillerAdapterFactory factory = context.getBean(BillerAdapterFactory.class);

            assertEquals(Set.of("ELECTROCO", "AQUACO", "TOPUPNET"), factory.supportedBillerCodes());
            assertSame(context.getBean(ElectroCoAdapter.class), factory.forBiller("electroco"));
            assertTrue(factory.isIntegrated("AQUACO"));
            assertFalse(factory.isIntegrated("NEWCO"));
        });
    }

    @Test
    void aNewBillerIsPickedUpByAddingOnlyItsAdapterBeanAndItsOwnProperties() {
        existingBillers()
                .withPropertyValues("paylink.billers.newco.base-url=http://newco.example")
                .withBean(NewCoAdapter.class)
                .run(context -> {
                    BillerAdapterFactory factory = context.getBean(BillerAdapterFactory.class);

                    assertEquals(Set.of("ELECTROCO", "AQUACO", "TOPUPNET", "NEWCO"), factory.supportedBillerCodes());
                    assertTrue(factory.isIntegrated("NEWCO"));
                    assertEquals("http://newco.example", ((NewCoAdapter) factory.forBiller("NEWCO")).baseUrl);
                    // the existing three are the very same beans as before
                    assertSame(context.getBean(ElectroCoAdapter.class), factory.forBiller("ELECTROCO"));
                    assertSame(context.getBean(AquaCoAdapter.class), factory.forBiller("AQUACO"));
                    assertSame(context.getBean(TopUpNetAdapter.class), factory.forBiller("TOPUPNET"));
                });
    }

    @Test
    void theApplicationRefusesToStartWithoutTheElectroCoSigningSecret() {
        new ApplicationContextRunner()
                .withPropertyValues("paylink.billers.electroco.signing-secret=")
                .withBean(ElectroCoAdapter.class)
                .run(context -> assertNotNull(context.getStartupFailure(),
                        "a missing signing secret must stop the context, not fail at the first payment"));
    }

    @Test
    void twoAdaptersWhoseCodesDifferOnlyByCaseOrSpacesAreAStartupError() {
        assertThrows(IllegalStateException.class, () -> new BillerAdapterFactory(
                List.of(new CodeOnlyAdapter("ACME"), new CodeOnlyAdapter(" acme "))));
    }

    @Test
    void nullAndBlankCodesAreNeverSupported() {
        BillerAdapterFactory factory = new BillerAdapterFactory(List.of(new CodeOnlyAdapter("ACME")));

        assertFalse(factory.supports(null));
        assertFalse(factory.supports("   "));
        assertFalse(factory.isIntegrated(null));
    }

    /** A whole new biller: one class plus one property. */
    public static class NewCoAdapter extends CodeOnlyAdapter {
        final String baseUrl;

        public NewCoAdapter(@Value("${paylink.billers.newco.base-url}") String baseUrl) {
            super("NEWCO");
            this.baseUrl = baseUrl;
        }
    }

    public static class CodeOnlyAdapter implements BillerAdapter {
        private final String code;

        public CodeOnlyAdapter(String code) {
            this.code = code;
        }

        @Override
        public String billerCode() {
            return code;
        }

        @Override
        public BillerInquiryResult inquire(BillerInquiryRequest request) {
            return new BillerInquiryResult(request.subscriberIdentifier(), "x", new BigDecimal("1.00"), "EGP", null);
        }

        @Override
        public BillerPaymentResult submitPayment(BillerPaymentRequest request) {
            return BillerPaymentResult.confirmed("X-1");
        }

        @Override
        public BillerPaymentResult queryStatus(String paymentReference) {
            return BillerPaymentResult.confirmed("X-1");
        }
    }
}
