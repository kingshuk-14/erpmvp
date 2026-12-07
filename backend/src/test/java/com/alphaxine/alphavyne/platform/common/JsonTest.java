package com.alphaxine.alphavyne.platform.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JsonTest {
    @Test void roundTripsNestedStructures() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("a", 1L); m.put("b", List.of("x", "y")); m.put("c", Map.of("d", true)); m.put("e", null); m.put("f", new BigDecimal("1.50"));
        String s = Json.write(m);
        assertEquals("{\"a\":1,\"b\":[\"x\",\"y\"],\"c\":{\"d\":true},\"e\":null,\"f\":1.50}", s);
        Map<String, Object> back = Json.parseObject(s);
        assertEquals(1L, back.get("a"));
        assertEquals(List.of("x", "y"), back.get("b"));
        assertEquals(new BigDecimal("1.50"), back.get("f"));
    }

    @Test void escapesAndUnescapes() {
        String tricky = "quote\" backslash\\ newline\n tab\t ctrl\u0001 unicode \u20b9";
        assertEquals(tricky, Json.parse(Json.write(tricky)));
        assertEquals("\u20b9", Json.parse("\"\\u20b9\""));
    }

    @Test void integersStayExactAndBigOnesBecomeDecimals() {
        assertEquals(9007199254740993L, Json.parse("9007199254740993"));
        assertTrue(Json.parse("123456789012345678901234567890") instanceof BigDecimal);
    }

    @Test void rejectsMalformedInput() {
        for (String bad : new String[] {"", "{", "{\"a\":}", "[1,]", "{\"a\":1,}", "nul", "{\"a\" 1}", "\"unterminated", "{} x", "'single'", "[1 2]", "\"\\q\"", "01x"}) {
            assertThrows(Json.JsonException.class, () -> Json.parse(bad), bad);
        }
    }

    @Test void limitsNestingDepth() {
        String deep = "[".repeat(100) + "]".repeat(100);
        assertThrows(Json.JsonException.class, () -> Json.parse(deep));
    }

    @Test void parseObjectRequiresAnObject() {
        assertThrows(Json.JsonException.class, () -> Json.parseObject("[1]"));
    }

    @Test void writerRejectsUnsupportedTypes() {
        assertThrows(Json.JsonException.class, () -> Json.write(new Object()));
        assertThrows(Json.JsonException.class, () -> Json.write(Double.NaN));
    }
}
