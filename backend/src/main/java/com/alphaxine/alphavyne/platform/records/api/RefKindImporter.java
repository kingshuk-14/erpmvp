package com.alphaxine.alphavyne.platform.records.api;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.migration.api.CommittedRow;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.migration.api.RollbackSupport;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * CSV importer for a reference kind (master data kept as reference records): one row per record, one column per field of the kind plus the code. It ADDS records only (a code that
 * exists is rejected with the instruction to change it in the Admin Console, where the change is audited); every row goes through the same checks as the Admin Console
 * (field types, the kind's {@link RefValidator}s, audit). Roll back switches the loaded records off. Money and counts are whole numbers (minor units / units), dates YYYY-MM-DD.
 */
public abstract class RefKindImporter implements ImportHandler {
    private static final Pattern CODE = Pattern.compile("[A-Z0-9][A-Z0-9_\\-]{0,19}");
    private final ReferenceApi refs;
    private final RefKind def;
    private final String module, kind, importerCode, title;
    private final int order;

    /** @param def the kind as its module declares it (the columns and the permission follow it, so the importer needs no running service to describe itself). */
    protected RefKindImporter(ReferenceApi refs, RefKind def, String importerCode, String title, int order) {
        this.refs = refs; this.def = def; this.module = def.module(); this.kind = def.kind(); this.importerCode = importerCode; this.title = title; this.order = order;
    }

    /** The reference kind of a module's provider, by name. */
    protected static RefKind kindOf(DocTypeProvider provider, String kind) {
        return provider.refKinds().stream().filter(k -> k.kind().equals(kind)).findFirst().orElseThrow(() -> new IllegalArgumentException("No reference kind " + kind));
    }

    @Override public String code() { return importerCode; }

    @Override public String module() { return module; }

    @Override public String title() { return title; }

    @Override public String description() {
        return def.label() + ". Adds records only: a code that already exists is rejected (change it in the Admin Console, which audits the change). Whole numbers only for money (minor units) and counts, dates are YYYY-MM-DD, "
                + "true/false for yes/no fields. Roll back switches the loaded records off.";
    }

    @Override public int order() { return order; }

    @Override public List<ImportColumn> columns() {
        List<ImportColumn> out = new ArrayList<>();
        out.add(ImportColumn.req("code", "Code", "1-20 characters: A-Z, 0-9, _ and -", "EXAMPLE"));
        for (DocType.Field f : def.fields()) {
            String d = f.label() + switch (f.type()) {
                case ENUM -> " (one of " + String.join(", ", f.options()) + ")";
                case DATE -> " (YYYY-MM-DD)";
                case NUMBER, MONEY -> " (whole number)";
                case BOOL -> " (true or false)";
                default -> "";
            };
            out.add(f.required() ? ImportColumn.req(f.name(), f.name(), d, "") : ImportColumn.opt(f.name(), f.name(), d, ""));
        }
        return out;
    }

    @Override public List<String> keyColumns() { return List.of("code"); }

    @Override public String permission() { return def.updatePermission(); }

    @Override public RollbackSupport rollbackSupport() { return RollbackSupport.DEACTIVATE; }

    /** The typed field map of a row (blank cells left out); problems are added to the row. */
    private Map<String, Object> fields(ImportRow r) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (DocType.Field f : def.fields()) {
            String v = r.opt(f.name());
            if (v == null) continue;
            switch (f.type()) {
                case NUMBER, MONEY -> {
                    try { out.put(f.name(), new BigDecimal(v).longValueExact()); } catch (RuntimeException e) { r.error(f.name() + " must be a whole number."); }
                }
                case BOOL -> {
                    if (v.equalsIgnoreCase("true") || v.equalsIgnoreCase("false")) out.put(f.name(), Boolean.parseBoolean(v.toLowerCase(java.util.Locale.ROOT))); else r.error(f.name() + " must be true or false.");
                }
                default -> out.put(f.name(), v);
            }
        }
        return out;
    }

    @Override
    public void validate(ImportContext cx, List<ImportRow> rows) {
        Set<String> inFile = new HashSet<>();
        for (ImportRow r : rows) {
            String code = r.get("code").toUpperCase(java.util.Locale.ROOT);
            if (!CODE.matcher(code).matches()) { r.error("Code must be 1-20 characters: A-Z, 0-9, _ and -."); continue; }
            if (!inFile.add(code)) { r.error("Code " + code + " appears twice in the file."); continue; }
            if (refs.find(module, kind, code).isPresent()) { r.error(kind + " " + code + " already exists; this importer only adds. Change it in the Admin Console (it is audited there)."); continue; }
            Map<String, Object> f = fields(r);
            if (r.ok()) refs.check(module, kind, code, f, true, cx.user(), null).forEach(r::error);
        }
    }

    @Override
    public void commit(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) {
            String code = r.get("code").toUpperCase(java.util.Locale.ROOT);
            Doc d = refs.create(module, kind, code, fields(r), true, cx.user(), "IMPORT:" + importerCode + ":" + cx.batchId());
            r.ref(d.number());
        }
    }

    @Override
    public void rollback(ImportContext cx, List<CommittedRow> rows) {
        for (CommittedRow c : rows) {
            Doc d = refs.find(module, kind, c.ref()).orElse(null);
            if (d == null || "INACTIVE".equals(d.status())) continue;
            refs.update(module, kind, c.ref(), null, Boolean.FALSE, cx.user(), "IMPORT_ROLLBACK:" + importerCode + ":" + cx.batchId());
        }
    }
}
