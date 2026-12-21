package com.alphaxine.alphavyne.platform.records.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Declarative definition of a business document type: fields, lines, status model, transitions and permissions. The definition is the single
 * source for validation (server), forms (UI, via /api/records/meta) and the permission catalogue.
 *
 * @param numberKey    number-range object key (e.g. MM_PO); ranges are created on start-up if absent (configurable in the Admin Console)
 * @param amountField  header field copied to {@link Doc#amount()} (money, minor units), or {@code "sum:<lineField>"} to total a line field; null = 0
 * @param partnerField header field holding the business partner (copied to {@link Doc#partnerId()}), or null
 * @param partnerRole  role the partner must have (VENDOR, CUSTOMER...), or null
 * @param companyField header field holding the company code (org scope applies), or null
 * @param plantField   header field holding the plant (org scope applies), or null
 * @param dateField    header field copied to {@link Doc#docDate()}, or null
 * @param currencyField header field copied to {@link Doc#currency()}, or null
 */
public record DocType(String module, String kind, String label, String numberKey, String prefix, List<Field> fields, List<Field> lineFields,
                      String initialStatus, List<String> statuses, List<String> editableStatuses, List<Transition> transitions,
                      String amountField, String partnerField, String partnerRole, String companyField, String plantField, String dateField,
                      String currencyField, boolean linesOptional) {

    public enum Type { TEXT, TEXTAREA, NUMBER, MONEY, QTY, DATE, ENUM, BOOL, PARTNER, MATERIAL, COMPANY, PLANT, CURRENCY, UOM, DOC, REF }

    /**
     * @param options values of an ENUM field
     * @param ref     DOC: "KIND" of another document of the same module that must exist; REF: reference kind of the module (config data)
     */
    public record Field(String name, String label, Type type, boolean required, List<String> options, String ref) {
        public Field(String name, String label, Type type, boolean required) { this(name, label, type, required, List.of(), null); }
        public static Field enumOf(String name, String label, boolean required, String... options) { return new Field(name, label, Type.ENUM, required, List.of(options), null); }
        public static Field ref(String name, String label, boolean required, String refKind) { return new Field(name, label, Type.REF, required, List.of(), refKind); }
        public static Field doc(String name, String label, boolean required, String kind) { return new Field(name, label, Type.DOC, required, List.of(), kind); }
    }

    /**
     * An action on a document. {@code approval}: if an approval chain is configured for this document type and amount the document waits in
     * {@code <module>.<kind>} approval before the action takes effect; with no chain the action runs at once.
     */
    public record Transition(String action, String label, List<String> from, String to, String permission, boolean approval, List<Field> params) {
        public Transition(String action, String label, List<String> from, String to, String permission) { this(action, label, from, to, permission, false, List.of()); }
        public Transition(String action, String label, List<String> from, String to, String permission, boolean approval) { this(action, label, from, to, permission, approval, List.of()); }
    }

    public String key() { return module + "." + kind; }

    /** A copy with one more header field (a module adds optional fields to a type another file of the module defines). */
    public DocType withField(Field f) {
        List<Field> n = new ArrayList<>(fields); n.add(f);
        return new DocType(module, kind, label, numberKey, prefix, List.copyOf(n), lineFields, initialStatus, statuses, editableStatuses, transitions, amountField, partnerField, partnerRole, companyField, plantField, dateField, currencyField, linesOptional);
    }

    /** A copy with one more line field. */
    public DocType withLine(Field f) {
        List<Field> n = new ArrayList<>(lineFields); n.add(f);
        return new DocType(module, kind, label, numberKey, prefix, fields, List.copyOf(n), initialStatus, statuses, editableStatuses, transitions, amountField, partnerField, partnerRole, companyField, plantField, dateField, currencyField, linesOptional);
    }

    /** A copy with one more transition (a module adds an action to a type another file of the module defines). */
    public DocType withTransition(Transition t) {
        List<Transition> n = new ArrayList<>(transitions); n.add(t);
        return new DocType(module, kind, label, numberKey, prefix, fields, lineFields, initialStatus, statuses, editableStatuses, List.copyOf(n), amountField, partnerField, partnerRole, companyField, plantField, dateField, currencyField, linesOptional);
    }

    /** Permission codes: object is the lower-case kind. */
    public String readPermission() { return module + "." + obj() + ".read"; }

    public String createPermission() { return module + "." + obj() + ".create"; }

    public String updatePermission() { return module + "." + obj() + ".update"; }

    private String obj() { return kind.toLowerCase(java.util.Locale.ROOT); }

    public java.util.Optional<Transition> transition(String action) { return transitions.stream().filter(t -> t.action().equals(action)).findFirst(); }

    /** Every permission this type introduces (read, create, update, one per distinct transition permission). */
    public List<PermissionDef> permissions() {
        List<PermissionDef> out = new ArrayList<>();
        out.add(new PermissionDef(readPermission(), "View " + label));
        out.add(new PermissionDef(createPermission(), "Create and edit draft " + label));
        out.add(new PermissionDef(updatePermission(), "Change " + label + " (non-draft fields, cancel)"));
        Set<String> seen = new LinkedHashSet<>(List.of(readPermission(), createPermission(), updatePermission()));
        for (Transition t : transitions) {
            if (seen.add(t.permission())) out.add(new PermissionDef(t.permission(), t.label() + " " + label));
        }
        return out;
    }

    /** Builder-style helper for the common shape. */
    public static Builder of(String module, String kind, String label) { return new Builder(module, kind, label); }

    public static final class Builder {
        private final String module, kind, label;
        private boolean linesOptional;
        private String prefix = "", initial = "DRAFT", amountField, partnerField, partnerRole, companyField = "companyCode", plantField, dateField = "docDate", currencyField = "currency";
        private final List<Field> fields = new ArrayList<>(), lineFields = new ArrayList<>();
        private List<String> statuses = new ArrayList<>(List.of("DRAFT")), editable = new ArrayList<>(List.of("DRAFT"));
        private final List<Transition> transitions = new ArrayList<>();

        Builder(String module, String kind, String label) { this.module = module; this.kind = kind; this.label = label; }

        /** Lines may be left out (a document whose lines are detail, like an opportunity's products). */
        public Builder optionalLines() { linesOptional = true; return this; }
        public Builder prefix(String p) { prefix = p; return this; }
        public Builder initial(String s) { initial = s; return this; }
        public Builder statuses(String... s) { statuses = new ArrayList<>(List.of(s)); return this; }
        public Builder editable(String... s) { editable = new ArrayList<>(List.of(s)); return this; }
        public Builder field(Field f) { fields.add(f); return this; }
        public Builder line(Field f) { lineFields.add(f); return this; }
        public Builder amount(String f) { amountField = f; return this; }
        public Builder partner(String field, String role) { partnerField = field; partnerRole = role; return this; }
        public Builder company(String f) { companyField = f; return this; }
        public Builder plant(String f) { plantField = f; return this; }
        public Builder date(String f) { dateField = f; return this; }
        public Builder currency(String f) { currencyField = f; return this; }
        public Builder transition(String action, String label, String[] from, String to, String permission) { transitions.add(new Transition(action, label, List.of(from), to, permission)); return this; }
        public Builder transition(Transition t) { transitions.add(t); return this; }

        public DocType build() {
            String nk = module.toUpperCase(java.util.Locale.ROOT) + "_" + kind;
            return new DocType(module, kind, label, nk, prefix.isEmpty() ? kind : prefix, List.copyOf(fields), List.copyOf(lineFields), initial,
                    List.copyOf(statuses), List.copyOf(editable), List.copyOf(transitions), amountField, partnerField, partnerRole, companyField,
                    plantField, dateField, currencyField, linesOptional);
        }
    }
}
