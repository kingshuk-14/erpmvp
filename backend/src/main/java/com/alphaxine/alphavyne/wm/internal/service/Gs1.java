package com.alphaxine.alphavyne.wm.internal.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * GS1 barcode element-string parser (GS1 General Specifications, application identifiers). Accepts the human-readable form "(01)0950...(17)150119(10)LOT" and the raw
 * form read from GS1-128 / DataMatrix / QR (symbology prefix ]C1, ]d2, ]Q3 allowed; variable-length elements end at the FNC1 separator, the ASCII group separator 0x1D, or the end of
 * the data). A string with no application identifiers is accepted as a bare GTIN (8, 12, 13 or 14 digits with a valid check digit) and otherwise as an internal code.
 * Supported AIs: 00 SSCC, 01 GTIN, 02 content GTIN, 10 batch/lot, 11 production, 13 packaging, 15 best-before, 17 expiry (dates YYMMDD), 20 variant, 21 serial, 30 and 37 count,
 * 240/241 additional and customer item number, 400 customer order number, 410/414 GLN, 310n net weight (kg). Others are reported as errors, never guessed.
 */
public final class Gs1 {
    private Gs1() {}

    public static final char GS = '\u001d';
    private static final Map<String, Integer> FIXED = Map.ofEntries(Map.entry("00", 18), Map.entry("01", 14), Map.entry("02", 14), Map.entry("11", 6), Map.entry("13", 6), Map.entry("15", 6), Map.entry("17", 6), Map.entry("20", 2),
            Map.entry("3100", 6), Map.entry("3101", 6), Map.entry("3102", 6), Map.entry("3103", 6), Map.entry("3104", 6), Map.entry("3105", 6), Map.entry("410", 13), Map.entry("414", 13));
    private static final Map<String, Integer> VARIABLE = Map.of("10", 20, "21", 20, "30", 8, "37", 8, "240", 30, "241", 30, "400", 30);
    private static final Set<String> DATES = Set.of("11", "13", "15", "17");

    /** Parsed element string. {@code ais} keeps the order found; {@code errors} is empty for a valid barcode. */
    public record Parsed(Map<String, String> ais, List<String> errors, boolean gs1) {
        public boolean valid() { return errors.isEmpty(); }
        public String gtin14() { String g = ais.get("01"); if (g == null) g = ais.get("02"); return g; }
        public String sscc() { return ais.get("00"); }
        public String batch() { return ais.get("10"); }
        public String serial() { return ais.get("21"); }
        public String expiry() { return date(ais.get("17")); }
        public String bestBefore() { return date(ais.get("15")); }
        /** Item count from AI 37 (count of trade items) or AI 30 (variable count); 0 if none. */
        public long count() { String c = ais.get("37") != null ? ais.get("37") : ais.get("30"); return c == null ? 0 : Long.parseLong(c); }
    }

    public static Parsed parse(String input) {
        List<String> errors = new ArrayList<>();
        Map<String, String> ais = new LinkedHashMap<>();
        String s = input == null ? "" : input.trim();
        if (s.isEmpty()) return new Parsed(ais, List.of("Empty barcode."), false);
        if (s.length() > 200) return new Parsed(ais, List.of("Barcode is longer than 200 characters."), false);
        for (char ch : s.toCharArray()) if (ch < 0x20 && ch != GS || ch == 0x7f) return new Parsed(ais, List.of("Barcode contains a control character."), false);
        if (s.matches("^\\][A-Za-z][0-9A-Za-z].*")) s = s.substring(3);
        if (s.startsWith("(")) parseBracketed(s, ais, errors);
        else if (s.matches("^(00|01|02|10|11|13|15|17|20|21|30|37|240|241|400|410|414|310[0-5]).*") && s.matches("^[\\x21-\\x7e\\x1d]+$") && looksLikeElementString(s)) parseRaw(s, ais, errors);
        else return bare(s);
        for (Map.Entry<String, String> e : ais.entrySet()) validate(e.getKey(), e.getValue(), errors);
        return new Parsed(ais, errors, true);
    }

    /** A digits-only value of 14 or 18 digits starting 01 / 00 is an element string; anything shorter that happens to start with an AI digit pair is more likely a plain code. */
    private static boolean looksLikeElementString(String s) {
        if (s.startsWith("01")) return s.length() >= 16 && s.substring(2, 16).chars().allMatch(Character::isDigit) && checkOk(s.substring(2, 16));
        if (s.startsWith("00")) return s.length() >= 20 && s.substring(2, 20).chars().allMatch(Character::isDigit) && checkOk(s.substring(2, 20));
        return s.indexOf(GS) >= 0 || s.length() > 14;
    }

    private static Parsed bare(String s) {
        Map<String, String> ais = new LinkedHashMap<>();
        List<String> errors = new ArrayList<>();
        if (s.matches("\\d{8}|\\d{12,14}")) {
            if (!checkOk(s)) errors.add("Check digit of " + s + " is wrong.");
            else ais.put("01", String.format("%14s", s).replace(' ', '0'));
            return new Parsed(ais, errors, errors.isEmpty());
        }
        ais.put("code", s);
        return new Parsed(ais, errors, false);
    }

    private static void parseBracketed(String s, Map<String, String> ais, List<String> errors) {
        int i = 0;
        while (i < s.length()) {
            if (s.charAt(i) != '(') { errors.add("Expected '(' at position " + i + "."); return; }
            int close = s.indexOf(')', i);
            if (close < 0) { errors.add("Unclosed '('."); return; }
            String ai = s.substring(i + 1, close);
            int next = s.indexOf('(', close);
            String value = s.substring(close + 1, next < 0 ? s.length() : next);
            if (!FIXED.containsKey(ai) && !VARIABLE.containsKey(ai)) { errors.add("Application identifier " + ai + " is not supported."); return; }
            if (ais.containsKey(ai)) errors.add("Application identifier " + ai + " appears twice.");
            ais.put(ai, value);
            i = next < 0 ? s.length() : next;
        }
    }

    private static void parseRaw(String s, Map<String, String> ais, List<String> errors) {
        int i = 0;
        while (i < s.length()) {
            if (s.charAt(i) == GS) { i++; continue; }
            String ai = null;
            for (int len = 2; len <= 4 && i + len <= s.length(); len++) { String c = s.substring(i, i + len); if (FIXED.containsKey(c) || VARIABLE.containsKey(c)) { ai = c; break; } }
            if (ai == null) { errors.add("Unknown application identifier at position " + i + "."); return; }
            i += ai.length();
            int end;
            if (FIXED.containsKey(ai)) {
                end = i + FIXED.get(ai);
                if (end > s.length()) { errors.add("Application identifier " + ai + " is too short."); return; }
            } else {
                int gs = s.indexOf(GS, i);
                end = gs < 0 ? s.length() : gs;
            }
            if (ais.containsKey(ai)) errors.add("Application identifier " + ai + " appears twice.");
            ais.put(ai, s.substring(i, end));
            i = end;
        }
    }

    private static void validate(String ai, String v, List<String> errors) {
        if (FIXED.containsKey(ai) && v.length() != FIXED.get(ai)) errors.add("AI " + ai + " must have " + FIXED.get(ai) + " characters.");
        if (VARIABLE.containsKey(ai) && (v.isEmpty() || v.length() > VARIABLE.get(ai))) errors.add("AI " + ai + " must have 1 to " + VARIABLE.get(ai) + " characters.");
        boolean numeric = FIXED.containsKey(ai) || ai.equals("30") || ai.equals("37");
        if (numeric && !v.chars().allMatch(Character::isDigit)) { errors.add("AI " + ai + " must be digits."); return; }
        if ((ai.equals("30") || ai.equals("37")) && !v.matches("\\d{1,8}")) errors.add("AI " + ai + " must be a count of 1 to 8 digits.");
        if ((ai.equals("00") || ai.equals("01") || ai.equals("02")) && v.matches("\\d+") && !checkOk(v)) errors.add("Check digit of AI " + ai + " value " + v + " is wrong.");
        if ((ai.equals("410") || ai.equals("414")) && v.matches("\\d{13}") && !checkOk(v)) errors.add("Check digit of the location number in AI " + ai + " is wrong.");
        if (DATES.contains(ai) && v.matches("\\d{6}") && date(v) == null) errors.add("AI " + ai + " is not a valid date (YYMMDD): " + v + ".");
        if (!v.matches("[\\x21-\\x7e]*")) errors.add("AI " + ai + " contains characters outside the GS1 character set.");
    }

    /** GS1 mod-10 check digit: weights 3,1,3,... from the right of the data digits; the last digit is the check digit. */
    public static boolean checkOk(String digits) {
        if (digits == null || digits.length() < 2 || !digits.chars().allMatch(Character::isDigit)) return false;
        return checkDigit(digits.substring(0, digits.length() - 1)) == digits.charAt(digits.length() - 1) - '0';
    }

    public static int checkDigit(String data) {
        int sum = 0;
        for (int i = 0; i < data.length(); i++) sum += (data.charAt(data.length() - 1 - i) - '0') * (i % 2 == 0 ? 3 : 1);
        return (10 - sum % 10) % 10;
    }

    /** ISO date of a YYMMDD value (years 00-50 are 2000-2050, others 1951-1999; day 00 means the last day of the month), or null if it is not a date. */
    public static String date(String yymmdd) {
        if (yymmdd == null || !yymmdd.matches("\\d{6}")) return null;
        int yy = Integer.parseInt(yymmdd.substring(0, 2)), mm = Integer.parseInt(yymmdd.substring(2, 4)), dd = Integer.parseInt(yymmdd.substring(4, 6));
        if (mm < 1 || mm > 12 || dd > 31) return null;
        int year = yy <= 50 ? 2000 + yy : 1900 + yy;
        try {
            LocalDate first = LocalDate.of(year, mm, 1);
            return dd == 0 ? first.withDayOfMonth(first.lengthOfMonth()).toString() : LocalDate.of(year, mm, dd).toString();
        } catch (java.time.DateTimeException e) { return null; }
    }

    /** GTIN of any length as 14 digits (left-padded), the form the barcode map is keyed on. */
    public static String gtin14(String gtin) { return gtin.length() >= 14 ? gtin : String.format("%14s", gtin).replace(' ', '0'); }
}
