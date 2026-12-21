package com.alphaxine.alphavyne.fi.api;

import java.util.List;

/**
 * The ledger dimensions of ONE journal line (wave A2, approval A-1300): cost centre, profit centre, segment, project and WBS element. Every value is a code of a master that another module
 * owns (cost centre, profit centre and segment in Controlling, project and WBS element in Project System); Finance stores the code and checks it through {@link LedgerDimensionProvider}.
 *
 * <p>All values are optional. A line without any dimension is represented by {@code null}, never by an empty instance (see {@link #of}), so that a line of the ledger without dimensions is
 * exactly the line of today. Dimensions are ignored while {@link FiLedgerDims#CFG_ENABLED} is off.
 */
public record LineDimensions(String costCentre, String profitCentre, String segment, String project, String wbs) {

    /** The five dimensions in their fixed order (also the order of the hash encoding, see Hashing version 3). */
    public enum Kind {
        COST_CENTRE("costCentre", "Cost centre"), PROFIT_CENTRE("profitCentre", "Profit centre"), SEGMENT("segment", "Segment"), PROJECT("project", "Project"), WBS("wbs", "WBS element");

        private final String field, label;

        Kind(String field, String label) { this.field = field; this.label = label; }

        /** The JSON / reference-record field name of the dimension. */
        public String field() { return field; }

        public String label() { return label; }

        public static Kind ofField(String f) {
            for (Kind k : values()) if (k.field.equals(f)) return k;
            return null;
        }

        public static List<String> fields() { return java.util.Arrays.stream(values()).map(Kind::field).toList(); }
    }

    /** A WBS element is unique only inside its project, so the ledger stores it as {@code <project number>/<WBS code>}. */
    public static String qualifiedWbs(String project, String wbs) { return project == null || wbs == null || project.isBlank() || wbs.isBlank() ? null : project.trim() + "/" + wbs.trim(); }

    /** Trims every value, turns blanks into null, and returns null when nothing is left. */
    public static LineDimensions of(String costCentre, String profitCentre, String segment, String project, String wbs) {
        String c = clean(costCentre), p = clean(profitCentre), s = clean(segment), pr = clean(project), w = clean(wbs);
        return c == null && p == null && s == null && pr == null && w == null ? null : new LineDimensions(c, p, s, pr, w);
    }

    /** Same as {@link #of} for a value that may itself be null: null stays null. */
    public static LineDimensions normalise(LineDimensions d) {
        return d == null ? null : of(d.costCentre, d.profitCentre, d.segment, d.project, d.wbs);
    }

    public static boolean isEmpty(LineDimensions d) { return d == null || normalise(d) == null; }

    public String get(Kind k) {
        return switch (k) {
            case COST_CENTRE -> costCentre;
            case PROFIT_CENTRE -> profitCentre;
            case SEGMENT -> segment;
            case PROJECT -> project;
            case WBS -> wbs;
        };
    }

    /** A copy with one dimension set (null or blank clears it); the result is null when no dimension is left. */
    public static LineDimensions with(LineDimensions d, Kind k, String value) {
        String[] v = new String[5];
        for (Kind x : Kind.values()) v[x.ordinal()] = d == null ? null : d.get(x);
        v[k.ordinal()] = value;
        return of(v[0], v[1], v[2], v[3], v[4]);
    }

    /** The dimension of {@code d} for {@code k}, null-safe. */
    public static String value(LineDimensions d, Kind k) { return d == null ? null : d.get(k); }

    /** Values of {@code over} win; the others come from {@code base}. */
    public static LineDimensions merge(LineDimensions base, LineDimensions over) {
        if (over == null) return normalise(base);
        if (base == null) return normalise(over);
        return of(over.costCentre != null && !over.costCentre.isBlank() ? over.costCentre : base.costCentre,
                over.profitCentre != null && !over.profitCentre.isBlank() ? over.profitCentre : base.profitCentre,
                over.segment != null && !over.segment.isBlank() ? over.segment : base.segment,
                over.project != null && !over.project.isBlank() ? over.project : base.project,
                over.wbs != null && !over.wbs.isBlank() ? over.wbs : base.wbs);
    }

    private static String clean(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
