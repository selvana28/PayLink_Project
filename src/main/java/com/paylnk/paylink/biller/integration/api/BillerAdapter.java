package com.paylnk.paylink.biller.integration.api;

import java.util.Map;

public interface BillerAdapter {

    String billerCode();

    BillerInquiryResult inquire(BillerInquiryRequest request);

    BillerPaymentResult submitPayment(BillerPaymentRequest request);

    BillerPaymentResult queryStatus(String paymentReference);

    default boolean supportsCallbacks() {
        return false;
    }

    default BillerCallback parseCallback(String rawBody, Map<String, String> headers) {
        throw new UnsupportedOperationException(billerCode() + " does not use callbacks");
    }
}