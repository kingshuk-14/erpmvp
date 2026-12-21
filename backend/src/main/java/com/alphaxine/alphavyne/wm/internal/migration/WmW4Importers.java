package com.alphaxine.alphavyne.wm.internal.migration;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.migration.api.RollbackSupport;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import com.alphaxine.alphavyne.wm.api.WmW4;
import com.alphaxine.alphavyne.wm.internal.service.WmW4Flows;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Component;

/** CSV imports of Warehouse Management master data (WM-R07): the new reference data, and the opening stock of bins. Bin headers load through the generic DOC_DRAFT importer. */
public final class WmW4Importers {
    private WmW4Importers() {}

    private static RefKind kind(String k) { return WmW4.refKinds().stream().filter(r -> r.kind().equals(k)).findFirst().orElseThrow(); }

    @Component public static class Warehouses extends RefKindImporter { public Warehouses(ReferenceApi refs) { super(refs, kind(WmW4.WAREHOUSE), "WM_WAREHOUSE", "Warehouse numbers", 1500); } }
    @Component public static class Sections extends RefKindImporter { public Sections(ReferenceApi refs) { super(refs, kind(WmW4.SECTION), "WM_SECTION", "Storage sections", 1501); } }
    @Component public static class BinTypes extends RefKindImporter { public BinTypes(ReferenceApi refs) { super(refs, kind(WmW4.BIN_TYPE), "WM_BIN_TYPE", "Bin types", 1502); } }
    @Component public static class MatLogistics extends RefKindImporter { public MatLogistics(ReferenceApi refs) { super(refs, kind(WmW4.MAT_LOGISTICS), "WM_MAT_LOGISTICS", "Material logistics data (weight, volume, ABC, putaway and removal rules)", 1503); } }
    @Component public static class Docks extends RefKindImporter { public Docks(ReferenceApi refs) { super(refs, kind(WmW4.DOCK), "WM_DOCK", "Doors and staging areas", 1504); } }

    /** Opening stock per bin and material. Only empty, active storage bins that have room take it. It changes bin stock only: book stock is not touched, so reconcile afterwards. */
    @Component public static class BinStock implements ImportHandler {
        private final WmW4Flows flows;
        public BinStock(WmW4Flows flows) { this.flows = flows; }
        @Override public String code() { return "WM_BIN_STOCK"; }
        @Override public String module() { return "wm"; }
        @Override public String title() { return "Opening stock in storage bins"; }
        @Override public String description() { return "One row per bin and material. Loads bin stock only; no book stock is posted, so the quantity must already be in Inventory Management (run the reconciliation afterwards). Only empty storage bins take it."; }
        @Override public int order() { return 1510; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("plant", "Plant", "plant code", "1010"), ImportColumn.req("storageLocation", "Storage location", "e.g. 0002", "0002"), ImportColumn.req("bin", "Bin", "bin code", "A1"), ImportColumn.req("material", "Material", "material number", "FG-100"),
                    ImportColumn.req("qty", "Quantity", "number with up to three decimals", "10"));
        }
        @Override public List<String> keyColumns() { return List.of("plant", "storageLocation", "bin", "material"); }
        @Override public String permission() { return WmW4.P_BINSTOCK_IMPORT; }
        @Override public boolean atomicBatch() { return true; }
        @Override public RollbackSupport rollbackSupport() { return RollbackSupport.NONE; }

        private static long qty(ImportRow r) {
            try { return new BigDecimal(r.get("qty")).movePointRight(3).longValueExact(); } catch (RuntimeException e) { r.error("qty must be a number with at most three decimals."); return 0; }
        }

        @Override public void validate(ImportContext cx, List<ImportRow> rows) {
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (ImportRow r : rows) {
                long q = qty(r);
                if (!r.ok()) continue;
                if (!seen.add(r.get("plant") + "|" + r.get("storageLocation") + "|" + r.get("bin").toUpperCase() + "|" + r.get("material"))) { r.error("The same bin and material appears twice."); continue; }
                String p = flows.openingProblem(r.get("plant"), r.get("storageLocation"), r.get("bin"), r.get("material"), q);
                if (p != null) r.error(p);
            }
        }

        @Override public void commit(ImportContext cx, List<ImportRow> rows) {
            for (ImportRow r : rows) {
                flows.openingStock(r.get("plant"), r.get("storageLocation"), r.get("bin"), r.get("material"), qty(r), cx.user().username());
                r.ref("wm.BINSTOCK." + r.get("plant") + "|" + r.get("storageLocation") + "|" + r.get("bin").toUpperCase() + "|" + r.get("material"));
            }
        }

        @Override public void rollback(ImportContext cx, List<com.alphaxine.alphavyne.platform.migration.api.CommittedRow> rows) { throw new PlatformException.Conflict("Opening bin stock is not rolled back by the importer; move or correct it with tasks and a count."); }
    }
}
