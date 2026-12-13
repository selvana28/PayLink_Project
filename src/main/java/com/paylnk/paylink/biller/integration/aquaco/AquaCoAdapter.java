package com.paylnk.paylink.biller.integration.aquaco;

import com.paylnk.paylink.biller.integration.api.BillNotFoundException;
import com.paylnk.paylink.biller.integration.api.BillerAdapter;
import com.paylnk.paylink.biller.integration.api.BillerInquiryRequest;
import com.paylnk.paylink.biller.integration.api.BillerInquiryResult;
import com.paylnk.paylink.biller.integration.api.BillerPaymentRequest;
import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;
import com.paylnk.paylink.biller.integration.api.BillerUnavailableException;
import com.paylnk.paylink.biller.support.BillerHttpClient;
import com.paylnk.paylink.biller.support.XmlSupport;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;

/**
 * Adapter for AquaCo (water): SOAP-style XML over HTTP, slow (2 to 4 seconds), its own field
 * names and error codes (AQ-xxx), and it rejects payments above the bill amount.
 */
@Component
public class AquaCoAdapter implements BillerAdapter {

    public static final String CODE = "AQUACO";
    private static final String XML = "text/xml; charset=utf-8";

    private final String endpoint;
    private final BillerHttpClient http;

    public AquaCoAdapter(
            @Value("${paylink.billers.aquaco.base-url:http://localhost:9002}") String baseUrl,
            @Value("${paylink.billers.timeout-millis:10000}") long timeoutMillis) {
        this.endpoint = baseUrl + "/ws";
        this.http = new BillerHttpClient(Duration.ofMillis(timeoutMillis));
    }

    @Override
    public String billerCode() {
        return CODE;
    }

    @Override
    public BillerInquiryResult inquire(BillerInquiryRequest request) {
        BillerHttpClient.Response response;
        try {
            response = http.post(endpoint, XML, envelope(
                    "<aq:GetBillRequest><aq:AccountNo>" + XmlSupport.escape(request.subscriberIdentifier())
                            + "</aq:AccountNo></aq:GetBillRequest>"), Map.of("SOAPAction", "GetBill"));
        } catch (BillerHttpClient.TransportException e) {
            throw new BillerUnavailableException(CODE, e.getMessage());
        }
        try {
            Document doc = XmlSupport.parse(response.body());
            if ("AQ-101".equals(faultCode(doc))) {
                throw new BillNotFoundException("AquaCo does not recognise water account " + request.subscriberIdentifier());
            }
            if (!response.isSuccess()) {
                throw new BillerUnavailableException(CODE, "HTTP " + response.status());
            }
            return new BillerInquiryResult(
                    request.subscriberIdentifier(),
                    XmlSupport.text(doc, "HolderName"),
                    new BigDecimal(XmlSupport.text(doc, "AmountDue")),
                    XmlSupport.text(doc, "Currency"),
                    XmlSupport.text(doc, "BillNo"));
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new BillerUnavailableException(CODE, "unreadable answer");
        }
    }

    @Override
    public BillerPaymentResult submitPayment(BillerPaymentRequest request) {
        BillerHttpClient.Response response;
        try {
            response = http.post(endpoint, XML, envelope(
                    "<aq:PayBillRequest>"
                            + "<aq:PaymentRef>" + XmlSupport.escape(request.paymentReference()) + "</aq:PaymentRef>"
                            + "<aq:AccountNo>" + XmlSupport.escape(request.subscriberIdentifier()) + "</aq:AccountNo>"
                            + "<aq:PaidAmount>" + request.amount().toPlainString() + "</aq:PaidAmount>"
                            + "</aq:PayBillRequest>"), Map.of("SOAPAction", "PayBill"));
        } catch (BillerHttpClient.TransportException e) {
            return BillerPaymentResult.unknown("TRANSPORT_" + e.kind(), e.getMessage());
        }
        try {
            Document doc = XmlSupport.parse(response.body());
            if (response.isSuccess() && "SUCCESS".equals(XmlSupport.text(doc, "Status"))) {
                return BillerPaymentResult.confirmed(XmlSupport.text(doc, "TransactionId"));
            }
            String errorCode = faultCode(doc);
            if (errorCode != null) {
                return BillerPaymentResult.refused(errorCode, XmlSupport.text(doc, "faultstring"));
            }
        } catch (IllegalArgumentException e) {
            // unreadable: ambiguous
        }
        return BillerPaymentResult.unknown("AMBIGUOUS_RESPONSE", "AquaCo answered HTTP " + response.status());
    }

    @Override
    public BillerPaymentResult queryStatus(String paymentReference) {
        BillerHttpClient.Response response;
        try {
            response = http.post(endpoint, XML, envelope(
                    "<aq:GetPaymentStatusRequest><aq:PaymentRef>" + XmlSupport.escape(paymentReference)
                            + "</aq:PaymentRef></aq:GetPaymentStatusRequest>"), Map.of("SOAPAction", "GetPaymentStatus"));
        } catch (BillerHttpClient.TransportException e) {
            return BillerPaymentResult.unknown("TRANSPORT_" + e.kind(), e.getMessage());
        }
        try {
            Document doc = XmlSupport.parse(response.body());
            if ("AQ-404".equals(faultCode(doc))) {
                return BillerPaymentResult.notFound();
            }
            if (response.isSuccess() && "SUCCESS".equals(XmlSupport.text(doc, "Status"))) {
                return BillerPaymentResult.confirmed(XmlSupport.text(doc, "TransactionId"));
            }
        } catch (IllegalArgumentException e) {
            // unreadable: ambiguous
        }
        return BillerPaymentResult.unknown("AMBIGUOUS_RESPONSE", "AquaCo answered HTTP " + response.status());
    }

    private static String faultCode(Document doc) {
        return XmlSupport.text(doc, "ErrorCode");
    }

    private static String envelope(String bodyContent) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\" xmlns:aq=\"urn:aquaco:billing\">"
                + "<soapenv:Body>" + bodyContent + "</soapenv:Body></soapenv:Envelope>";
    }
}
