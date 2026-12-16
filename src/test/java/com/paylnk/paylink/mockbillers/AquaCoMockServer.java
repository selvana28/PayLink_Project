package com.paylnk.paylink.mockbillers;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class AquaCoMockServer extends MockBillerServer {

    private static final Map<String, Object[]> BILLS = Map.of(
            "A-1001", new Object[]{"Mona Samir", new BigDecimal("180.50")},
            "A-2002", new Object[]{"Karim Adel", new BigDecimal("95.00")});

    private final AtomicLong sequence = new AtomicLong(5000);

    public AquaCoMockServer(int port) {
        this(port, 0, 0);
    }

    public AquaCoMockServer(int port, long latencyMinMs, long latencyMaxMs) {
        super(port, latency(latencyMinMs, latencyMaxMs));
    }

    private static Behavior latency(long min, long max) {
        Behavior b = new Behavior();
        b.latencyMinMs = min;
        b.latencyMaxMs = max;
        return b;
    }

    @Override
    protected Reply route(Request request) {
        if (!request.path().equals("/ws") || !request.method().equals("POST")) {
            return Reply.xml(404, fault("Client", "NOT_FOUND", "Unknown endpoint"));
        }
        String body = request.body();

        if (body.contains("GetBillRequest")) {
            String account = element(body, "AccountNo");
            Object[] bill = BILLS.get(account);
            if (bill == null) {
                return Reply.xml(500, fault("Client", "AQ-101", "Account not found"));
            }
            return Reply.xml(200, envelope(
                    "<aq:GetBillResponse>"
                            + "<aq:AccountNo>" + account + "</aq:AccountNo>"
                            + "<aq:HolderName>" + bill[0] + "</aq:HolderName>"
                            + "<aq:AmountDue>" + bill[1] + "</aq:AmountDue>"
                            + "<aq:Currency>EGP</aq:Currency>"
                            + "<aq:BillNo>AW-" + account + "</aq:BillNo>"
                            + "</aq:GetBillResponse>"));
        }

        if (body.contains("PayBillRequest")) {
            if (behavior.mode.equals("ERROR")) {
                return new Reply(500, "text/plain", "Internal Server Error");
            }
            String reference = element(body, "PaymentRef");
            String account = element(body, "AccountNo");
            BigDecimal amount = new BigDecimal(element(body, "PaidAmount"));
            if (behavior.mode.equals("REFUSE")) {
                String code = behavior.refusalCode != null ? behavior.refusalCode : "AQ-103";
                return Reply.xml(500, fault("Client", code, "Payment refused by AquaCo (" + code + ")"));
            }
            Object[] bill = BILLS.get(account);
            if (bill == null) {
                return Reply.xml(500, fault("Client", "AQ-101", "Account not found"));
            }
            if (amount.compareTo((BigDecimal) bill[1]) > 0) {
                return Reply.xml(500, fault("Client", "AQ-102", "Payment amount exceeds the outstanding bill"));
            }
            String transactionId = (String) payments.computeIfAbsent(reference, r -> "AQ-TX-" + sequence.incrementAndGet());
            return Reply.xml(200, envelope(
                    "<aq:PayBillResponse>"
                            + "<aq:PaymentRef>" + reference + "</aq:PaymentRef>"
                            + "<aq:TransactionId>" + transactionId + "</aq:TransactionId>"
                            + "<aq:Status>SUCCESS</aq:Status>"
                            + "</aq:PayBillResponse>"));
        }

        if (body.contains("GetPaymentStatusRequest")) {
            String reference = element(body, "PaymentRef");
            Object transactionId = payments.get(reference);
            if (transactionId == null) {
                return Reply.xml(500, fault("Client", "AQ-404", "Payment reference not found"));
            }
            return Reply.xml(200, envelope(
                    "<aq:GetPaymentStatusResponse>"
                            + "<aq:PaymentRef>" + reference + "</aq:PaymentRef>"
                            + "<aq:TransactionId>" + transactionId + "</aq:TransactionId>"
                            + "<aq:Status>SUCCESS</aq:Status>"
                            + "</aq:GetPaymentStatusResponse>"));
        }

        return Reply.xml(500, fault("Client", "AQ-400", "Unknown operation"));
    }

    private static String element(String xml, String localName) {
        Matcher m = Pattern.compile("<(?:\\w+:)?" + localName + ">([^<]*)</(?:\\w+:)?" + localName + ">").matcher(xml);
        return m.find() ? m.group(1).trim() : "";
    }

    private static String envelope(String bodyContent) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\" xmlns:aq=\"urn:aquaco:billing\">"
                + "<soapenv:Body>" + bodyContent + "</soapenv:Body></soapenv:Envelope>";
    }

    private static String fault(String faultCode, String errorCode, String message) {
        return envelope("<soapenv:Fault><faultcode>soapenv:" + faultCode + "</faultcode>"
                + "<faultstring>" + message + "</faultstring>"
                + "<detail><aq:ErrorCode>" + errorCode + "</aq:ErrorCode></detail></soapenv:Fault>");
    }
}
