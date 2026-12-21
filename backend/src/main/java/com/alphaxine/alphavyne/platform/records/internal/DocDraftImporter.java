package com.alphaxine.alphavyne.platform.records.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.migration.api.RollbackSupport;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * PLATFORM-075 DOC_DRAFT: one importer for the header of any business document (module, kind, a legacy key and the header fields as name=value pairs separated by ;). Every document is created as the
 * kind's initial status (a draft) through the document engine, so all of that kind's rules, number ranges and permissions apply, and the importing person needs the kind's create permission. No lines
 * and no posting: lines and approval stay with the module's own screens and importers. Rollback is not offered (a document that exists keeps its number; cancel it in the module).
 */
@Component
public class DocDraftImporter implements ImportHandler {
    private final DocEngine engine;

    public DocDraftImporter(DocEngine engine) { this.engine = engine; }

    @Override public String code() { return "DOC_DRAFT"; }
    @Override public String module() { return "records"; }
    @Override public String title() { return "Any document header as a draft (by module and kind)"; }
    @Override public String description() { return "One row per document: module, kind, your legacy key and the header fields as name=value pairs separated by semicolons (a value cannot contain a semicolon). Creates drafts only, without lines; the importing person needs the create permission of that kind."; }
    @Override public int order() { return 898; }
    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("module", "Module", "e.g. hcm", "hcm"), ImportColumn.req("kind", "Kind", "document kind, e.g. CANDIDATE", "CANDIDATE"), ImportColumn.req("key", "Legacy key", "your own identifier, unique in the file", "CAND-0042"),
                ImportColumn.opt("values", "Header fields", "name=value;name=value", "name=Example Person;email=person@example.com"));
    }
    @Override public List<String> keyColumns() { return List.of("module", "kind", "key"); }
    @Override public String permission() { return RecordPermissions.REFERENCE_READ; }
    @Override public RollbackSupport rollbackSupport() { return RollbackSupport.NONE; }

    private DocType typeOf(ImportRow r) {
        try { return engine.type(r.get("module").trim(), r.get("kind").trim().toUpperCase(Locale.ROOT)); }
        catch (RuntimeException e) { r.error("There is no document kind " + r.get("module") + "." + r.get("kind") + "."); return null; }
    }

    private Map<String, Object> header(DocType t, ImportRow r) {
        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, DocType.Field> byName = new LinkedHashMap<>();
        for (DocType.Field f : t.fields()) byName.put(f.name(), f);
        String raw = r.opt("values");
        if (raw != null) for (String pair : raw.split(";")) {
            if (pair.isBlank()) continue;
            int eq = pair.indexOf('=');
            if (eq < 1) { r.error("'" + pair.trim() + "' must be name=value."); continue; }
            String name = pair.substring(0, eq).trim(), v = pair.substring(eq + 1).trim();
            DocType.Field f = byName.get(name);
            if (f == null) { r.error("The kind " + t.kind() + " has no header field " + name + "."); continue; }
            if (v.isEmpty()) continue;
            switch (f.type()) {
                case NUMBER, MONEY, QTY -> { try { out.put(name, new BigDecimal(v).longValueExact()); } catch (RuntimeException e) { r.error(name + " must be a whole number (money in minor units)."); } }
                case BOOL -> { if (v.equalsIgnoreCase("true") || v.equalsIgnoreCase("false")) out.put(name, Boolean.parseBoolean(v.toLowerCase(Locale.ROOT))); else r.error(name + " must be true or false."); }
                default -> out.put(name, v);
            }
        }
        for (DocType.Field f : t.fields()) if (f.required() && !out.containsKey(f.name())) r.error("The header field " + f.name() + " is required for " + t.kind() + ".");
        return out;
    }

    @Override public void validate(ImportContext cx, List<ImportRow> rows) {
        Set<String> inFile = new HashSet<>();
        for (ImportRow r : rows) {
            DocType t = typeOf(r);
            if (t == null) continue;
            if (cx.user() != null && !cx.user().has(t.createPermission())) { r.error("You need " + t.createPermission() + " to load " + t.kind() + "."); continue; }
            if (!inFile.add(t.module() + "." + t.kind() + "." + r.get("key"))) { r.error("Key " + r.get("key") + " appears twice for " + t.kind() + " in the file."); continue; }
            header(t, r);
        }
    }

    @Override public void commit(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) {
            DocType t = engine.type(r.get("module").trim(), r.get("kind").trim().toUpperCase(Locale.ROOT));
            if (!cx.user().has(t.createPermission())) throw new PlatformException.Forbidden("You need " + t.createPermission() + " to load " + t.kind() + ".");
            Map<String, Object> h = header(t, r);
            if (!r.ok()) throw new PlatformException.Invalid(String.join(" ", r.errors()));
            Doc d = engine.create(t.module(), t.kind(), h, List.of(), cx.user());
            r.ref(t.module() + "." + t.kind() + "." + d.number());
        }
    }

    @Override public void rollback(ImportContext cx, List<com.alphaxine.alphavyne.platform.migration.api.CommittedRow> rows) {
        throw new PlatformException.Conflict("Documents created by DOC_DRAFT are not rolled back; cancel them in the module.");
    }
}
