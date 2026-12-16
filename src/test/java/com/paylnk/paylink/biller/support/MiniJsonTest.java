package com.paylnk.paylink.biller.support;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MiniJsonTest {

    @Test
    void numbersAreExactDecimalsNeverDoubles() {
        Map<String, Object> json = MiniJson.parseObject("{\"amount\": 350.10, \"big\": 12345678901234567.89}");
        assertEquals(new BigDecimal("350.10"), MiniJson.decimal(json, "amount"));
        assertEquals(new BigDecimal("12345678901234567.89"), MiniJson.decimal(json, "big"));
    }

    @Test
    void parsesNestedStructuresAndEscapes() {
        Map<String, Object> json = MiniJson.parseObject("{\"a\":[1,true,null,\"x\\n\\\"y\\\"\"],\"b\":{\"c\":\"\\u0041\"}}");
        List<?> a = (List<?>) json.get("a");
        assertEquals(4, a.size());
        assertEquals("x\n\"y\"", a.get(3));
        assertEquals("A", MiniJson.string((Map<String, Object>) json.get("b"), "c"));
    }

    @Test
    void writeThenParseRoundTrips() {
        String text = MiniJson.write(Map.of("amount", new BigDecimal("1.50")));
        assertEquals("{\"amount\":1.50}", text);
        assertEquals(new BigDecimal("1.50"), MiniJson.decimal(MiniJson.parseObject(text), "amount"));
    }

    @Test
    void rejectsBrokenJson() {
        assertThrows(IllegalArgumentException.class, () -> MiniJson.parse("{\"a\":"));
        assertThrows(IllegalArgumentException.class, () -> MiniJson.parse("{\"a\":1} trailing"));
        assertThrows(IllegalArgumentException.class, () -> MiniJson.parseObject("[1,2]"));
    }
}