package com.alphaxine.alphavyne.plm.internal.migration;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.migration.api.RollbackSupport;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import com.alphaxine.alphavyne.plm.api.PlmW4;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** CSV imports of Product Lifecycle master data (PLM-R16, R42): work centres, document classes, and BOMs and routings as drafts (one row per line, rows of one legacy key form one document). */
public final class PlmW4Importers {
    private PlmW4Importers() {}

    @Component public static class WorkCentres extends RefKindImporter {
        public WorkCentres(ReferenceApi refs) { super(refs, new PlmDocTypes().refKinds().stream().filter(r -> r.kind().equals(PlmDocTypes.WORK_CENTRE)).findFirst().orElseThrow(), "PLM_WORK_CENTRE", "Work centres (Product Lifecycle)", 1400); }
    }

    @Component public static class DocClasses extends RefKindImporter {
        public DocClasses(ReferenceApi refs) { super(refs, PlmW4.refKinds().stream().filter(r -> r.kind().equals(PlmW4.DOC_CLASS)).findFirst().orElseThrow(), "PLM_DOC_CLASS", "Document classes and characteristics", 1401); }
    }

    /** One row per BOM line: rows with the same legacy key become one draft BOM; header values are taken from the first row of the key and must agree on the others. */
    @Component public static class Boms implements ImportHandler {
        private final DocEngine engine;
        public Boms(DocEngine engine) { this.engine = engine; }
        @Override public String code() { return "PLM_BOM"; }
        @Override public String module() { return "plm"; }
        @Override public String title() { return "Bills of material (drafts, one row per component)"; }
        @Override public String description() { return "Rows with the same legacy key form one draft BOM; the header columns must be the same on every row of the key. Quantities are numbers with up to three decimals, scrap is in basis points. Drafts only: release goes through the normal release (and its rules)."; }
        @Override public int order() { return 1410; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("key", "Legacy key", "your BOM identifier", "B-100"), ImportColumn.req("material", "Product", "material number", "FG-100"), ImportColumn.req("plant", "Plant", "plant code", "1010"), ImportColumn.req("version", "Version", "e.g. 1", "1"),
                    ImportColumn.req("validFrom", "Valid from", "yyyy-mm-dd", "2026-01-01"), ImportColumn.req("baseQty", "Base quantity", "number", "1"), ImportColumn.req("uom", "Unit of the product", "e.g. EA", "EA"),
                    ImportColumn.req("component", "Component", "material number", "RM-1"), ImportColumn.req("qty", "Component quantity", "number", "2"), ImportColumn.req("componentUom", "Component unit", "e.g. EA", "EA"), ImportColumn.opt("scrapBp", "Scrap (basis points)", "0..10000", "100"));
        }
        @Override public List<String> keyColumns() { return List.of("key", "component"); }
        @Override public String permission() { return "plm.bom.create"; }
        @Override public boolean atomicBatch() { return true; }
        @Override public RollbackSupport rollbackSupport() { return RollbackSupport.NONE; }

        private static final List<String> HEADER = List.of("material", "plant", "version", "validFrom", "baseQty", "uom");

        @Override public void validate(ImportContext cx, List<ImportRow> rows) {
            Map<String, ImportRow> first = new LinkedHashMap<>();
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (ImportRow r : rows) {
                if (!seen.add(r.get("key") + "|" + r.get("component"))) r.error("Component " + r.get("component") + " appears twice in " + r.get("key") + ".");
                ImportRow f = first.putIfAbsent(r.get("key"), r);
                if (f != null) for (String h : HEADER) if (!f.get(h).equals(r.get(h))) r.error("Column " + h + " differs from the first row of " + r.get("key") + ".");
                for (String n : List.of("baseQty", "qty")) { try { if (new BigDecimal(r.get(n)).signum() <= 0) r.error(n + " must be positive."); } catch (NumberFormatException e) { r.error(n + " must be a number."); } }
                if (r.opt("scrapBp") != null) { try { long v = Long.parseLong(r.get("scrapBp")); if (v < 0 || v > 10000) r.error("scrapBp must be between 0 and 10000."); } catch (NumberFormatException e) { r.error("scrapBp must be a whole number."); } }
            }
        }

        @Override public void commit(ImportContext cx, List<ImportRow> rows) {
            Map<String, List<ImportRow>> byKey = new LinkedHashMap<>();
            for (ImportRow r : rows) byKey.computeIfAbsent(r.get("key"), k -> new ArrayList<>()).add(r);
            for (var e : byKey.entrySet()) {
                ImportRow f = e.getValue().get(0);
                Map<String, Object> h = new LinkedHashMap<>();
                for (String k : HEADER) h.put(k, f.get(k));
                h.put("note", "Imported " + e.getKey());
                List<Map<String, Object>> lines = new ArrayList<>();
                for (ImportRow r : e.getValue()) {
                    Map<String, Object> l = new LinkedHashMap<>();
                    l.put("component", r.get("component")); l.put("qty", r.get("qty")); l.put("uom", r.get("componentUom"));
                    if (r.opt("scrapBp") != null) l.put("scrapBp", Long.parseLong(r.get("scrapBp")));
                    lines.add(l);
                }
                Doc d = engine.create("plm", PlmDocTypes.BOM, h, lines, cx.user());
                for (ImportRow r : e.getValue()) r.ref("plm.BOM." + d.number());
            }
        }

        @Override public void rollback(ImportContext cx, List<com.alphaxine.alphavyne.platform.migration.api.CommittedRow> rows) { throw new PlatformException.Conflict("Imported BOM drafts are not rolled back; cancel or leave them in draft."); }
    }
}
