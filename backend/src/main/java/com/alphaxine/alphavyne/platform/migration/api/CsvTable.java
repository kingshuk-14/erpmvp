package com.alphaxine.alphavyne.platform.migration.api;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** RFC 4180 subset: quoted fields, doubled quotes, CR/LF inside quotes, BOM, comma or semicolon (Excel in some locales) detected from the header line. */
public final class CsvTable {
    private CsvTable() {}

    public static char delimiterOf(String s) {
        int commas = 0, semis = 0;
        boolean q = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') q = !q;
            else if (!q && (c == '\n' || c == '\r')) break;
            else if (!q && c == ',') commas++;
            else if (!q && c == ';') semis++;
        }
        return semis > commas ? ';' : ',';
    }

    public static List<List<String>> parse(String csv) {
        String s = csv.startsWith("﻿") ? csv.substring(1) : csv;
        char delim = delimiterOf(s);
        List<List<String>> rows = new ArrayList<>();
        List<String> cur = new ArrayList<>();
        StringBuilder f = new StringBuilder();
        boolean q = false, any = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (q) {
                if (c == '"') { if (i + 1 < s.length() && s.charAt(i + 1) == '"') { f.append('"'); i++; } else q = false; }
                else f.append(c);
            } else if (c == '"') { q = true; any = true; }
            else if (c == delim) { cur.add(f.toString()); f.setLength(0); any = true; }
            else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < s.length() && s.charAt(i + 1) == '\n') i++;
                if (any || f.length() > 0 || !cur.isEmpty()) { cur.add(f.toString()); if (!blank(cur)) rows.add(cur); }
                cur = new ArrayList<>(); f.setLength(0); any = false;
            } else { f.append(c); any = true; }
        }
        if (q) throw new PlatformException.BadRequest("The CSV has an unterminated quoted field.");
        if (any || f.length() > 0 || !cur.isEmpty()) { cur.add(f.toString()); if (!blank(cur)) rows.add(cur); }
        return rows;
    }

    private static boolean blank(List<String> row) { return row.stream().allMatch(c -> c.trim().isEmpty()); }

    /** Header matching ignores case, spaces, underscores and punctuation: "Tax ID", "tax_id" and "taxId" are the same. */
    public static String norm(String h) { return h == null ? "" : h.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", ""); }

    /**
     * One CSV cell for a file the user will open in a spreadsheet: quoted when needed, and a leading = + - @ (formula injection) is neutralised with an
     * apostrophe. The importers never read these downloads back; they are reports.
     */
    public static String cell(String v) {
        String s = v == null ? "" : v;
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0 && !s.matches("-?\\d+([.,]\\d+)?")) s = "'" + s;
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) return "\"" + s.replace("\"", "\"\"") + "\"";
        return s;
    }

    public static String line(List<String> cells) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cells.size(); i++) { if (i > 0) sb.append(','); sb.append(cell(cells.get(i))); }
        return sb.append("\r\n").toString();
    }
}
