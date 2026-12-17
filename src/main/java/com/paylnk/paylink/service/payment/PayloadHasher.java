package com.paylnk.paylink.service.payment;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

/**
 * SHA-256 over the business fields of a payment request (never the idempotency key itself).
 * The input is canonical: the amount is normalised to 2 decimals and the extra fields are sorted,
 * so logically equal requests always give the same hash.
 */
@Component
public class PayloadHasher {

    public String hash(Long billerServiceId, String subscriberIdentifier, BigDecimal amount,
                       Long payerAccountId, Long agentAccountId, Map<String, String> fields) {
        StringBuilder canonical = new StringBuilder()
                .append("service=").append(billerServiceId)
                .append("|subscriber=").append(subscriberIdentifier == null ? "" : subscriberIdentifier.trim())
                .append("|amount=").append(amount.setScale(2, java.math.RoundingMode.UNNECESSARY).toPlainString())
                .append("|payer=").append(payerAccountId)
                .append("|agent=").append(agentAccountId == null ? "-" : agentAccountId.toString());

        Map<String, String> sorted = new TreeMap<>(fields == null ? Map.of() : fields);
        sorted.forEach((k, v) -> canonical.append("|f.").append(k).append('=').append(v));

        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
