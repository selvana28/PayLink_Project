package com.paylnk.paylink.biller.integration;

import com.paylnk.paylink.biller.integration.api.BillNotFoundException;
import com.paylnk.paylink.biller.integration.api.BillerCallback;
import com.paylnk.paylink.biller.integration.api.BillerInquiryRequest;
import com.paylnk.paylink.biller.integration.api.BillerInquiryResult;
import com.paylnk.paylink.biller.integration.api.BillerPaymentRequest;
import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;
import com.paylnk.paylink.biller.integration.api.BillerPaymentStatus;
import com.paylnk.paylink.biller.integration.topupnet.TopUpNetAdapter;
import com.paylnk.paylink.exception.PaylinkException;
import com.paylnk.paylink.mockbillers.TopUpNetMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TopUpNetAdapterTest {

    private static final String TOKEN = "test-token";
    private TopUpNetMockServer topUpNet;
    private TopUpNetAdapter adapter;

    @BeforeEach
    void startMock() {
        topUpNet = new TopUpNetMockServer(0, TOKEN).start();
        adapter = new TopUpNetAdapter(topUpNet.baseUrl(), TOKEN, 5_000);
    }

    @AfterEach
    void stopMock() {
        topUpNet.close();
    }

    @Test
    void inquiryValidatesThePhoneNumberAndEchoesTheChosenAmount() {
        BillerInquiryResult result = adapter.inquire(new BillerInquiryRequest("01012345678", new BigDecimal("50.00")));

        assertEquals("VODAFONE", result.customerName());
        assertEquals(0, new BigDecimal("50.00").compareTo(result.amountDue()));
    }

    @Test
    void inquiryRejectsANumberThatIsNotAMobileNumber() {
        assertThrows(BillNotFoundException.class, () -> adapter.inquire(new BillerInquiryRequest("12345", null)));
    }

    @Test
    void acceptedIsNotFinal_theResultIsPendingUntilTheCallback() {
        topUpNet.behavior().sendCallback = false;

        BillerPaymentResult result = adapter.submitPayment(
                new BillerPaymentRequest("PAY-T-1", "01012345678", new BigDecimal("50.00"), null));

        assertEquals(BillerPaymentStatus.PENDING, result.status());
        assertEquals(BillerPaymentStatus.PENDING, adapter.queryStatus("PAY-T-1").status());
    }

    @Test
    void callbackWithTheRightTokenIsParsed() {
        BillerCallback callback = adapter.parseCallback(
                "{\"topup_id\":\"TU-1\",\"reference\":\"PAY-T-2\",\"status\":\"success\"}",
                Map.of("x-callback-token", TOKEN));

        assertEquals("PAY-T-2", callback.paymentReference());
        assertEquals(BillerPaymentStatus.CONFIRMED, callback.status());
        assertEquals("TOPUPNET", callback.billerCode());
    }

    @Test
    void failedCallbackMapsToRefusedWithItsReason() {
        BillerCallback callback = adapter.parseCallback(
                "{\"topup_id\":\"TU-1\",\"reference\":\"PAY-T-3\",\"status\":\"failed\",\"reason\":\"Line barred\"}",
                Map.of("x-callback-token", TOKEN));

        assertEquals(BillerPaymentStatus.REFUSED, callback.status());
        assertEquals("Line barred", callback.reason());
    }

    @Test
    void callbackWithoutTheTokenIsRejected() {
        PaylinkException e = assertThrows(PaylinkException.class, () -> adapter.parseCallback(
                "{\"reference\":\"PAY-T-4\",\"status\":\"success\"}", Map.of()));
        assertEquals("INVALID_CALLBACK_TOKEN", e.getErrorCode());
    }

    @Test
    void malformedCallbacksAreRejectedNotGuessed() {
        assertThrows(PaylinkException.class, () -> adapter.parseCallback("not json", Map.of("x-callback-token", TOKEN)));
        assertThrows(PaylinkException.class, () -> adapter.parseCallback(
                "{\"reference\":\"R\",\"status\":\"maybe\"}", Map.of("x-callback-token", TOKEN)));
    }

    @Test
    void theMockSurvivesAnUnreachableCallbackTarget() throws InterruptedException {
        topUpNet.behavior().callbackDelayMs = 50;
        // callbackUrl points to a closed port: the mock must survive a failing callback target.
        BillerPaymentResult result = adapter.submitPayment(
                new BillerPaymentRequest("PAY-T-5", "01012345678", new BigDecimal("20.00"), "http://localhost:1/cb"));
        assertEquals(BillerPaymentStatus.PENDING, result.status());
        Thread.sleep(400);
        assertTrue(topUpNet.sentCallbacks.isEmpty());
        assertEquals(BillerPaymentStatus.CONFIRMED, adapter.queryStatus("PAY-T-5").status());
    }
}