package com.alphaxine.alphavyne.platform.records.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.migration.api.CommittedRow;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.migration.api.RollbackSupport;
import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * PLATFORM-075 REF_ANY: one importer for any reference kind (module, kind, code, and the fields as name=value pairs separated by ;). It adds records only, through the same checks and
 * audit as the Admin Console, and the importing person needs the update permission of THAT kind. For a kind with its own importer the specific one gives better column help.
 */
@Component
public class RefAnyImporter implements ImportHandler {
    private static final Pattern CODE = Pattern.compile("[A-Z0-9][A-Z0-9_-]{0,19}");
    private final ReferenceApi refs;

    public RefAnyImporter(ReferenceApi refs) { this.refs = refs; }

    @Override public String code() { return "REF_ANY"; }
    @Override public String module() { return "records"; }
    @Override public String title() { return "Any reference data (by module and kind)"; }
    @Override public String description() { return "One row per record: module, kind, code and the fields as name=value pairs separated by semicolons (a value cannot contain a semicolon). Adds only; the importing person needs the update permission of that kind. Money and counts are whole numbers, dates YYYY-MM-DD, yes/no fields true or false."; }
    @Override public int order() { return 899; }
    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("module", "Module", "e.g. hcm", "hcm"), ImportColumn.req("kind", "Kind", "reference kind, e.g. HOLIDAY", "HOLIDAY"), ImportColumn.req("code", "Code", "1-20 characters: A-Z, 0-9, _ and -", "EXAMPLE"),
                ImportColumn.opt("values", "Fields", "name=value;name=value", "name=Example;date=2026-01-26"));
    }
    @Override public List<String> keyColumns() { return List.of("module", "kind", "code"); }
    @Override public String permission() { return RecordPermissions.REFERENCE_UPDATE; }
    @Override public RollbackSupport rollbackSupport() { return RollbackSupport.DEACTIVATE; }

    private RefKind kindOf(ImportRow r) {
        try { return refs.kind(r.get("module").trim(), r.get("kind").trim()); }
        catch (RuntimeException e) { r.error("There is no reference kind " + r.get("module") + "." + r.get("kind") + "."); return null; }
    }

    private Map<String, Object> fields(RefKind k, ImportRow r) {
        Map<String, Object> out = new LinkedHashMap<>();
        String raw = r.opt("values");
        if (raw == null) return out;
        Map<String, DocType.Field> byName = new LinkedHashMap<>();
        for (DocType.Field f : k.fields()) byName.put(f.name(), f);
        for (String pair : raw.split(";")) {
            if (pair.isBlank()) continue;
            int eq = pair.indexOf('=');
            if (eq < 1) { r.error("'" + pair.trim() + "' must be name=value."); continue; }
            String name = pair.substring(0, eq).trim(), v = pair.substring(eq + 1).trim();
            DocType.Field f = byName.get(name);
            if (f == null) { r.error("The kind " + k.kind() + " has no field " + name + "."); continue; }
            if (v.isEmpty()) continue;
            switch (f.type()) {
                case NUMBER, MONEY -> { try { out.put(name, new BigDecimal(v).longValueExact()); } catch (RuntimeException e) { r.error(name + " must be a whole number."); } }
                case BOOL -> { if (v.equalsIgnoreCase("true") || v.equalsIgnoreCase("false")) out.put(name, Boolean.parseBoolean(v.toLowerCase(Locale.ROOT))); else r.error(name + " must be true or false."); }
                default -> out.put(name, v);
            }
        }
        return out;
    }

    @Override public void validate(ImportContext cx, List<ImportRow> rows) {
        Set<String> inFile = new HashSet<>();
        for (ImportRow r : rows) {
            RefKind k = kindOf(r);
            if (k == null) continue;
            String code = r.get("code").toUpperCase(Locale.ROOT);
            if (!CODE.matcher(code).matches()) { r.error("Code must be 1-20 characters: A-Z, 0-9, _ and -."); continue; }
            if (cx.user() != null && !cx.user().has(k.updatePermission())) { r.error("You need " + k.updatePermission() + " to load " + k.kind() + "."); continue; }
            if (!inFile.add(k.module() + "." + k.kind() + "." + code)) { r.error("Code " + code + " appears twice for " + k.kind() + " in the file."); continue; }
            if (refs.find(k.module(), k.kind(), code).isPresent()) { r.error(k.kind() + " " + code + " already exists; this importer only adds."); continue; }
            Map<String, Object> f = fields(k, r);
            if (r.ok()) refs.check(k.module(), k.kind(), code, f, true, cx.user(), null).forEach(r::error);
        }
    }

    @Override public void commit(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) {
            RefKind k = refs.kind(r.get("module").trim(), r.get("kind").trim());
            if (!cx.user().has(k.updatePermission())) throw new PlatformException.Forbidden("You need " + k.updatePermission() + " to load " + k.kind() + ".");
            String code = r.get("code").toUpperCase(Locale.ROOT);
            Doc d = refs.create(k.module(), k.kind(), code, fields(k, r), true, cx.user(), "IMPORT:REF_ANY:" + cx.batchId());
            r.ref(k.module() + "." + k.kind() + "." + d.number());
        }
    }

    @Override public void rollback(ImportContext cx, List<CommittedRow> rows) {
        for (CommittedRow c : rows) {
            String[] p = c.ref().split("\\.", 3);
            if (p.length != 3) continue;
            Doc d = refs.find(p[0], p[1], p[2]).orElse(null);
            if (d == null || "INACTIVE".equals(d.status())) continue;
            refs.update(p[0], p[1], p[2], null, Boolean.FALSE, cx.user(), "IMPORT_ROLLBACK:REF_ANY:" + cx.batchId());
        }
    }
}
