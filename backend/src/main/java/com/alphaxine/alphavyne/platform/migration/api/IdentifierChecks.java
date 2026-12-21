package com.alphaxine.alphavyne.platform.migration.api;

import java.util.regex.Pattern;

/**
 * Tax-identifier tests for migration files (WP-15). Since A-814 (Tax Adviser SME, 2026-12-08) the GSTIN and PAN tests are the platform validator of WP-10 ({@code TaxIdCheck}) with its
 * CONFIGURED state codes (a15.gstin.state_codes) and PAN holder letters (a15.pan.holder_letters): the master-data module installs itself with {@link #configure(Validator)} when it
 * starts, so an importer and the business-partner form can never disagree. The TAN rule stays here (the WP-10 validator has none). A row is rejected with the reason; the tests prove
 * a string is well formed, never that a registration exists. When no validator is installed (a bare unit test without master data) the local SHAPE checks below are used, which
 * are stricter than nothing and carry no state or holder list.
 */
public final class IdentifierChecks {
    private static final Pattern GSTIN = Pattern.compile("[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]");
    private static final Pattern PAN = Pattern.compile("[A-Z]{5}[0-9]{4}[A-Z]");
    private static final Pattern TAN = Pattern.compile("[A-Z]{4}[0-9]{5}[A-Z]");
    private static final String ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";

    private static volatile Validator validator;

    /** The configured GSTIN/PAN tests; each returns null when the value passes, otherwise the reason. Implemented by the master-data module. */
    public interface Validator {
        /** Null when {@code v} is a GSTIN (15 characters) that passes the configured check, else the reason. */
        String gstinProblem(String v);
        /** Null when {@code v} is a PAN (10 characters) that passes the configured check, else the reason. */
        String panProblem(String v);
    }

    private IdentifierChecks() {}

    /** Installs the configured validator (null removes it, for tests). */
    public static void configure(Validator v) { validator = v; }

    /** True when the configured platform validator is in use (false: the local shape checks only). */
    public static boolean usesConfiguredValidator() { return validator != null; }

    /** Null when the value is a well-formed GSTIN with a correct check character, otherwise the reason. Case is not folded: a lower-case value is rejected. */
    public static String gstinProblem(String v) {
        Validator c = validator;
        if (c != null) return v == null || v.length() != 15 ? "'" + v + "' is not a GSTIN: it must have 15 characters." : c.gstinProblem(v);
        if (v == null || !GSTIN.matcher(v).matches()) return "'" + v + "' is not a GSTIN: 15 characters, 2 digits, 5 letters, 4 digits, 1 letter, 1 letter or digit, Z, 1 check character (capitals).";
        if (ALPHABET.charAt(gstinCheck(v)) != v.charAt(14)) return "'" + v + "' fails the GSTIN check character (expected " + ALPHABET.charAt(gstinCheck(v)) + "): a typo or a shifted column.";
        return null;
    }

    private static int gstinCheck(String v) {
        int sum = 0;
        for (int i = 0; i < 14; i++) {
            int prod = ALPHABET.indexOf(v.charAt(i)) * (i % 2 == 0 ? 1 : 2);
            sum += prod / 36 + prod % 36;
        }
        return (36 - sum % 36) % 36;
    }

    public static String panProblem(String v) {
        Validator c = validator;
        if (c != null) return v == null || v.length() != 10 ? "'" + v + "' is not a PAN: it must have 10 characters." : c.panProblem(v);
        return v != null && PAN.matcher(v).matches() ? null : "'" + v + "' is not a PAN: 5 letters, 4 digits, 1 letter (capitals).";
    }

    public static String tanProblem(String v) {
        return v != null && TAN.matcher(v).matches() ? null : "'" + v + "' is not a TAN: 4 letters, 5 digits, 1 letter (capitals).";
    }

    /** The PAN embedded in a GSTIN (characters 3 to 12), for a consistency check against a separate PAN column. */
    public static String panOfGstin(String gstin) { return gstin.substring(2, 12); }
}
