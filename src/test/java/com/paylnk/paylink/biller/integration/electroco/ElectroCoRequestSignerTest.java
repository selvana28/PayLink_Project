package com.paylnk.paylink.biller.integration.electroco;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Same package as the adapter on purpose: the signer and the piaster conversion are package-private.
 * Pins the ElectroCo v2 signing contract independently of the mock server.
 */
class ElectroCoRequestSignerTest {

    private static final String SECRET = "unit-test-secret";

    /** Independent re-implementation of: hex HMAC-SHA256(secret, METHOD \n PATH \n TIMESTAMP \n BODY). */
    private static String expected(String secret, String method, String path, long ts, String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String payload = method + "\n" + path + "\n" + ts + "\n" + body;
        return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void signatureIsHexHmacSha256OverMethodPathTimestampAndBody() throws Exception {
        String body = "{\"partner_ref\":\"PAY-1\",\"meter_no\":\"1234567\",\"amount_piasters\":35000}";

        Map<String, String> headers = new ElectroCoRequestSigner(SECRET).headers("POST", "/v2/payments", body, 1_700_000_000L);

        assertEquals("1700000000", headers.get("X-Timestamp"));
        assertEquals(expected(SECRET, "POST", "/v2/payments", 1_700_000_000L, body), headers.get("X-Signature"));
    }

    @Test
    void aGetWithoutABodySignsAnEmptyBody() throws Exception {
        ElectroCoRequestSigner signer = new ElectroCoRequestSigner(SECRET);

        assertEquals(expected(SECRET, "GET", "/v2/payments/PAY-1", 42L, ""),
                signer.headers("GET", "/v2/payments/PAY-1", "", 42L).get("X-Signature"));
        assertEquals(signer.headers("GET", "/v2/payments/PAY-1", "", 42L).get("X-Signature"),
                signer.headers("GET", "/v2/payments/PAY-1", null, 42L).get("X-Signature"));
    }

    @Test
    void changingAnyPartOfTheRequestChangesTheSignature() {
        ElectroCoRequestSigner signer = new ElectroCoRequestSigner(SECRET);
        String base = signer.headers("POST", "/v2/payments", "{\"a\":1}", 100L).get("X-Signature");

        assertNotEquals(base, signer.headers("GET", "/v2/payments", "{\"a\":1}", 100L).get("X-Signature"), "method");
        assertNotEquals(base, signer.headers("POST", "/v2/inquiry", "{\"a\":1}", 100L).get("X-Signature"), "path");
        assertNotEquals(base, signer.headers("POST", "/v2/payments", "{\"a\":1}", 101L).get("X-Signature"), "timestamp");
        assertNotEquals(base, signer.headers("POST", "/v2/payments", "{\"a\":2}", 100L).get("X-Signature"), "body");
        assertNotEquals(base, new ElectroCoRequestSigner("other").headers("POST", "/v2/payments", "{\"a\":1}", 100L)
                .get("X-Signature"), "secret");
        assertEquals(base, signer.headers("POST", "/v2/payments", "{\"a\":1}", 100L).get("X-Signature"), "deterministic");
    }

    @Test
    void aMissingSigningSecretFailsFastAtStartup() {
        assertThrows(IllegalArgumentException.class, () -> new ElectroCoRequestSigner(null));
        assertThrows(IllegalArgumentException.class, () -> new ElectroCoRequestSigner("   "));
        assertThrows(IllegalArgumentException.class, () -> new ElectroCoAdapter("http://localhost:1", 500, ""));
    }

    // ---- pounds <-> piasters ---------------------------------------------------------------

    @Test
    void poundsAreConvertedToIntegerPiastersExactly() {
        assertEquals(35_000L, ElectroCoAdapter.poundsToPiasters(new BigDecimal("350.00")));
        assertEquals(35_000L, ElectroCoAdapter.poundsToPiasters(new BigDecimal("350")));
        assertEquals(35_000L, ElectroCoAdapter.poundsToPiasters(new BigDecimal("350.0")));
        assertEquals(35_025L, ElectroCoAdapter.poundsToPiasters(new BigDecimal("350.25")));
        assertEquals(1L, ElectroCoAdapter.poundsToPiasters(new BigDecimal("0.01")));
        assertEquals(10_000L, ElectroCoAdapter.poundsToPiasters(new BigDecimal("1E+2")));
        // 19.99 is the classic double trap: 19.99 * 100 = 1998.9999999999998 in floating point
        assertEquals(1_999L, ElectroCoAdapter.poundsToPiasters(new BigDecimal("19.99")));
    }

    @Test
    void aFractionOfAPiasterIsNeverRoundedSilently() {
        assertThrows(ArithmeticException.class, () -> ElectroCoAdapter.poundsToPiasters(new BigDecimal("10.005")));
        assertThrows(ArithmeticException.class, () -> ElectroCoAdapter.poundsToPiasters(new BigDecimal("0.001")));
    }

    @Test
    void piastersComeBackAsPoundsWithTwoDecimals() {
        assertEquals(new BigDecimal("350.00"), ElectroCoAdapter.piastersToPounds(new BigDecimal("35000")));
        assertEquals(new BigDecimal("0.01"), ElectroCoAdapter.piastersToPounds(new BigDecimal("1")));
        assertEquals(new BigDecimal("120.75"), ElectroCoAdapter.piastersToPounds(new BigDecimal("12075")));
        assertNull(ElectroCoAdapter.piastersToPounds(null));
    }
}
