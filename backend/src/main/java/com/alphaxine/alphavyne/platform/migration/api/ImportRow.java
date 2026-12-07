package com.alphaxine.alphavyne.platform.migration.api;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One data row of an import after column mapping: values are trimmed strings keyed by the importer's column names (empty string = not given).
 * The importer adds problems with {@link #error}; the framework owns the number, the idempotency key and the status.
 */
public final class ImportRow {
    private final int number;
    private final Map<String, String> values;
    private final List<String> errors = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();
    private String key;
    private String ref;

    public ImportRow(int number, Map<String, String> values) {
        this.number = number;
        this.values = new LinkedHashMap<>(values);
    }

    /** 1-based number of the data row (the header is row 0), as the user sees it in the CSV minus the header line. */
    public int number() { return number; }

    public Map<String, String> values() { return values; }

    /** The trimmed value, "" when the column is empty or absent. */
    public String get(String column) { String v = values.get(column); return v == null ? "" : v; }

    /** The trimmed value or null when empty. */
    public String opt(String column) { String v = get(column); return v.isEmpty() ? null : v; }

    public void error(String message) { errors.add(message); }

    public void warning(String message) { warnings.add(message); }

    public List<String> errors() { return errors; }

    public List<String> warnings() { return warnings; }

    public boolean ok() { return errors.isEmpty(); }

    /** Idempotency key (importer-prefixed by the framework, built from the importer's key columns). */
    public String key() { return key; }

    public void key(String k) { this.key = k; }

    /** What the importer created or resolved (a number, a document id...): shown in the result and usable as a legacy-key mapping. */
    public String ref() { return ref; }

    public void ref(String r) { this.ref = r; }

    public void clearProblems() { errors.clear(); warnings.clear(); }
}
