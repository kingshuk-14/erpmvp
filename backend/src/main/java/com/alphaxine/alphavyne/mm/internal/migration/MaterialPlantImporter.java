package com.alphaxine.alphavyne.mm.internal.migration;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmMigrationPermissions;
import com.alphaxine.alphavyne.mm.internal.service.StockService;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportParse;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Material valuation setup per plant (MATPLANT): what stock movements and goods receipts need before a material can be stocked or valued. Created through the document engine, so every field rule and the setup hook apply. */
@Component
public class MaterialPlantImporter implements ImportHandler {
    private final DocEngine engine;
    private final StockService stock;
    private final OrgDirectory org;
    private final MasterDataDirectory md;

    public MaterialPlantImporter(DocEngine engine, StockService stock, OrgDirectory org, MasterDataDirectory md) {
        this.engine = engine;
        this.stock = stock;
        this.org = org;
        this.md = md;
    }

    @Override public String code() { return "MATERIAL_PLANT"; }

    @Override public String module() { return "mm"; }

    @Override public String title() { return "Material valuation setup per plant"; }

    @Override public String description() {
        return "One row per material and plant: valuation class (must exist under Materials, Valuation classes), price control and optional traceability and reorder data. The material is a material number or the legacy id from the MATERIAL import. "
                + "Business-rule checks of the setup (for example the configured default price control) run when the batch is committed, not in the dry run. A setup cannot be deleted, so this importer cannot be rolled back.";
    }

    @Override public int order() { return 35; }

    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("material", "Material", "Material number, or the legacy id used in the MATERIAL import", "MAT-0001"),
                ImportColumn.req("companyCode", "Company code", "The plant's company code", "C100"),
                ImportColumn.req("plant", "Plant", "An existing plant", "P100"),
                ImportColumn.req("valuationClass", "Valuation class", "A valuation class code (drives account determination)", "RM"),
                ImportColumn.opt("priceControl", "Price control", "MOVING_AVERAGE, STANDARD or FIFO; empty = the configured default", ""),
                ImportColumn.opt("standardPrice", "Standard price", "Per base unit, major units; for STANDARD price control", ""),
                ImportColumn.opt("tracking", "Traceability", "Empty = none; otherwise the configured tracking mode (e.g. BATCH, SERIAL)", ""),
                ImportColumn.opt("shelfLifeDays", "Shelf life (days)", "Batch-tracked materials: default expiry from receipt", ""),
                ImportColumn.opt("reorderPoint", "Reorder point", "Plant quantity", ""),
                ImportColumn.opt("reorderQty", "Reorder quantity", "", ""));
    }

    @Override public List<String> keyColumns() { return List.of("material", "plant"); }

    @Override public String permission() { return MmMigrationPermissions.MATERIAL_PLANT_IMPORT; }

    private String material(ImportContext cx, ImportRow r) { return cx.resolve("MATERIAL", r.get("material")).orElse(r.get("material")); }

    private Map<String, Object> header(ImportContext cx, ImportRow r) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("material", material(cx, r));
        h.put("companyCode", r.get("companyCode"));
        h.put("plant", r.get("plant"));
        String ccy = org.companyCurrency(r.get("companyCode")).orElse(null);
        h.put("currency", ccy);
        h.put("valuationClass", r.get("valuationClass"));
        if (r.opt("priceControl") != null) h.put("priceControl", r.get("priceControl").toUpperCase(java.util.Locale.ROOT));
        if (r.opt("standardPrice") != null) {
            Optional<Integer> mu = ccy == null ? Optional.empty() : md.currencyMinorUnits(ccy);
            if (mu.isEmpty()) throw new IllegalArgumentException("The company code has no currency yet.");
            h.put("standardPrice", ImportParse.money(r.get("standardPrice"), mu.get()));
        }
        if (r.opt("tracking") != null) h.put("tracking", r.get("tracking").toUpperCase(java.util.Locale.ROOT));
        if (r.opt("shelfLifeDays") != null) h.put("shelfLifeDays", ImportParse.whole(r.get("shelfLifeDays"), 0, 36500));
        if (r.opt("reorderPoint") != null) h.put("reorderPoint", ImportParse.decimal(r.get("reorderPoint")));
        if (r.opt("reorderQty") != null) h.put("reorderQty", ImportParse.decimal(r.get("reorderQty")));
        return h;
    }

    @Override
    public void validate(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) {
            try {
                Map<String, Object> h = header(cx, r);
                if (md.materialBaseUom((String) h.get("material")).isEmpty()) r.error("Material " + r.get("material") + " does not exist or is inactive: import it first (MATERIAL).");
                if (!org.plantExists(r.get("plant"))) r.error("Plant " + r.get("plant") + " does not exist.");
                if (!stock.valuations((String) h.get("material"), r.get("plant")).isEmpty()) r.error("Material " + h.get("material") + " already has a valuation setup for plant " + r.get("plant") + ".");
                engine.check("mm", MmDocTypes.MATPLANT, h, List.of(), cx.user()).forEach(r::error);
            } catch (IllegalArgumentException e) { r.error(e.getMessage()); }
        }
    }

    @Override
    public void commit(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) {
            Doc d = engine.create("mm", MmDocTypes.MATPLANT, header(cx, r), List.of(), cx.user());
            r.ref(d.number());
        }
    }
}
