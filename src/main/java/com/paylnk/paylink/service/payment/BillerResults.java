package com.paylnk.paylink.service.payment;

import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;

/** Small helpers around the biller module's BillerPaymentResult. Pure functions. */
final class BillerResults {

    /** receipt_reference is VARCHAR(100); failure_reason 255. */
    private static final int RECEIPT_MAX = 100;
    private static final int REASON_MAX = 255;
    /** What the biller adapters put in reasonCode when the HTTP call timed out ("TRANSPORT_" + kind). */
    static final String TIMEOUT_CODE = "TRANSPORT_TIMEOUT";

    private BillerResults() {
    }

    /**
     * The receipt we store. payments.receipt_reference is UNIQUE across ALL billers while each biller numbers its
     * transactions itself, so the biller code is prefixed: a clash must never stop a confirmed payment from
     * completing. A biller that confirms without an id still gets a receipt, derived from our payment reference.
     */
    static String receipt(String billerCode, String billerTransactionId, String paymentReference) {
        String id = billerTransactionId == null || billerTransactionId.isBlank()
                ? paymentReference : billerTransactionId.trim();
        return cut(billerCode + ":" + id, RECEIPT_MAX);
    }

    /** A CONFIRMED result carries the stored receipt as its transaction id; other results are returned unchanged. */
    static BillerPaymentResult withReceipt(String billerCode, String paymentReference, BillerPaymentResult r) {
        if (r == null || r.status() == null) {
            return BillerPaymentResult.unknown("NO_RESULT", "Biller integration returned no result");
        }
        return r.isConfirmed()
                ? BillerPaymentResult.confirmed(receipt(billerCode, r.billerTransactionId(), paymentReference))
                : r;
    }

    /** "CODE: message", or the fallback when the biller gave neither. */
    static String describe(BillerPaymentResult r, String fallback) {
        boolean code = r.reasonCode() != null && !r.reasonCode().isBlank();
        boolean msg = r.reasonMessage() != null && !r.reasonMessage().isBlank();
        String text = code && msg ? r.reasonCode().trim() + ": " + r.reasonMessage().trim()
                : code ? r.reasonCode().trim()
                : msg ? r.reasonMessage().trim() : fallback;
        return cut(text, REASON_MAX);
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
