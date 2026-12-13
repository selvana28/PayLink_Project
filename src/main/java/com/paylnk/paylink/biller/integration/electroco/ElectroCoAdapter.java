package com.paylnk.paylink.biller.integration.electroco;

import com.paylnk.paylink.biller.integration.api.BillNotFoundException;
import com.paylnk.paylink.biller.integration.api.BillerAdapter;
import com.paylnk.paylink.biller.integration.api.BillerInquiryRequest;
import com.paylnk.paylink.biller.integration.api.BillerInquiryResult;
import com.paylnk.paylink.biller.integration.api.BillerPaymentRequest;
import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;
import com.paylnk.paylink.biller.integration.api.BillerUnavailableException;
import com.paylnk.paylink.biller.support.BillerHttpClient;
import com.paylnk.paylink.biller.support.MiniJson;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class ElectroCoAdapter implements BillerAdapter {

    public static final String CODE = "ELECTROCO";
    private static final String JSON = "application/json";

    private final String baseUrl;
    private final BillerHttpClient http;
    private final ElectroCoRequestSigner signer;

    public ElectroCoAdapter(
            @Value("${paylink.billers.electroco.base-url:http://localhost:9001}") String baseUrl,
            @Value("${paylink.billers.timeout-millis:10000}") long timeoutMillis,
            @Value("${paylink.billers.electroco.signing-secret}") String signingSecret) {
        this.baseUrl = baseUrl;
        this.signer = new ElectroCoRequestSigner(signingSecret);
        this.http = new BillerHttpClient(Duration.ofMillis(timeoutMillis));
    }

    @Override
    public String billerCode() {
        return CODE;
    }

    @Override
    public BillerInquiryResult inquire(BillerInquiryRequest request) {
        String meter = request.subscriberIdentifier();
        BillerHttpClient.Response response;
        try {
            response = signedPost("/v2/inquiry", MiniJson.write(Map.of("meter_no", meter)));
        } catch (BillerHttpClient.TransportException e) {
            throw new BillerUnavailableException(CODE, e.getMessage());
        }
        if (response.status() == 404) {
            throw new BillNotFoundException("ElectroCo does not recognise meter number " + meter);
        }
        if (!response.isSuccess()) {
            throw new BillerUnavailableException(CODE, "HTTP " + response.status());
        }
        try {
            Map<String, Object> json = MiniJson.parseObject(response.body());
            return new BillerInquiryResult(
                    meter,
                    MiniJson.string(json, "customer_name"),
                    piastersToPounds(MiniJson.decimal(json, "due_amount_piasters")),
                    MiniJson.string(json, "currency"),
                    MiniJson.string(json, "bill_id"));
        } catch (IllegalArgumentException e) {
            throw new BillerUnavailableException(CODE, "unreadable answer");
        }
    }

    @Override
    public BillerPaymentResult submitPayment(BillerPaymentRequest request) {
        long piasters;
        try {
            piasters = poundsToPiasters(request.amount());
        } catch (ArithmeticException e) {
            return BillerPaymentResult.refused("INVALID_AMOUNT", "Amount has more than 2 decimal places");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("partner_ref", request.paymentReference());
        body.put("meter_no", request.subscriberIdentifier());
        body.put("amount_piasters", piasters);
        BillerHttpClient.Response response;
        try {
            response = signedPost("/v2/payments", MiniJson.write(body));
        } catch (BillerHttpClient.TransportException e) {
            return BillerPaymentResult.unknown("TRANSPORT_" + e.kind(), e.getMessage());
        }
        return toResult(response);
    }

    @Override
    public BillerPaymentResult queryStatus(String paymentReference) {
        BillerHttpClient.Response response;
        try {
            String path = "/v2/payments/" + paymentReference;
            response = http.get(baseUrl + path, signer.headers("GET", path, "", now()));
        } catch (BillerHttpClient.TransportException e) {
            return BillerPaymentResult.unknown("TRANSPORT_" + e.kind(), e.getMessage());
        }
        if (response.status() == 404) {
            return BillerPaymentResult.notFound();
        }
        return toResult(response);
    }

    private BillerPaymentResult toResult(BillerHttpClient.Response response) {
        try {
            Map<String, Object> json = MiniJson.parseObject(response.body());
            if (response.isSuccess() && "SETTLED".equals(MiniJson.string(json, "state"))) {
                return BillerPaymentResult.confirmed(MiniJson.string(json, "txn_id"));
            }
            if (response.status() >= 400 && response.status() < 500) {
                return BillerPaymentResult.refused(MiniJson.string(json, "error_code"), MiniJson.string(json, "error_message"));
            }
        } catch (IllegalArgumentException e) {
            // fall through: an unreadable answer is ambiguous
        }
        return BillerPaymentResult.unknown("AMBIGUOUS_RESPONSE", "ElectroCo answered HTTP " + response.status());
    }

    private BillerHttpClient.Response signedPost(String path, String body) throws BillerHttpClient.TransportException {
        return http.post(baseUrl + path, JSON, body, signer.headers("POST", path, body, now()));
    }

    private static long now() {
        return Instant.now().getEpochSecond();
    }

    static long poundsToPiasters(BigDecimal pounds) {
        return pounds.movePointRight(2).setScale(0, java.math.RoundingMode.UNNECESSARY).longValueExact();
    }

    static BigDecimal piastersToPounds(BigDecimal piasters) {
        return piasters == null ? null : piasters.movePointLeft(2).setScale(2);
    }
}