package com.alphaxine.alphavyne.ps.internal.migration;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportParse;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.ps.api.PsRevenue;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Service billing plans (A-1301): one row per plan line, rows with the same plan reference make one plan (a time and material plan has a single row without a line name). Created as DRAFT plans through
 * the document engine, so every rule of the plan applies; a plan is activated afterwards by a person (activation is not imported). Money in major units of the company currency.
 */
@Component
public class ServicePlanImporter implements ImportHandler {
    private final DocEngine engine;
    private final OrgDirectory org;
    private final MasterDataDirectory md;

    public ServicePlanImporter(DocEngine engine, OrgDirectory org, MasterDataDirectory md) { this.engine = engine; this.org = org; this.md = md; }

    @Override public String code() { return "PS_SERVICE_PLAN"; }

    @Override public String module() { return "ps"; }

    @Override public String title() { return "Service billing plans"; }

    @Override public String description() {
        return "One row per plan line; rows with the same plan reference form one draft plan. MILESTONE and PERIODIC plans need lines (name, amount, and the date for a periodic line); a TM (time and material) plan has one row with no line name. "
                + "Plans are loaded as DRAFT: activate them in Project System. The project must exist and have a customer. Amounts are in major units of the company currency.";
    }

    @Override public int order() { return 347; }

    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("planRef", "Plan reference", "Any text; rows with the same reference are one plan", "PLAN-1"), ImportColumn.req("companyCode", "Company code", "The project's company code", "1000"),
                ImportColumn.req("project", "Project", "Project number", "PJ-0000001"), ImportColumn.req("mode", "Mode", "MILESTONE, PERIODIC or TM", "MILESTONE"), ImportColumn.req("validFrom", "Valid from", "YYYY-MM-DD", "2026-12-01"),
                ImportColumn.opt("validTo", "Valid to", "YYYY-MM-DD", ""), ImportColumn.opt("revenueContract", "Revenue contract", "Revenue contract number (performance obligation)", ""), ImportColumn.opt("capNet", "Not-to-exceed amount", "TM only, major units", ""),
                ImportColumn.opt("lineName", "Line name", "Milestone or period name (not for TM)", "Design signed off"), ImportColumn.opt("dueDate", "Line date", "YYYY-MM-DD; needed for a periodic line", ""), ImportColumn.opt("amount", "Line amount", "Net, major units", "100000.00"), ImportColumn.opt("wbs", "WBS element", "A leaf of the project", ""));
    }

    @Override public List<String> keyColumns() { return List.of("planRef", "lineName", "dueDate"); }

    @Override public String permission() { return "ps.svcplan.create"; }

    @Override public boolean atomicBatch() { return true; }

    private Map<String, List<ImportRow>> groups(List<ImportRow> rows) {
        Map<String, List<ImportRow>> g = new LinkedHashMap<>();
        for (ImportRow r : rows) g.computeIfAbsent(r.get("planRef"), k -> new ArrayList<>()).add(r);
        return g;
    }

    private Map<String, Object> header(List<ImportRow> g) {
        ImportRow r = g.get(0);
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", r.get("companyCode")); h.put("project", r.get("project")); h.put("mode", r.get("mode").toUpperCase(java.util.Locale.ROOT)); h.put("validFrom", ImportParse.date(r.get("validFrom")).toString());
        if (r.opt("validTo") != null) h.put("validTo", ImportParse.date(r.get("validTo")).toString());
        if (r.opt("revenueContract") != null) h.put("revenueContract", r.get("revenueContract"));
        int minor = org.companyCurrency(r.get("companyCode")).flatMap(md::currencyMinorUnits).orElseThrow(() -> new IllegalArgumentException("The company code has no currency yet."));
        if (r.opt("capNet") != null) h.put("capNet", ImportParse.money(r.get("capNet"), minor));
        return h;
    }

    private List<Map<String, Object>> lines(List<ImportRow> g) {
        int minor = org.companyCurrency(g.get(0).get("companyCode")).flatMap(md::currencyMinorUnits).orElseThrow(() -> new IllegalArgumentException("The company code has no currency yet."));
        List<Map<String, Object>> out = new ArrayList<>();
        for (ImportRow r : g) {
            if (r.opt("lineName") == null) continue;
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("name", r.get("lineName")); l.put("amount", ImportParse.money(r.get("amount"), minor));
            if (r.opt("dueDate") != null) l.put("dueDate", ImportParse.date(r.get("dueDate")).toString());
            if (r.opt("wbs") != null) l.put("wbs", r.get("wbs"));
            out.add(l);
        }
        return out;
    }

    @Override
    public void validate(ImportContext cx, List<ImportRow> rows) {
        for (List<ImportRow> g : groups(rows).values()) {
            try {
                Map<String, Object> h = header(g);
                for (ImportRow r : g) { if (!r.get("project").equals(g.get(0).get("project")) || !r.get("mode").equalsIgnoreCase(g.get(0).get("mode"))) r.error("Rows of one plan must have the same project and mode."); }
                String mode = String.valueOf(h.get("mode"));
                if (!List.of("MILESTONE", "PERIODIC", "TM").contains(mode)) g.forEach(r -> r.error("Mode must be MILESTONE, PERIODIC or TM."));
                for (ImportRow r : g) {
                    if ("TM".equals(mode) && r.opt("lineName") != null) r.error("A time and material plan has no lines.");
                    if (!"TM".equals(mode) && r.opt("lineName") == null) r.error("A " + mode.toLowerCase(java.util.Locale.ROOT) + " plan needs a line name on every row.");
                    if (!"TM".equals(mode) && r.opt("amount") == null) r.error("A line needs an amount.");
                    if ("PERIODIC".equals(mode) && r.opt("dueDate") == null) r.error("A periodic line needs its date.");
                }
                engine.check("ps", PsRevenue.SVCPLAN, h, lines(g), cx.user()).forEach(m -> g.forEach(r -> r.error(m)));
            } catch (IllegalArgumentException e) { g.forEach(r -> r.error(e.getMessage())); }
        }
    }

    @Override
    public void commit(ImportContext cx, List<ImportRow> rows) {
        for (List<ImportRow> g : groups(rows).values()) {
            Doc d = engine.create("ps", PsRevenue.SVCPLAN, header(g), lines(g), cx.user());
            g.forEach(r -> r.ref(d.number()));
        }
    }
}
