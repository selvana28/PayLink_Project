package com.paylnk.paylink.mockbillers;

import com.paylnk.paylink.biller.support.MiniJson;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

public class ElectroCoMockServer extends MockBillerServer {

    private static final Map<String, Object[]> BILLS = Map.of(
            "1234567", new Object[]{"Sara Ahmed", new BigDecimal("350.00")},
            "7654321", new Object[]{"Omar Hassan", new BigDecimal("120.75")});

    public static final String DEFAULT_SECRET = "electroco-dev-secret";
    private static final long MAX_CLOCK_SKEW_SECONDS = 300;

    private final AtomicLong sequence = new AtomicLong(1000);
    private final byte[] secret;

    public ElectroCoMockServer(int port) {
        this(port, DEFAULT_SECRET);
    }

    public ElectroCoMockServer(int port, String secret) {
        super(port, null);
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    private boolean signatureIsValid(Request request) {
        try {
            String timestamp = request.header("x-timestamp");
            String signature = request.header("x-signature");
            if (timestamp == null || signature == null) {
                return false;
            }
            if (Math.abs(Instant.now().getEpochSecond() - Long.parseLong(timestamp)) > MAX_CLOCK_SKEW_SECONDS) {
                return false;
            }
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            String payload = request.method() + "\n" + request.path() + "\n" + timestamp + "\n" + request.body();
            String expected = HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
            return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), signature.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    protected Reply route(Request request) {
        String path = request.path();

        if (path.startsWith("/v2/") && !signatureIsValid(request)) {
            return Reply.json(401, Map.of("error_code", "INVALID_SIGNATURE", "error_message", "Missing or wrong signature"));
        }

        if (path.equals("/v1/inquiry") || path.equals("/v1/payments") || path.startsWith("/v1/payments/")) {
            return Reply.json(410, Map.of("error_code", "API_VERSION_RETIRED", "error_message", "Use /v2"));
        }

        if (path.equals("/v2/inquiry") && request.method().equals("POST")) {
            String meter = MiniJson.string(MiniJson.parseObject(request.body()), "meter_no");
            Object[] bill = BILLS.get(meter);
            if (bill == null) {
                return Reply.json(404, Map.of("error_code", "METER_NOT_FOUND", "error_message", "Unknown meter " + meter));
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("meter_no", meter);
            out.put("customer_name", bill[0]);
            out.put("due_amount_piasters", ((BigDecimal) bill[1]).movePointRight(2).longValueExact());
            out.put("currency", "EGP");
            out.put("bill_id", "EB-" + meter);
            return Reply.json(200, out);
        }

        if (path.equals("/v2/payments") && request.method().equals("POST")) {
            if (behavior.mode.equals("ERROR")) {
                return Reply.json(500, Map.of("error_code", "INTERNAL_ERROR"));
            }
            Map<String, Object> in = MiniJson.parseObject(request.body());
            String reference = MiniJson.string(in, "partner_ref");
            if (behavior.mode.equals("REFUSE")) {
                return Reply.json(422, Map.of("error_code", "PAYMENT_DECLINED", "error_message", "Meter account is closed"));
            }
            BigDecimal amount = MiniJson.decimal(in, "amount_piasters");
            if (amount == null || amount.signum() <= 0 || amount.scale() > 0 && amount.stripTrailingZeros().scale() > 0) {
                return Reply.json(422, Map.of("error_code", "INVALID_AMOUNT", "error_message", "amount_piasters must be a positive integer"));
            }
            Map<String, Object> stored = (Map<String, Object>) payments.computeIfAbsent(reference, r -> {
                Map<String, Object> p = new LinkedHashMap<>();
                p.put("state", "SETTLED");
                p.put("txn_id", "EC-" + sequence.incrementAndGet());
                p.put("partner_ref", r);
                p.put("amount_piasters", amount.longValue());
                return p;
            });
            return Reply.json(200, stored);
        }

        if (path.startsWith("/v2/payments/") && request.method().equals("GET")) {
            Object stored = payments.get(path.substring("/v2/payments/".length()));
            return stored == null
                    ? Reply.json(404, Map.of("error_code", "PAYMENT_NOT_FOUND"))
                    : Reply.json(200, stored);
        }

        return Reply.json(404, Map.of("error_code", "NOT_FOUND"));
    }

    @SuppressWarnings("unchecked")
    public long storedAmountPiasters(String reference) {
        Map<String, Object> stored = (Map<String, Object>) payments.get(reference);
        return ((Number) stored.get("amount_piasters")).longValue();
    }
}
