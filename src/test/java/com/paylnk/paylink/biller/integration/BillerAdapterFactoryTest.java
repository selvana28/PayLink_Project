package com.paylnk.paylink.biller.integration;

import com.paylnk.paylink.biller.integration.api.BillerAdapter;
import com.paylnk.paylink.biller.integration.api.BillerInquiryRequest;
import com.paylnk.paylink.biller.integration.api.BillerInquiryResult;
import com.paylnk.paylink.biller.integration.api.BillerNotSupportedException;
import com.paylnk.paylink.biller.integration.api.BillerPaymentRequest;
import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;
import com.paylnk.paylink.biller.integration.aquaco.AquaCoAdapter;
import com.paylnk.paylink.biller.integration.electroco.ElectroCoAdapter;
import com.paylnk.paylink.biller.integration.factory.BillerAdapterFactory;
import com.paylnk.paylink.biller.integration.topupnet.TopUpNetAdapter;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Hard case 8: "A new biller must be added -> only a new integration and configuration are added;
 */
class BillerAdapterFactoryTest {

    private final ElectroCoAdapter electroCo = new ElectroCoAdapter("http://localhost:1", 500, "s");
    private final AquaCoAdapter aquaCo = new AquaCoAdapter("http://localhost:1", 500);
    private final TopUpNetAdapter topUpNet = new TopUpNetAdapter("http://localhost:1", "t", 500);

    @Test
    void returnsTheAdapterOfEachExistingBiller() {
        BillerAdapterFactory factory = new BillerAdapterFactory(List.of(electroCo, aquaCo, topUpNet));

        assertSame(electroCo, factory.forBiller("ELECTROCO"));
        assertSame(aquaCo, factory.forBiller("AQUACO"));
        assertSame(topUpNet, factory.forBiller("TOPUPNET"));
    }

    @Test
    void lookupIgnoresCaseAndSurroundingSpaces() {
        BillerAdapterFactory factory = new BillerAdapterFactory(List.of(electroCo));

        assertSame(electroCo, factory.forBiller("  electroco "));
    }

    @Test
    void hardCase8_aNewBillerIsAddedByAddingOneAdapterOnly() {
        List<BillerAdapter> before = List.of(electroCo, aquaCo, topUpNet);
        BillerAdapterFactory existing = new BillerAdapterFactory(before);
        assertFalse(existing.supports("NEWCO"));

        List<BillerAdapter> after = new ArrayList<>(before);
        after.add(new BrandNewBillerAdapter());
        BillerAdapterFactory extended = new BillerAdapterFactory(after);

        assertTrue(extended.supports("NEWCO"));
        assertEquals("NEWCO", extended.forBiller("NEWCO").billerCode());
        // the existing billers are untouched
        assertSame(electroCo, extended.forBiller("ELECTROCO"));
        assertSame(aquaCo, extended.forBiller("AQUACO"));
        assertSame(topUpNet, extended.forBiller("TOPUPNET"));
        assertEquals(4, extended.supportedBillerCodes().size());
    }

    @Test
    void anUnknownBillerGivesAClearError() {
        BillerAdapterFactory factory = new BillerAdapterFactory(List.of(electroCo));

        BillerNotSupportedException e = assertThrows(BillerNotSupportedException.class, () -> factory.forBiller("GHOST"));
        assertEquals("BILLER_NOT_SUPPORTED", e.getErrorCode());
        assertThrows(BillerNotSupportedException.class, () -> factory.forBiller(null));
    }

    @Test
    void twoAdaptersForTheSameBillerIsAStartupError() {
        assertThrows(IllegalStateException.class,
                () -> new BillerAdapterFactory(List.of(electroCo, new ElectroCoAdapter("http://localhost:2", 500, "s"))));
    }

    // The complete integration of a hypothetical new biller.
    static class BrandNewBillerAdapter implements BillerAdapter {
        @Override
        public String billerCode() {
            return "NEWCO";
        }

        @Override
        public BillerInquiryResult inquire(BillerInquiryRequest request) {
            return new BillerInquiryResult(request.subscriberIdentifier(), "Test", new BigDecimal("10.00"), "EGP", null);
        }

        @Override
        public BillerPaymentResult submitPayment(BillerPaymentRequest request) {
            return BillerPaymentResult.confirmed("NEW-1");
        }

        @Override
        public BillerPaymentResult queryStatus(String paymentReference) {
            return BillerPaymentResult.confirmed("NEW-1");
        }
    }
}