package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The typed split of the tax on a billing document (WP-10). Nothing is calculated: the user enters the layout (INTRA = central + state, INTER = integrated, NONE = not split)
 * and the amounts, and this only checks that what was typed adds up to the tax already on the line. No rate appears here.
 */
public final class InvoiceTaxLayout {
    public static final String INTRA = "INTRA", INTER = "INTER", NONE = "NONE";
    private InvoiceTaxLayout() {}

    private static long n(Map<String, Object> l, String k) { return l.get(k) == null || String.valueOf(l.get(k)).isBlank() ? 0 : Data.lng(l, k); }

    public static List<String> check(String layout, List<Map<String, Object>> lines) {
        List<String> e = new ArrayList<>();
        boolean any = lines.stream().anyMatch(l -> n(l, "cgstAmount") != 0 || n(l, "sgstAmount") != 0 || n(l, "igstAmount") != 0);
        if (layout == null || layout.isBlank()) {
            if (any) e.add("A split of the tax (central, state, integrated) was entered: choose the tax layout.");
            return e;
        }
        for (Map<String, Object> l : lines) {
            long no = n(l, "dlLine"), tax = n(l, "taxAmount"), c = n(l, "cgstAmount"), s = n(l, "sgstAmount"), i = n(l, "igstAmount");
            switch (layout) {
                case INTRA -> {
                    if (i != 0) e.add("Line " + no + ": the layout is central + state tax, integrated tax must be empty.");
                    if (c + s != tax) e.add("Line " + no + ": central + state tax (" + (c + s) + ") must equal the tax on the line (" + tax + ").");
                }
                case INTER -> {
                    if (c != 0 || s != 0) e.add("Line " + no + ": the layout is integrated tax, central and state tax must be empty.");
                    if (i != tax) e.add("Line " + no + ": integrated tax (" + i + ") must equal the tax on the line (" + tax + ").");
                }
                case NONE -> { if (c != 0 || s != 0 || i != 0) e.add("Line " + no + ": the layout is 'not split', central, state and integrated tax must be empty."); }
                default -> { if (e.isEmpty()) e.add("Tax layout must be INTRA, INTER or NONE."); }
            }
        }
        return e;
    }

    /** Which layout the two state codes point to (same state: INTRA, different: INTER); null if either is unknown. Only used to warn, never to decide. */
    public static String expected(String supplierState, String placeOfSupply) {
        if (supplierState == null || supplierState.isBlank() || placeOfSupply == null || placeOfSupply.isBlank()) return null;
        return supplierState.trim().equals(placeOfSupply.trim()) ? INTRA : INTER;
    }
}
