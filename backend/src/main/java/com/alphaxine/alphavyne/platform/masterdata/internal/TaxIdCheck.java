package com.alphaxine.alphavyne.platform.masterdata.internal;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Structure check of an Indian tax identifier typed on a business partner (WP-10). Pure: no I/O, no clock.
 * <p>GSTIN (15 characters) = state code (2 digits) + PAN (10) + entity number (1-9 or A-Z) + 'Z' + check character; PAN (10) = 5 letters, 4 digits, 1 letter,
 * the 4th letter naming the holder type. The state codes and the holder-type letters are DATA handed in by the caller (configuration), not constants here; the check character
 * is the published mod-36 algorithm over 0-9A-Z. This proves the string is well formed, never that the registration exists or is active (that would need the GST portal, section 9).
 */
public final class TaxIdCheck {
    public enum Kind { GSTIN, PAN, OTHER }

    public record Result(Kind kind, boolean ok, List<String> problems) {}

    private static final String ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";

    private final Set<String> stateCodes, panHolderLetters;

    public TaxIdCheck(Set<String> stateCodes, Set<String> panHolderLetters) {
        this.stateCodes = stateCodes;
        this.panHolderLetters = panHolderLetters;
    }

    /** What the identifier looks like: 15 characters is read as a GSTIN, 10 as a PAN. */
    public static Kind kindOf(String v) { return v == null ? Kind.OTHER : v.length() == 15 ? Kind.GSTIN : v.length() == 10 ? Kind.PAN : Kind.OTHER; }

    public Result check(String raw) {
        String v = raw == null ? "" : raw.trim();
        List<String> p = new ArrayList<>();
        Kind k = kindOf(v);
        if (k == Kind.OTHER) {
            p.add("An Indian tax ID is a 15-character GSTIN or a 10-character PAN; this has " + v.length() + " characters.");
            return new Result(k, false, p);
        }
        if (!v.equals(v.toUpperCase())) p.add("Use capital letters.");
        v = v.toUpperCase();
        if (k == Kind.PAN) panProblems(v, p, "PAN");
        else {
            String state = v.substring(0, 2);
            if (!state.chars().allMatch(Character::isDigit)) p.add("GSTIN must start with a two-digit state code.");
            else if (!stateCodes.contains(state)) p.add("State code " + state + " in the GSTIN is not one of the configured state codes.");
            panProblems(v.substring(2, 12), p, "The PAN inside the GSTIN");
            if (!"123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".contains(v.substring(12, 13))) p.add("The 13th character of a GSTIN (entity number) must be 1-9 or A-Z.");
            if (v.charAt(13) != 'Z') p.add("The 14th character of a GSTIN must be Z.");
            if (!v.chars().allMatch(c -> ALPHABET.indexOf(c) >= 0)) p.add("A GSTIN has only letters and digits.");
            else if (v.charAt(14) != checkChar(v.substring(0, 14))) p.add("The check character (last character) does not match; one of the other characters is mistyped.");
        }
        return new Result(k, p.isEmpty(), p);
    }

    private void panProblems(String pan, List<String> p, String label) {
        boolean shape = pan.length() == 10 && pan.substring(0, 5).chars().allMatch(c -> c >= 'A' && c <= 'Z') && pan.substring(5, 9).chars().allMatch(c -> c >= '0' && c <= '9')
                && pan.charAt(9) >= 'A' && pan.charAt(9) <= 'Z';
        if (!shape) { p.add(label + " must be 5 letters, 4 digits and 1 letter."); return; }
        if (!panHolderLetters.contains(String.valueOf(pan.charAt(3)))) p.add("The 4th character of the PAN (" + pan.charAt(3) + ") is not a configured holder type.");
    }

    /** The GSTIN check character for the first 14 characters (mod-36, weights 1 and 2 alternating from the left). */
    public static char checkChar(String first14) {
        int sum = 0;
        for (int i = 0; i < first14.length(); i++) {
            int prod = ALPHABET.indexOf(first14.charAt(i)) * (i % 2 == 0 ? 1 : 2);
            sum += prod / 36 + prod % 36;
        }
        return ALPHABET.charAt((36 - sum % 36) % 36);
    }
}
