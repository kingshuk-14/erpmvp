package com.alphaxine.alphavyne.platform.common.records;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

/** Quantities are held as whole thousandths ("milli" units, 3 decimals) so stock arithmetic is exact; documents show them as Long or BigDecimal. */
public final class Qty {
    private Qty() {}

    public static long milli(Object v) {
        if (v == null) return 0L;
        BigDecimal d = Data.dec(v);
        try { return d.movePointRight(3).longValueExact(); } catch (ArithmeticException e) { throw new IllegalArgumentException("quantity has more than 3 decimals: " + v); }
    }

    public static long milli(Map<String, Object> m, String key) { return milli(m == null ? null : m.get(key)); }

    /** Document representation of a milli quantity: a whole number as Long, otherwise a BigDecimal with at most 3 decimals. */
    public static Object of(long milli) {
        BigDecimal d = BigDecimal.valueOf(milli, 3).stripTrailingZeros();
        return d.scale() <= 0 ? (Object) d.longValueExact() : d;
    }

    public static String text(long milli) { return BigDecimal.valueOf(milli, 3).stripTrailingZeros().toPlainString(); }

    /** quantity (milli) times unit price (minor units per unit), rounded half up to minor units. */
    public static long value(long milli, long unitPrice) {
        return BigDecimal.valueOf(milli).multiply(BigDecimal.valueOf(unitPrice)).divide(BigDecimal.valueOf(1000), 0, RoundingMode.HALF_UP).longValueExact();
    }
}
