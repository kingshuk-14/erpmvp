package com.alphaxine.alphavyne.ps.internal.migration;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportParse;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.ps.api.PsB1;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Project forecasts (wave B1): one row per forecast line, rows with the same reference form one DRAFT forecast through the document engine (every rule applies); a person activates it. Money in major units of the project currency. */
@Component
public class ForecastImporter implements ImportHandler {
    private final DocEngine engine;
    private final RecordStores stores;
    private final MasterDataDirectory md;

    public ForecastImporter(DocEngine engine, RecordStores stores, MasterDataDirectory md) { this.engine = engine; this.stores = stores; this.md = md; }

    @Override public String code() { return "PS_FORECAST"; }
    @Override public String module() { return "ps"; }
    @Override public String title() { return "Project forecasts (estimate to complete)"; }
    @Override public String description() { return "One row per forecast line; rows with the same reference are one draft forecast of one project. A COST line names a leaf WBS element, a REVENUE line is for the whole project. Loaded as DRAFT: activate in Project System. Amounts in major units of the project currency."; }
    @Override public int order() { return 910; }
    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("ref", "Forecast reference", "Any text; rows with the same reference are one forecast", "FC-1"), ImportColumn.req("project", "Project", "Project number", "PJ-0000001"), ImportColumn.req("asOf", "As of", "YYYY-MM-DD", "2026-12-31"),
                ImportColumn.req("kind", "Kind", "COST or REVENUE", "COST"), ImportColumn.opt("wbs", "WBS element", "Leaf element (cost lines)", "1.1"), ImportColumn.opt("period", "Period", "YYYY-MM, blank = not phased", "2027-01"), ImportColumn.req("amount", "Amount", "Still to be incurred or earned, major units", "1500.00"));
    }
    @Override public List<String> keyColumns() { return List.of("ref", "kind", "wbs", "period"); }
    @Override public String permission() { return PsB1.P_IMPORT_FORECAST; }
    @Override public boolean atomicBatch() { return true; }

    private Map<String, List<ImportRow>> groups(List<ImportRow> rows) { Map<String, List<ImportRow>> g = new LinkedHashMap<>(); for (ImportRow r : rows) g.computeIfAbsent(r.get("ref"), k -> new ArrayList<>()).add(r); return g; }

    private int minor(ImportRow r) {
        Doc p = stores.of("ps").find(PsDocTypes.PROJECT, r.get("project")).orElseThrow(() -> new IllegalArgumentException("Project " + r.get("project") + " does not exist."));
        return md.currencyMinorUnits(p.currency()).orElseThrow(() -> new IllegalArgumentException("The project currency is not in master data."));
    }

    private Map<String, Object> header(List<ImportRow> g) { Map<String, Object> h = new LinkedHashMap<>(); h.put("project", g.get(0).get("project")); h.put("asOf", ImportParse.date(g.get(0).get("asOf")).toString()); return h; }

    private List<Map<String, Object>> lines(List<ImportRow> g) {
        int minor = minor(g.get(0));
        List<Map<String, Object>> out = new ArrayList<>();
        for (ImportRow r : g) {
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("kind", r.get("kind").toUpperCase(java.util.Locale.ROOT)); if (r.opt("wbs") != null) l.put("wbs", r.get("wbs")); if (r.opt("period") != null) l.put("period", r.get("period")); l.put("amount", ImportParse.money(r.get("amount"), minor));
            out.add(l);
        }
        return out;
    }

    @Override
    public void validate(ImportContext cx, List<ImportRow> rows) {
        for (List<ImportRow> g : groups(rows).values()) {
            try {
                for (ImportRow r : g) if (!r.get("project").equals(g.get(0).get("project")) || !r.get("asOf").equals(g.get(0).get("asOf"))) r.error("Rows of one forecast must have the same project and date.");
                engine.check("ps", PsB1.FORECAST, header(g), lines(g), cx.user()).forEach(m -> g.forEach(r -> r.error(m)));
            } catch (IllegalArgumentException e) { g.forEach(r -> r.error(e.getMessage())); }
        }
    }

    @Override
    public void commit(ImportContext cx, List<ImportRow> rows) {
        for (List<ImportRow> g : groups(rows).values()) { Doc d = engine.create("ps", PsB1.FORECAST, header(g), lines(g), cx.user()); g.forEach(r -> r.ref(d.number())); }
    }
}
