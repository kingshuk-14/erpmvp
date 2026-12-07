package com.alphaxine.alphavyne.platform.masterdata.api;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Money conversion rule, in one place (documented in docs/DECISIONS.md, FX rounding):
 * amounts are integer minor units; converted = round_half_up( minor / 10^fromMinorUnits * rate * 10^toMinorUnits ),
 * computed in exact BigDecimal arithmetic. HALF_UP rounds a tie away from zero.
 */
public final class CurrencyMath {
    private CurrencyMath() {}

    /** Rates are stored with 10 decimals; this is the form used in calculations so a stored rate reproduces the conversion. */
    public static BigDecimal storedScale(BigDecimal rate) { return rate.setScale(10, RoundingMode.HALF_EVEN); }

    /** @throws ArithmeticException if the result does not fit in a long. */
    public static long convert(long minor, int fromMinorUnits, int toMinorUnits, BigDecimal rate) {
        BigDecimal v = BigDecimal.valueOf(minor).movePointLeft(fromMinorUnits).multiply(rate).movePointRight(toMinorUnits);
        return v.setScale(0, RoundingMode.HALF_UP).longValueExact();
    }
}
