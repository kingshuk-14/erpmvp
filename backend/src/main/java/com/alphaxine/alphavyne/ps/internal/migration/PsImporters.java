package com.alphaxine.alphavyne.ps.internal.migration;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportParse;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.ps.api.PsA1Types;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Data migration of the Project System (PS-052): projects with their WBS, budgets and billing plans. All three create through the document engine, so every field rule, number range, scope check and audit entry applies. */
public final class PsImporters {
    private PsImporters() {}

    static String project(ImportContext cx, ImportRow r) { return cx.resolve("PS_PROJECT", r.get("project")).orElse(r.get("project")); }

    /** One project per legacy key; one row per WBS element; the project columns are given on the first row of a project and, if repeated, must agree. */
    @Component
    public static class ProjectImporter implements ImportHandler {
        private final DocEngine engine;
        private final OrgDirectory org;
        private final MasterDataDirectory md;

        public ProjectImporter(DocEngine engine, OrgDirectory org, MasterDataDirectory md) { this.engine = engine; this.org = org; this.md = md; }

        @Override public String code() { return "PS_PROJECT"; }
        @Override public String module() { return "ps"; }
        @Override public String title() { return "Projects with WBS elements"; }
        @Override public String description() {
            return "One row per WBS element. The project columns (name, company code, start, end, cost centre, ...) are given on the first row of each project (identified by projectKey, your legacy id) and may be repeated on later rows. Budgets are in major units and belong to leaf elements. "
                    + "Projects are created PLANNED (nothing is released or booked). Cost centre, customer, profile and company code must exist. The project is created with the next number; the projectKey is remembered so budgets and billing plans can name it.";
        }
        @Override public int order() { return 90; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("projectKey", "Project key", "Your legacy project id; rows with the same key form one project", "LEG-P-001"), ImportColumn.opt("name", "Project name", "First row of the project", "ERP rollout (demo)"),
                    ImportColumn.opt("companyCode", "Company code", "First row of the project", "1000"), ImportColumn.opt("startDate", "Start date", "YYYY-MM-DD", "2026-04-01"), ImportColumn.opt("endDate", "Planned end", "YYYY-MM-DD", "2027-03-31"),
                    ImportColumn.opt("currency", "Currency", "Blank = the company currency", ""), ImportColumn.opt("costCentre", "Cost centre", "Collects the project cost", "CC-PRJ"), ImportColumn.opt("manager", "Project manager", "", ""), ImportColumn.opt("site", "Site", "", ""),
                    ImportColumn.opt("customer", "Customer", "Business partner number, or the legacy id from the BUSINESS_PARTNER import", ""), ImportColumn.opt("profile", "Project profile", "Code from Project profiles", ""),
                    ImportColumn.req("wbs", "WBS element", "For example 1, 1.1", "1.1"), ImportColumn.req("wbsName", "Element name", "", "Design"), ImportColumn.opt("parent", "Parent element", "Blank = top level", ""), ImportColumn.opt("budget", "Budget", "Leaf elements, major units", "100000.00"),
                    ImportColumn.opt("start", "Element start", "YYYY-MM-DD", ""), ImportColumn.opt("finish", "Element finish", "YYYY-MM-DD", ""), ImportColumn.opt("responsible", "Responsible person", "", ""));
        }
        @Override public List<String> keyColumns() { return List.of("projectKey", "wbs"); }
        @Override public String permission() { return PsA1Types.P_IMPORT_PROJECT; }

        private Map<String, List<ImportRow>> groups(List<ImportRow> rows) { Map<String, List<ImportRow>> g = new LinkedHashMap<>(); for (ImportRow r : rows) g.computeIfAbsent(r.get("projectKey"), k -> new ArrayList<>()).add(r); return g; }

        private Map<String, Object> header(ImportContext cx, List<ImportRow> g) {
            ImportRow f = g.get(0);
            Map<String, Object> h = new LinkedHashMap<>();
            for (String k : new String[] {"name", "companyCode", "startDate", "endDate", "costCentre", "manager", "site", "profile"}) if (f.opt(k) != null) h.put(k, f.get(k));
            String ccy = f.opt("currency") != null ? f.get("currency") : org.companyCurrency(f.get("companyCode")).orElse(null);
            h.put("currency", ccy);
            if (f.opt("customer") != null) h.put("customer", cx.resolve("BUSINESS_PARTNER", f.get("customer")).orElse(f.get("customer")));
            return h;
        }

        private List<Map<String, Object>> lines(List<ImportRow> g, String ccy) {
            int mu = md.currencyMinorUnits(ccy == null ? "" : ccy).orElse(2);
            List<Map<String, Object>> out = new ArrayList<>();
            for (ImportRow r : g) {
                Map<String, Object> l = new LinkedHashMap<>();
                l.put("wbs", r.get("wbs")); l.put("name", r.get("wbsName"));
                if (r.opt("parent") != null) l.put("parent", r.get("parent"));
                if (r.opt("budget") != null) l.put("budget", ImportParse.nonNegativeMoney(r.get("budget"), mu));
                if (r.opt("start") != null) l.put("start", ImportParse.date(r.get("start")).toString());
                if (r.opt("finish") != null) l.put("finish", ImportParse.date(r.get("finish")).toString());
                if (r.opt("responsible") != null) l.put("responsible", r.get("responsible"));
                out.add(l);
            }
            return out;
        }

        @Override
        public void validate(ImportContext cx, List<ImportRow> rows) {
            for (List<ImportRow> g : groups(rows).values()) {
                ImportRow f = g.get(0);
                for (String k : new String[] {"name", "companyCode", "startDate", "endDate", "costCentre"}) if (f.opt(k) == null) f.error("The first row of project " + f.get("projectKey") + " needs " + k + ".");
                for (ImportRow r : g) for (String k : new String[] {"name", "companyCode", "costCentre"}) if (r.opt(k) != null && !r.get(k).equals(f.get(k))) r.error(k + " differs from the first row of project " + f.get("projectKey") + ".");
                Set<String> seen = new HashSet<>();
                for (ImportRow r : g) if (!seen.add(r.get("wbs"))) r.error("WBS element " + r.get("wbs") + " appears twice in project " + r.get("projectKey") + ".");
                if (!f.ok()) continue;
                try {
                    Map<String, Object> h = header(cx, g);
                    List<Map<String, Object>> ls = lines(g, (String) h.get("currency"));
                    List<String> errs = engine.check("ps", PsDocTypes.PROJECT, h, ls, cx.user());
                    Set<String> codes = new HashSet<>(); for (Map<String, Object> l : ls) codes.add((String) l.get("wbs"));
                    for (Map<String, Object> l : ls) if (l.get("parent") != null && !codes.contains(l.get("parent"))) errs.add("Parent " + l.get("parent") + " of element " + l.get("wbs") + " is not in the project.");
                    for (String e : errs) f.error(e);
                } catch (IllegalArgumentException e) { f.error(e.getMessage()); }
            }
        }

        @Override
        public void commit(ImportContext cx, List<ImportRow> rows) {
            for (List<ImportRow> g : groups(rows).values()) {
                Map<String, Object> h = header(cx, g);
                Doc d = engine.create("ps", PsDocTypes.PROJECT, h, lines(g, (String) h.get("currency")), cx.user());
                for (ImportRow r : g) r.ref(d.number());
            }
        }
    }

    /** Original budgets and supplements for existing projects, as budget documents applied to the project. */
    @Component
    public static class BudgetImporter implements ImportHandler {
        private final DocEngine engine;
        private final RecordStores stores;
        private final MasterDataDirectory md;

        public BudgetImporter(DocEngine engine, RecordStores stores, MasterDataDirectory md) { this.engine = engine; this.stores = stores; this.md = md; }

        @Override public String code() { return "PS_BUDGET"; }
        @Override public String module() { return "ps"; }
        @Override public String title() { return "Project budgets"; }
        @Override public String description() { return "One row per WBS element and budget kind (ORIGINAL or SUPPLEMENT). Rows of one project and kind become one budget document, applied to the project; where an approval chain is configured for budget documents the document waits for approval. The project is a project number or the projectKey of the PS_PROJECT import."; }
        @Override public int order() { return 95; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("project", "Project", "Project number or the legacy projectKey", "PJ-00001"), ImportColumn.req("wbs", "WBS element", "A leaf element", "1.1"), ImportColumn.req("amount", "Amount", "Major units, greater than zero", "50000.00"),
                    ImportColumn.opt("kind", "Kind", "ORIGINAL (default) or SUPPLEMENT", "ORIGINAL"), ImportColumn.opt("reason", "Reason", "Default: Data migration", ""), ImportColumn.opt("docDate", "Document date", "YYYY-MM-DD; blank = today", ""));
        }
        @Override public List<String> keyColumns() { return List.of("project", "wbs", "kind"); }
        @Override public String permission() { return PsA1Types.P_IMPORT_BUDGET; }

        private String kind(ImportRow r) { return r.opt("kind") == null ? "ORIGINAL" : r.get("kind").toUpperCase(java.util.Locale.ROOT); }

        private Map<String, List<ImportRow>> groups(ImportContext cx, List<ImportRow> rows) { Map<String, List<ImportRow>> g = new LinkedHashMap<>(); for (ImportRow r : rows) g.computeIfAbsent(project(cx, r) + "|" + kind(r), k -> new ArrayList<>()).add(r); return g; }

        private Map<String, Object> header(String project, String kind, ImportRow f) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("project", project); h.put("budgetKind", kind); h.put("reason", f.opt("reason") == null ? "Data migration" : f.get("reason"));
            h.put("docDate", f.opt("docDate") == null ? java.time.LocalDate.now().toString() : f.get("docDate"));
            return h;
        }

        private List<Map<String, Object>> lines(String project, List<ImportRow> g) {
            Doc prj = stores.of("ps").find(PsDocTypes.PROJECT, project).orElseThrow(() -> new IllegalArgumentException("Project " + project + " does not exist (import PS_PROJECT first)."));
            int mu = md.currencyMinorUnits(prj.currency()).orElse(2);
            List<Map<String, Object>> out = new ArrayList<>();
            java.util.Set<String> leaves = new java.util.HashSet<>();
            for (Map<String, Object> pl : com.alphaxine.alphavyne.platform.common.records.Data.lines(prj.data())) if (com.alphaxine.alphavyne.platform.common.records.Data.bool(pl, "leaf")) leaves.add(com.alphaxine.alphavyne.platform.common.records.Data.str(pl, "wbs"));
            for (ImportRow r : g) {
                if (!leaves.contains(r.get("wbs"))) throw new IllegalArgumentException("WBS element " + r.get("wbs") + " is not a leaf element of project " + project + ".");   // the hook that checks this runs at commit, so it is checked here too
                Map<String, Object> l = new LinkedHashMap<>(); l.put("wbs", r.get("wbs")); l.put("amount", ImportParse.money(r.get("amount"), mu)); out.add(l);
            }
            return out;
        }

        @Override
        public void validate(ImportContext cx, List<ImportRow> rows) {
            for (Map.Entry<String, List<ImportRow>> e : groups(cx, rows).entrySet()) {
                String[] k = e.getKey().split("\\|");
                ImportRow f = e.getValue().get(0);
                if (!List.of("ORIGINAL", "SUPPLEMENT").contains(k[1])) { e.getValue().forEach(r -> r.error("Kind must be ORIGINAL or SUPPLEMENT.")); continue; }
                try {
                    List<Map<String, Object>> ls = lines(k[0], e.getValue());
                    for (String err : engine.check("ps", PsA1Types.BUDGET, header(k[0], k[1], f), ls, cx.user())) f.error(err);
                } catch (IllegalArgumentException ex) { f.error(ex.getMessage()); }
            }
        }

        @Override
        public void commit(ImportContext cx, List<ImportRow> rows) {
            for (Map.Entry<String, List<ImportRow>> e : groups(cx, rows).entrySet()) {
                String[] k = e.getKey().split("\\|");
                Doc d = engine.create("ps", PsA1Types.BUDGET, header(k[0], k[1], e.getValue().get(0)), lines(k[0], e.getValue()), cx.user());
                Doc applied = engine.transition("ps", PsA1Types.BUDGET, d.number(), "apply", Map.of(), cx.user());
                for (ImportRow r : e.getValue()) r.ref(applied.number());
            }
        }
    }

    /** Billing plans (DRAFT: review and activate them on the screen). */
    @Component
    public static class BillingPlanImporter implements ImportHandler {
        private final DocEngine engine;
        private final RecordStores stores;
        private final MasterDataDirectory md;

        public BillingPlanImporter(DocEngine engine, RecordStores stores, MasterDataDirectory md) { this.engine = engine; this.stores = stores; this.md = md; }

        @Override public String code() { return "PS_BILLING_PLAN"; }
        @Override public String module() { return "ps"; }
        @Override public String title() { return "Project billing plans"; }
        @Override public String description() { return "One row per milestone. The plan columns (contract value, advance, retention) are given on the first row of each project. Milestones carry a share in basis points (stage milestones must total 10000) or a fixed amount. Plans are created DRAFT; nothing is invoiced. Already achieved or invoiced milestones are not migrated here."; }
        @Override public int order() { return 96; }
        @Override public List<ImportColumn> columns() {
            return List.of(ImportColumn.req("project", "Project", "Project number or the legacy projectKey; the project needs a customer", "PJ-00001"), ImportColumn.opt("contractValue", "Contract value", "Major units, first row of the project", "1000000.00"), ImportColumn.opt("advanceBp", "Advance (bp)", "Basis points of the contract value, 0 = none", "0"),
                    ImportColumn.opt("retentionBp", "Retention (bp)", "Basis points withheld from each stage invoice", "0"), ImportColumn.req("milestone", "Milestone", "Name", "Go-live"), ImportColumn.opt("percentBp", "Share (bp)", "Share of the contract value, or give an amount", "5000"),
                    ImportColumn.opt("amount", "Fixed amount", "Variation milestones, major units", ""), ImportColumn.opt("wbs", "WBS element", "Optional", ""), ImportColumn.opt("dueDate", "Planned date", "YYYY-MM-DD", ""));
        }
        @Override public List<String> keyColumns() { return List.of("project", "milestone"); }
        @Override public String permission() { return PsA1Types.P_IMPORT_BILLING; }

        private Map<String, List<ImportRow>> groups(ImportContext cx, List<ImportRow> rows) { Map<String, List<ImportRow>> g = new LinkedHashMap<>(); for (ImportRow r : rows) g.computeIfAbsent(project(cx, r), k -> new ArrayList<>()).add(r); return g; }

        private Object[] build(String project, List<ImportRow> g) {
            Doc prj = stores.of("ps").find(PsDocTypes.PROJECT, project).orElseThrow(() -> new IllegalArgumentException("Project " + project + " does not exist (import PS_PROJECT first)."));
            int mu = md.currencyMinorUnits(prj.currency()).orElse(2);
            ImportRow f = g.get(0);
            if (f.opt("contractValue") == null) throw new IllegalArgumentException("The first row of project " + project + " needs the contract value.");
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("project", project); h.put("contractValue", ImportParse.money(f.get("contractValue"), mu)); h.put("currency", prj.currency());
            if (f.opt("advanceBp") != null) h.put("advanceBp", ImportParse.whole(f.get("advanceBp"), 0, 10000));
            if (f.opt("retentionBp") != null) h.put("retentionBp", ImportParse.whole(f.get("retentionBp"), 0, 10000));
            List<Map<String, Object>> ls = new ArrayList<>();
            for (ImportRow r : g) {
                Map<String, Object> l = new LinkedHashMap<>();
                l.put("name", r.get("milestone"));
                if (r.opt("percentBp") != null) l.put("percentBp", ImportParse.whole(r.get("percentBp"), 0, 10000));
                if (r.opt("amount") != null) l.put("amount", ImportParse.money(r.get("amount"), mu));
                if (r.opt("wbs") != null) l.put("wbs", r.get("wbs"));
                if (r.opt("dueDate") != null) l.put("dueDate", ImportParse.date(r.get("dueDate")).toString());
                ls.add(l);
            }
            return new Object[] {h, ls};
        }

        @Override
        @SuppressWarnings("unchecked")
        public void validate(ImportContext cx, List<ImportRow> rows) {
            for (Map.Entry<String, List<ImportRow>> e : groups(cx, rows).entrySet()) {
                ImportRow f = e.getValue().get(0);
                try {
                    Object[] b = build(e.getKey(), e.getValue());
                    for (String err : engine.check("ps", PsDocTypes.BILLPLAN, (Map<String, Object>) b[0], (List<Map<String, Object>>) b[1], cx.user())) f.error(err);
                } catch (IllegalArgumentException ex) { f.error(ex.getMessage()); }
            }
        }

        @Override
        @SuppressWarnings("unchecked")
        public void commit(ImportContext cx, List<ImportRow> rows) {
            for (Map.Entry<String, List<ImportRow>> e : groups(cx, rows).entrySet()) {
                Object[] b = build(e.getKey(), e.getValue());
                Doc d = engine.create("ps", PsDocTypes.BILLPLAN, (Map<String, Object>) b[0], (List<Map<String, Object>>) b[1], cx.user());
                for (ImportRow r : e.getValue()) r.ref(d.number());
            }
        }
    }
}
