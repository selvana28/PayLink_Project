package com.paylnk.paylink.biller.integration.topupnet;

import com.paylnk.paylink.biller.integration.api.BillNotFoundException;
import com.paylnk.paylink.biller.integration.api.BillerAdapter;
import com.paylnk.paylink.biller.integration.api.BillerCallback;
import com.paylnk.paylink.biller.integration.api.BillerInquiryRequest;
import com.paylnk.paylink.biller.integration.api.BillerInquiryResult;
import com.paylnk.paylink.biller.integration.api.BillerPaymentRequest;
import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;
import com.paylnk.paylink.biller.integration.api.BillerPaymentStatus;
import com.paylnk.paylink.biller.integration.api.BillerUnavailableException;
import com.paylnk.paylink.biller.support.BillerHttpClient;
import com.paylnk.paylink.biller.support.MiniJson;
import com.paylnk.paylink.exception.PaylinkException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class TopUpNetAdapter implements BillerAdapter {

    public static final String CODE = "TOPUPNET";
    private static final String JSON = "application/json";
    static final String CALLBACK_TOKEN_HEADER = "x-callback-token";

    private final String baseUrl;
    private final String callbackToken;
    private final BillerHttpClient http;

    public TopUpNetAdapter(
            @Value("${paylink.billers.topupnet.base-url:http://localhost:9003}") String baseUrl,
            @Value("${paylink.billers.topupnet.callback-token:topupnet-callback-secret}") String callbackToken,
            @Value("${paylink.billers.timeout-millis:10000}") long timeoutMillis) {
        this.baseUrl = baseUrl;
        this.callbackToken = callbackToken;
        this.http = new BillerHttpClient(Duration.ofMillis(timeoutMillis));
    }

    @Override
    public String billerCode() {
        return CODE;
    }

    @Override
    public boolean supportsCallbacks() {
        return true;
    }

    /** TopUpNet has no bill: the inquiry validates the phone number and echoes the chosen amount. */
    @Override
    public BillerInquiryResult inquire(BillerInquiryRequest request) {
        BillerHttpClient.Response response;
        try {
            response = http.post(baseUrl + "/api/validate", JSON,
                    MiniJson.write(Map.of("msisdn", request.subscriberIdentifier())), Map.of());
        } catch (BillerHttpClient.TransportException e) {
            throw new BillerUnavailableException(CODE, e.getMessage());
        }
        if (response.status() == 422) {
            throw new BillNotFoundException(request.subscriberIdentifier() + " is not a valid mobile number");
        }
        if (!response.isSuccess()) {
            throw new BillerUnavailableException(CODE, "HTTP " + response.status());
        }
        try {
            Map<String, Object> json = MiniJson.parseObject(response.body());
            if (!MiniJson.bool(json, "eligible")) {
                throw new BillNotFoundException(request.subscriberIdentifier() + " cannot receive top-ups");
            }
            return new BillerInquiryResult(request.subscriberIdentifier(), MiniJson.string(json, "operator"),
                    request.requestedAmount(), "EGP", null);
        } catch (IllegalArgumentException e) {
            throw new BillerUnavailableException(CODE, "unreadable answer");
        }
    }

    @Override
    public BillerPaymentResult submitPayment(BillerPaymentRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("reference", request.paymentReference());
        body.put("msisdn", request.subscriberIdentifier());
        body.put("amount", request.amount());
        body.put("callback_url", request.callbackUrl());
        BillerHttpClient.Response response;
        try {
            response = http.post(baseUrl + "/api/topups", JSON, MiniJson.write(body), Map.of());
        } catch (BillerHttpClient.TransportException e) {
            return BillerPaymentResult.unknown("TRANSPORT_" + e.kind(), e.getMessage());
        }
        try {
            Map<String, Object> json = MiniJson.parseObject(response.body());
            if (response.isSuccess() && "ACCEPTED".equals(MiniJson.string(json, "status"))) {
                // Not final: the payment stays SENT_TO_BILLER until the callback arrives.
                return BillerPaymentResult.pending(MiniJson.string(json, "topup_id"));
            }
            if (response.status() >= 400 && response.status() < 500) {
                return BillerPaymentResult.refused(MiniJson.string(json, "error"), MiniJson.string(json, "message"));
            }
        } catch (IllegalArgumentException e) {
            // ambiguous
        }
        return BillerPaymentResult.unknown("AMBIGUOUS_RESPONSE", "TopUpNet answered HTTP " + response.status());
    }

    @Override
    public BillerPaymentResult queryStatus(String paymentReference) {
        BillerHttpClient.Response response;
        try {
            response = http.get(baseUrl + "/api/topups/" + paymentReference, Map.of());
        } catch (BillerHttpClient.TransportException e) {
            return BillerPaymentResult.unknown("TRANSPORT_" + e.kind(), e.getMessage());
        }
        if (response.status() == 404) {
            return BillerPaymentResult.notFound();
        }
        try {
            Map<String, Object> json = MiniJson.parseObject(response.body());
            String status = MiniJson.string(json, "status");
            if (response.isSuccess() && status != null) {
                switch (status) {
                    case "SUCCESS":
                        return BillerPaymentResult.confirmed(MiniJson.string(json, "topup_id"));
                    case "FAILED":
                        return BillerPaymentResult.refused("TOPUP_FAILED", "TopUpNet reported that the top-up failed");
                    case "PENDING":
                        return BillerPaymentResult.pending(MiniJson.string(json, "topup_id"));
                    default:
                        break;
                }
            }
        } catch (IllegalArgumentException e) {
            // ambiguous
        }
        return BillerPaymentResult.unknown("AMBIGUOUS_RESPONSE", "TopUpNet answered HTTP " + response.status());
    }

    @Override
    public BillerCallback parseCallback(String rawBody, Map<String, String> headers) {
        if (!callbackToken.equals(headers.get(CALLBACK_TOKEN_HEADER))) {
            throw new PaylinkException("INVALID_CALLBACK_TOKEN", "Callback token is missing or wrong",
                    HttpStatus.UNAUTHORIZED);
        }
        Map<String, Object> json;
        try {
            json = MiniJson.parseObject(rawBody);
        } catch (IllegalArgumentException e) {
            throw new PaylinkException("INVALID_CALLBACK", "Callback body is not valid JSON", HttpStatus.BAD_REQUEST);
        }
        String reference = MiniJson.string(json, "reference");
        String status = MiniJson.string(json, "status");
        if (reference == null || reference.isBlank() || status == null) {
            throw new PaylinkException("INVALID_CALLBACK", "Callback needs reference and status", HttpStatus.BAD_REQUEST);
        }
        BillerPaymentStatus mapped = switch (status.toLowerCase()) {
            case "success" -> BillerPaymentStatus.CONFIRMED;
            case "failed" -> BillerPaymentStatus.REFUSED;
            default -> throw new PaylinkException("INVALID_CALLBACK", "Unknown callback status: " + status,
                    HttpStatus.BAD_REQUEST);
        };
        return new BillerCallback(CODE, reference, mapped, MiniJson.string(json, "topup_id"),
                MiniJson.string(json, "reason"), rawBody);
    }
}