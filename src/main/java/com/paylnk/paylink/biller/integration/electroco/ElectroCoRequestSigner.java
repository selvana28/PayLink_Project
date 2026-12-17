package com.paylnk.paylink.biller.integration.electroco;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.Map;

final class ElectroCoRequestSigner {

    private final byte[] secret;

    ElectroCoRequestSigner(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("ElectroCo signing secret must be configured");
        }
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    Map<String, String> headers(String method, String path, String body, long epochSeconds) {
        String timestamp = Long.toString(epochSeconds);
        String payload = method + "\n" + path + "\n" + timestamp + "\n" + (body == null ? "" : body);
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            String signature = HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
            return Map.of("X-Timestamp", timestamp, "X-Signature", signature);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
    }
}