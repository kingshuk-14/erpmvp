package com.alphaxine.alphavyne.platform.migration.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/** Parsing rules shared by all importers, so a column means the same thing everywhere: dates YYYY-MM-DD, decimals with a dot, no thousands separators. */
public final class ImportParse {
    private ImportParse() {}

    public static LocalDate date(String s) {
        try { return LocalDate.parse(s.trim()); }
        catch (DateTimeParseException | NullPointerException e) { throw new IllegalArgumentException("'" + s + "' is not a date; use YYYY-MM-DD."); }
    }

    public static BigDecimal decimal(String s) {
        if (s == null || s.isBlank()) throw new IllegalArgumentException("a number is required.");
        String t = s.trim();
        if (!t.matches("[-+]?\\d+(\\.\\d+)?")) throw new IllegalArgumentException("'" + s + "' is not a number; use digits with a dot for decimals and no thousands separators (for example 1234.56).");
        return new BigDecimal(t);
    }

    /** Major units (1234.56) to minor units (123456) for a currency with {@code minorUnits} decimals; more decimals than the currency has is an error, not a rounding. */
    public static long money(String s, int minorUnits) {
        BigDecimal d = decimal(s);
        BigDecimal stripped = d.stripTrailingZeros();
        if (stripped.scale() > minorUnits) throw new IllegalArgumentException("'" + s + "' has more decimals than the currency allows (" + minorUnits + ").");
        BigDecimal minor = d.movePointRight(minorUnits);
        if (minor.abs().compareTo(new BigDecimal("1000000000000000")) > 0) throw new IllegalArgumentException("'" + s + "' is too large.");
        return minor.longValueExact();
    }

    /** A quantity in whole thousandths (at most 3 decimals, not negative). */
    public static long qtyMilli(String s) {
        BigDecimal d = decimal(s);
        if (d.signum() < 0) throw new IllegalArgumentException("a quantity must not be negative.");
        if (d.stripTrailingZeros().scale() > 3) throw new IllegalArgumentException("a quantity may have at most 3 decimals.");
        BigDecimal milli = d.movePointRight(3);
        if (milli.compareTo(new BigDecimal("1000000000000000")) > 0) throw new IllegalArgumentException("'" + s + "' is too large.");
        return milli.longValueExact();
    }

    /** Whole number of at most {@code max} (used for months, years, days). */
    public static long whole(String s, long min, long max) {
        BigDecimal d = decimal(s);
        if (d.stripTrailingZeros().scale() > 0) throw new IllegalArgumentException("'" + s + "' must be a whole number.");
        long v = d.longValueExact();
        if (v < min || v > max) throw new IllegalArgumentException("'" + s + "' must be between " + min + " and " + max + ".");
        return v;
    }

    /** A three-letter upper-case currency code (whether it exists is the owning module's check). */
    public static String currency(String s) {
        if (s == null || !s.trim().matches("[A-Z]{3}")) throw new IllegalArgumentException("'" + s + "' is not a currency code; use three capital letters, e.g. INR.");
        return s.trim();
    }

    /** A date that must lie within [min, max]: catches the 1900-01-01 and 2099-12-31 placeholders and swapped day/month that legacy extracts contain. */
    public static LocalDate dateBetween(String s, LocalDate min, LocalDate max) {
        LocalDate d = date(s);
        if (d.isBefore(min) || d.isAfter(max)) throw new IllegalArgumentException("'" + s + "' is outside the plausible range " + min + " to " + max + ".");
        return d;
    }

    /** An amount that must not be negative (legacy extracts carry the sign in the column, not in the number). */
    public static long nonNegativeMoney(String s, int minorUnits) {
        long v = money(s, minorUnits);
        if (v < 0) throw new IllegalArgumentException("'" + s + "' is negative; this column is unsigned: put the amount in the debit or credit column that carries its sign.");
        return v;
    }
}
