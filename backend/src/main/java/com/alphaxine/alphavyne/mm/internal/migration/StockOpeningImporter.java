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
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Opening stock quantities with their unit value, as INITIAL_STOCK material movements (one per company code, plant, storage location and date), posted through the
 * normal movement process: stock, valuation layers, the material document and the inventory-adjustment posting in Finance. That posting books the stock value on the
 * inventory account and the other side on the gain account of the inventory-adjustment rule: point that account at your migration clearing account before the load
 * (see the data-migration guide), so the clearing account carries the offset of the stock you load and nets out against the legacy trial balance.
 */
@Component
public class StockOpeningImporter implements ImportHandler {
    private final DocEngine engine;
    private final StockService stock;
    private final OrgDirectory org;
    private final MasterDataDirectory md;

    public StockOpeningImporter(DocEngine engine, StockService stock, OrgDirectory org, MasterDataDirectory md) {
        this.engine = engine;
        this.stock = stock;
        this.org = org;
        this.md = md;
    }

    @Override public String code() { return "STOCK_OPENING"; }

    @Override public String module() { return "mm"; }

    @Override public String title() { return "Opening stock"; }

    @Override public String description() {
        return "Opening quantity and unit value per material, plant and storage location. Every material needs a valuation setup for the plant first (MATERIAL_PLANT). Each company/plant/location/date becomes one posted INITIAL_STOCK movement, "
                + "so one batch commits in one transaction. Stock movements are immutable: this importer cannot be rolled back; correct a wrong load with a stock adjustment, or restore a clean sandbox before go-live.";
    }

    @Override public int order() { return 80; }

    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("material", "Material", "Material number, or the legacy id used in the MATERIAL import", "MAT-0001"),
                ImportColumn.req("companyCode", "Company code", "The plant's company code", "C100"),
                ImportColumn.req("plant", "Plant", "An existing plant with a valuation setup for the material", "P100"),
                ImportColumn.req("storageLocation", "Storage location", "An existing storage location of the plant", "0001"),
                ImportColumn.req("quantity", "Quantity", "In the base unit, up to 3 decimals; 0 or more", "250"),
                ImportColumn.req("unitValue", "Unit value", "Per base unit, major units (greater than zero)", "42.50"),
                ImportColumn.req("postingDate", "Posting date", "The cut-over date YYYY-MM-DD", "2026-04-01"),
                ImportColumn.opt("batch", "Batch", "For batch-tracked materials", ""),
                ImportColumn.opt("expiryDate", "Batch expiry", "YYYY-MM-DD", ""));
    }

    @Override public List<String> keyColumns() { return List.of("material", "plant", "storageLocation", "batch"); }

    @Override public String permission() { return MmMigrationPermissions.STOCK_OPENING_IMPORT; }

    @Override public boolean atomicBatch() { return true; }

    private record Line(ImportRow row, String company, String plant, String sloc, LocalDate date, Map<String, Object> line) {}

    private Line parse(ImportContext cx, ImportRow r) {
        int before = r.errors().size();
        String company = r.get("companyCode"), plant = r.get("plant");
        String material = cx.resolve("MATERIAL", r.get("material")).orElse(r.get("material"));
        String ccy = org.companyCurrency(company).orElse(null);
        if (ccy == null) r.error("Company code " + company + " does not exist or is inactive.");
        if (md.materialBaseUom(material).isEmpty()) r.error("Material " + r.get("material") + " does not exist or is inactive: import it first (MATERIAL).");
        if (!org.plantExists(plant)) r.error("Plant " + plant + " does not exist.");
        else if (md.materialBaseUom(material).isPresent() && stock.valuations(material, plant).isEmpty()) r.error("Material " + material + " has no valuation setup for plant " + plant + ": import MATERIAL_PLANT first.");
        LocalDate date = null;
        try { date = ImportParse.date(r.get("postingDate")); } catch (IllegalArgumentException e) { r.error("Posting date: " + e.getMessage()); }
        BigDecimal qty = null;
        try { qty = ImportParse.decimal(r.get("quantity")); if (qty.signum() < 0) r.error("Quantity must be zero or more."); } catch (IllegalArgumentException e) { r.error("Quantity: " + e.getMessage()); }
        long price = 0;
        Integer mu = ccy == null ? null : md.currencyMinorUnits(ccy).orElse(null);
        if (mu != null) {
            try { price = ImportParse.money(r.get("unitValue"), mu); if (price <= 0) r.error("Unit value must be greater than zero."); } catch (IllegalArgumentException e) { r.error("Unit value: " + e.getMessage()); }
        }
        Map<String, Object> l = new LinkedHashMap<>();
        l.put("material", material);
        l.put("qty", qty);
        l.put("unitPrice", price);
        if (r.opt("batch") != null) l.put("batch", r.get("batch"));
        if (r.opt("expiryDate") != null) {
            try { l.put("expiryDate", ImportParse.date(r.get("expiryDate")).toString()); } catch (IllegalArgumentException e) { r.error("Batch expiry: " + e.getMessage()); }
        }
        return r.errors().size() > before ? null : new Line(r, company, plant, r.get("storageLocation"), date, l);
    }

    private static String groupKey(Line l) { return l.company() + "|" + l.plant() + "|" + l.sloc() + "|" + l.date(); }

    private Map<String, Object> header(List<Line> g) {
        Line f = g.get(0);
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("movementType", "INITIAL_STOCK");
        h.put("companyCode", f.company());
        h.put("plant", f.plant());
        h.put("storageLocation", f.sloc());
        h.put("docDate", f.date().toString());
        h.put("currency", org.companyCurrency(f.company()).orElse(null));
        return h;
    }

    @Override
    public void validate(ImportContext cx, List<ImportRow> rows) {
        List<Line> ok = new ArrayList<>();
        for (ImportRow r : rows) { Line l = parse(cx, r); if (l != null) ok.add(l); }
        Map<String, List<Line>> groups = new LinkedHashMap<>();
        for (Line l : ok) groups.computeIfAbsent(groupKey(l), k -> new ArrayList<>()).add(l);
        for (List<Line> g : groups.values()) {
            List<Map<String, Object>> lines = g.stream().map(Line::line).toList();
            List<String> errs = engine.check("mm", MmDocTypes.MOVE, header(g), lines, cx.user());
            // the engine reports problems by field label; attach them to the group's first row (line-level text names the material)
            for (String e : errs) g.get(0).row().error(e);
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (Line l : g) if (!seen.add(l.line().get("material") + "|" + l.line().get("batch"))) l.row().error("Material " + l.line().get("material") + " appears twice for this plant, location and date (same batch): combine the rows.");
        }
    }

    @Override
    public void commit(ImportContext cx, List<ImportRow> rows) {
        List<Line> all = new ArrayList<>();
        for (ImportRow r : rows) all.add(parse(cx, r));
        Map<String, List<Line>> groups = new LinkedHashMap<>();
        for (Line l : all) groups.computeIfAbsent(groupKey(l), k -> new ArrayList<>()).add(l);
        for (List<Line> g : groups.values()) {
            Doc d = engine.create("mm", MmDocTypes.MOVE, header(g), g.stream().map(Line::line).toList(), cx.user());
            Doc posted = engine.transition("mm", MmDocTypes.MOVE, d.number(), "post", Map.of(), cx.user());
            for (Line l : g) l.row().ref(posted.number());
        }
    }
}
