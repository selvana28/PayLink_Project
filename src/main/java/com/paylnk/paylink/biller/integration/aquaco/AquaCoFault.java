package com.paylnk.paylink.biller.integration.aquaco;

import com.paylnk.paylink.biller.support.XmlSupport;
import org.w3c.dom.Document;

record AquaCoFault(String errorCode, String message) {

    static final String ACCOUNT_NOT_FOUND = "AQ-101";
    static final String PAYMENT_NOT_FOUND = "AQ-404";

    static AquaCoFault from(Document answer) {
        String code = XmlSupport.text(answer, "ErrorCode");
        return code == null ? null : new AquaCoFault(code, XmlSupport.text(answer, "faultstring"));
    }

    boolean is(String code) {
        return errorCode.equals(code);
    }
}