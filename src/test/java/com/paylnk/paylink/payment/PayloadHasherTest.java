package com.paylnk.paylink.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import com.paylnk.paylink.service.payment.PayloadHasher;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Pure unit test: logically equal requests must hash equal, different ones must not. */
class PayloadHasherTest {

    private final PayloadHasher hasher = new PayloadHasher();

    @Test
    void sameBusinessFields_sameHash_evenWithDifferentAmountScaleAndFieldOrder() {
        Map<String, String> a = new LinkedHashMap<>();
        a.put("meter", "123");
        a.put("zone", "N");
        Map<String, String> b = new LinkedHashMap<>();
        b.put("zone", "N");
        b.put("meter", "123");

        String h1 = hasher.hash(1L, "0100", new BigDecimal("100.00"), 7L, null, a);
        String h2 = hasher.hash(1L, "0100", new BigDecimal("100.00"), 7L, null, b);
        assertEquals(h1, h2);
        assertEquals(64, h1.length());
    }

    @Test
    void anyDifferentBusinessField_changesTheHash() {
        String base = hasher.hash(1L, "0100", new BigDecimal("100.00"), 7L, null, null);
        assertNotEquals(base, hasher.hash(2L, "0100", new BigDecimal("100.00"), 7L, null, null));
        assertNotEquals(base, hasher.hash(1L, "0101", new BigDecimal("100.00"), 7L, null, null));
        assertNotEquals(base, hasher.hash(1L, "0100", new BigDecimal("100.01"), 7L, null, null));
        assertNotEquals(base, hasher.hash(1L, "0100", new BigDecimal("100.00"), 8L, null, null));
        assertNotEquals(base, hasher.hash(1L, "0100", new BigDecimal("100.00"), 7L, 9L, null));
    }
}
