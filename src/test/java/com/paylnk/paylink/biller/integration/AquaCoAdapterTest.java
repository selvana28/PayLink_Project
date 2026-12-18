package com.paylnk.paylink.biller.integration;

import com.paylnk.paylink.biller.integration.api.BillNotFoundException;
import com.paylnk.paylink.biller.integration.api.BillerInquiryRequest;
import com.paylnk.paylink.biller.integration.api.BillerInquiryResult;
import com.paylnk.paylink.biller.integration.api.BillerPaymentRequest;
import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;
import com.paylnk.paylink.biller.integration.api.BillerPaymentStatus;
import com.paylnk.paylink.biller.integration.aquaco.AquaCoAdapter;
import com.paylnk.paylink.mockbillers.AquaCoMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** AquaCo XML/SOAP: the non-refusal paths (AquaCoRefusalTest already covers the refusals). */
class AquaCoAdapterTest {

    private AquaCoMockServer aquaCo;
    private AquaCoAdapter adapter;

    @BeforeEach
    void startMock() {
        aquaCo = new AquaCoMockServer(0).start();
        adapter = new AquaCoAdapter(aquaCo.baseUrl(), 5_000);
    }

    @AfterEach
    void stopMock() {
        aquaCo.close();
    }

    @Test
    void inquiryParsesTheSoapAnswerIntoAnExactDecimalBill() {
        BillerInquiryResult bill = adapter.inquire(new BillerInquiryRequest("A-1001", null));

        assertNotNull(bill.customerName());
        assertFalse(bill.customerName().isBlank());
        assertNotNull(bill.currency());
        assertTrue(bill.amountDue().signum() > 0, "amount due: " + bill.amountDue());
    }

    @Test
    void inquiryForAnUnknownWaterAccountGivesAClearNotFoundError() {
        assertThrows(BillNotFoundException.class, () -> adapter.inquire(new BillerInquiryRequest("A-0000", null)));
    }

    @Test
    void aPaymentAtExactlyTheBillAmountIsNotRefused() {
        BigDecimal due = adapter.inquire(new BillerInquiryRequest("A-1001", null)).amountDue();

        BillerPaymentResult result = adapter.submitPayment(new BillerPaymentRequest("PAY-AQ-1", "A-1001", due, null));

        assertEquals(BillerPaymentStatus.CONFIRMED, result.status());
    }

    @Test
    void aRefusedPaymentIsNotFoundByAStatusQueryAndNeverBecomesConfirmed() {
        adapter.submitPayment(new BillerPaymentRequest("PAY-AQ-2", "A-1001", new BigDecimal("400.00"), null));

        BillerPaymentStatus status = adapter.queryStatus("PAY-AQ-2").status();

        assertTrue(status == BillerPaymentStatus.NOT_FOUND || status == BillerPaymentStatus.REFUSED,
                "a refused payment must not look paid, but was " + status);
    }

    @Test
    void aConfirmedPaymentIsFoundByAStatusQuery() {
        adapter.submitPayment(new BillerPaymentRequest("PAY-AQ-3", "A-1001", new BigDecimal("100.00"), null));

        assertEquals(BillerPaymentStatus.CONFIRMED, adapter.queryStatus("PAY-AQ-3").status());
    }

    @Test
    void queryingAPaymentAquaCoNeverSawIsNotFound() {
        assertEquals(BillerPaymentStatus.NOT_FOUND, adapter.queryStatus("PAY-AQ-NEVER").status());
    }

    @Test
    void referencesWithXmlSpecialCharactersCannotBreakTheEnvelope() {
        // XmlSupport.escape must protect the SOAP body: the answer is a clean "not found", not an exception/UNKNOWN
        BillerPaymentResult result = adapter.queryStatus("PAY-<&>\"'-1");

        assertEquals(BillerPaymentStatus.NOT_FOUND, result.status());
    }
}
