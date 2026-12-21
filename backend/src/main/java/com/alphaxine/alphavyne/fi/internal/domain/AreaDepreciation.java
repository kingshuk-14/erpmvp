package com.alphaxine.alphavyne.fi.internal.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Depreciation arithmetic of the depreciation areas (FI-106), integer minor units. Straight line and written-down value are those of {@link Depreciation}; this class adds units of production and manual
 * depreciation. No rate, life or method is built in: they come from configuration rows. Rounding is HALF_UP to the minor unit; the last unit of a units-of-production asset absorbs the remainder exactly.
 */
public final class AreaDepreciation {
    private AreaDepreciation() {}

    /** Units of production: (base - residual) x units of the period / total units, never more than what is left, and the remainder when the total is reached. */
    public static long units(long basis, long residual, long accumulated, long unitsPeriod, long unitsTotal, long unitsDone) {
        long remaining = basis - residual - accumulated;
        if (unitsTotal <= 0 || unitsPeriod <= 0 || remaining <= 0) return 0;
        if (unitsDone + unitsPeriod >= unitsTotal) return remaining;
        long d = BigDecimal.valueOf(basis - residual).multiply(BigDecimal.valueOf(unitsPeriod)).divide(BigDecimal.valueOf(unitsTotal), 0, RoundingMode.HALF_UP).longValueExact();
        return Math.min(d, remaining);
    }

    /** Manual depreciation: the amount keyed, never below zero and never past the residual value. */
    public static long manual(long basis, long residual, long accumulated, long keyed) {
        long remaining = basis - residual - accumulated;
        return Math.max(0, Math.min(keyed, remaining));
    }

    /** The share of an amount in basis points, HALF_UP. */
    public static long share(long amount, long bp) {
        return BigDecimal.valueOf(amount).multiply(BigDecimal.valueOf(bp)).divide(BigDecimal.valueOf(10_000L), 0, RoundingMode.HALF_UP).longValueExact();
    }
}
