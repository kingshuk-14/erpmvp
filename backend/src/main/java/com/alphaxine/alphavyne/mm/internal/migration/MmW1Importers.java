package com.alphaxine.alphavyne.mm.internal.migration;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmW1;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportParse;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Wave W1 imports of Purchasing: order types, vendor tax data, material types, alternative units (orders 1150 to 1153) and open purchase requisitions as drafts (1154). Open GR/IR items are not loaded (see the notes). */
public final class MmW1Importers {
    private MmW1Importers() {}

    static RefKind kind(String k) { return MmW1.refKinds().stream().filter(r -> r.kind().equals(k)).findFirst().orElseThrow(); }

    @Component public static class PoTypes extends RefKindImporter { public PoTypes(ReferenceApi refs) { super(refs, kind(MmW1.PO_TYPE), "MM_PO_TYPE", "Purchase order types", 1150); } }
    @Component public static class VendorTax extends RefKindImporter { public VendorTax(ReferenceApi refs) { super(refs, kind(MmW1.VENDOR_TAX), "MM_VENDOR_TAX", "Vendor tax data", 1151); } }
    @Component public static class MaterialTypes extends RefKindImporter { public MaterialTypes(ReferenceApi refs) { super(refs, kind(MmW1.MATERIAL_TYPE), "MM_MATERIAL_TYPE", "Material types", 1152); } }
    @Component public static class AltUnits extends RefKindImporter { public AltUnits(ReferenceApi refs) { super(refs, kind(MmW1.UOM_ALT), "MM_UOM_ALT", "Alternative units of measure", 1153); } }

    /** Open requisitions become DRAFT requisitions that the requester reviews and sends for approval; nothing is approved, converted or committed by the load. */
    @Component
    public static class OpenRequisitions implements ImportHandler {
        private final DocEngine engine; private final OrgDirectory org; private final MasterDataDirectory md;
        public OpenRequisitions(DocEngine e, OrgDirectory o, MasterDataDirectory m) { this.engine = e; this.org = o; this.md = m; }
        @Override public String module() { return "mm"; }
        @Override public String code() { return "MM_OPEN_PR"; }
        @Override public String title() { return "Open purchase requisitions (as drafts)"; }
        @Override public String description() { return "One row per requisition line; rows with the same prKey form one requisition. The header is given on the first row. Requisitions are created as DRAFT (nothing is approved or ordered)."; }
        @Override public String permission() { return MmW1.P_IMPORT_PR; }
        @Override public int order() { return 1154; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("prKey", "Requisition key", "Your legacy requisition number; rows with the same key form one requisition", "1000123"), ImportColumn.opt("companyCode", "Company code", "First row", "1000"), ImportColumn.opt("plant", "Plant", "First row", "1010"),
                    ImportColumn.opt("docDate", "Date", "First row, YYYY-MM-DD", "2026-10-01"), ImportColumn.opt("requester", "Requester", "First row", "a.sharma"), ImportColumn.req("material", "Material", "Number or legacy id", "MAT-0001"), ImportColumn.req("qty", "Quantity", "", "10"), ImportColumn.req("uom", "Unit", "", "EA"),
                    ImportColumn.opt("estimatedPrice", "Estimated unit price", "Major units", "150.00"), ImportColumn.opt("requiredDate", "Needed by", "YYYY-MM-DD", "2026-12-01"));
        }
        @Override public List<String> keyColumns() { return List.of("prKey", "material", "qty"); }
        private Map<String, List<ImportRow>> groups(List<ImportRow> rows) { Map<String, List<ImportRow>> g = new LinkedHashMap<>(); for (ImportRow r : rows) g.computeIfAbsent(r.get("prKey"), k -> new ArrayList<>()).add(r); return g; }
        private Map<String, Object> header(ImportRow f) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("companyCode", f.get("companyCode")); h.put("plant", f.get("plant")); h.put("docDate", ImportParse.date(f.get("docDate")).toString()); h.put("currency", org.companyCurrency(f.get("companyCode")).orElse(null));
            if (f.opt("requester") != null) h.put("requester", f.get("requester"));
            h.put("note", "Imported open requisition " + f.get("prKey"));
            return h;
        }
        private List<Map<String, Object>> lines(ImportContext cx, List<ImportRow> g) {
            int mu = org.companyCurrency(g.get(0).get("companyCode")).flatMap(md::currencyMinorUnits).orElse(2);
            List<Map<String, Object>> out = new ArrayList<>();
            for (ImportRow r : g) {
                Map<String, Object> l = new LinkedHashMap<>();
                l.put("material", cx.resolve("MATERIAL", r.get("material")).orElse(r.get("material"))); l.put("qty", ImportParse.decimal(r.get("qty"))); l.put("uom", r.get("uom"));
                if (r.opt("estimatedPrice") != null) l.put("estimatedPrice", ImportParse.money(r.get("estimatedPrice"), mu));
                if (r.opt("requiredDate") != null) l.put("requiredDate", ImportParse.date(r.get("requiredDate")).toString());
                out.add(l);
            }
            return out;
        }
        @Override public void validate(ImportContext cx, List<ImportRow> rows) {
            for (List<ImportRow> g : groups(rows).values()) {
                ImportRow f = g.get(0);
                for (String k : new String[] {"companyCode", "plant", "docDate"}) if (f.opt(k) == null) f.error("The first row of requisition " + f.get("prKey") + " needs " + k + ".");
                if (!f.ok()) continue;
                try { for (String e : engine.check("mm", MmDocTypes.PR, header(f), lines(cx, g), cx.user())) f.error(e); } catch (IllegalArgumentException e) { f.error(e.getMessage()); }
            }
        }
        @Override public void commit(ImportContext cx, List<ImportRow> rows) {
            for (List<ImportRow> g : groups(rows).values()) { Doc d = engine.create("mm", MmDocTypes.PR, header(g.get(0)), lines(cx, g), cx.user()); for (ImportRow r : g) r.ref(d.number()); }
        }
    }
}
