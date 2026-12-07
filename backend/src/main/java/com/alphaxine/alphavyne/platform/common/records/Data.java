package com.alphaxine.alphavyne.platform.common.records;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Typed access to the loosely typed {@code data} maps of documents (numbers arrive as Long, Integer, BigDecimal or Double). */
public final class Data {
    private Data() {}

    public static String str(Map<String, Object> m, String key) {
        Object v = m == null ? null : m.get(key);
        return v == null ? null : String.valueOf(v).trim().isEmpty() ? null : String.valueOf(v).trim();
    }

    /** Integral value (money in minor units, counts); a non-integral number is an error, not rounded. */
    public static long lng(Map<String, Object> m, String key) {
        Object v = m == null ? null : m.get(key);
        if (v == null) return 0L;
        BigDecimal d = dec(v);
        try { return d.longValueExact(); } catch (ArithmeticException e) { throw new IllegalArgumentException(key + " must be a whole number"); }
    }

    public static BigDecimal dec(Map<String, Object> m, String key) { return dec(m == null ? null : m.get(key)); }

    public static BigDecimal dec(Object v) {
        if (v == null) return BigDecimal.ZERO;
        if (v instanceof BigDecimal b) return b;
        if (v instanceof Double || v instanceof Float) return BigDecimal.valueOf(((Number) v).doubleValue());
        if (v instanceof Number n) return BigDecimal.valueOf(n.longValue());
        try { return new BigDecimal(String.valueOf(v).trim()); } catch (NumberFormatException e) { throw new IllegalArgumentException("not a number: " + v); }
    }

    public static boolean bool(Map<String, Object> m, String key) {
        Object v = m == null ? null : m.get(key);
        return v instanceof Boolean b ? b : v != null && "true".equalsIgnoreCase(String.valueOf(v));
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> lines(Map<String, Object> m) {
        Object v = m == null ? null : m.get("lines");
        List<Map<String, Object>> out = new ArrayList<>();
        if (v instanceof List<?> l) for (Object o : l) if (o instanceof Map<?, ?> x) out.add(new LinkedHashMap<>((Map<String, Object>) x));
        return out;
    }

    public static Map<String, Object> mapOf(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return m;
    }
}
