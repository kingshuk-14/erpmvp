package com.alphaxine.alphavyne.fi.internal.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Depreciation arithmetic in integer minor units. These are the two general-purpose methods; they contain NO statutory rates or lives: those are
 * configuration (asset classes, per asset) and need to come from the company's accounting policy and the applicable law (see docs/APPROVALS_REQUIRED.md A-13).
 * Rounding: HALF_UP to the minor unit, once per asset and month; the last month of a straight-line life absorbs the remainder exactly.
 */
public final class Depreciation {
    private Depreciation() {}

    /** Straight line over the remaining life: (basis - residual - accumulated) / remaining months, so the final month clears the remainder. */
    public static long straightLine(long basis, long residual, long accumulated, int lifeMonths, int monthsDone) {
        if (lifeMonths <= 0 || monthsDone >= lifeMonths) return 0;
        long remaining = basis - residual - accumulated;
        if (remaining <= 0) return 0;
        int left = lifeMonths - monthsDone;
        if (left == 1) return remaining;
        return BigDecimal.valueOf(remaining).divide(BigDecimal.valueOf(left), 0, RoundingMode.HALF_UP).longValueExact();
    }

    /** Declining balance: net book value x annual rate / 12 (rate in basis points), never below the residual value. */
    public static long decliningBalance(long basis, long residual, long accumulated, int rateBp) {
        long nbv = basis - accumulated;
        if (rateBp <= 0 || nbv <= residual) return 0;
        long d = BigDecimal.valueOf(nbv).multiply(BigDecimal.valueOf(rateBp)).divide(BigDecimal.valueOf(120_000L), 0, RoundingMode.HALF_UP).longValueExact();
        return Math.min(d, nbv - residual);
    }

    public static long month(String method, long basis, long residual, long accumulated, int lifeMonths, int rateBp, int monthsDone) {
        return "DECLINING_BALANCE".equals(method) ? decliningBalance(basis, residual, accumulated, rateBp) : straightLine(basis, residual, accumulated, lifeMonths, monthsDone);
    }
}
