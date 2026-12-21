package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.pdf.IndianMoney;
import com.alphaxine.alphavyne.platform.common.pdf.TablePdf;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.ps.api.PsB2;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Wave B2 Project System reads and rules: the project status report (PS-056) as data and PDF, the roll-up of a programme of projects (PS-011), parent validation, and planning / simulation versions
 * with their comparison to the live project (PS-010). Read only apart from the validations; nothing here posts or changes a project.
 */
@Service
public class PsB2Service {
    private final RecordStores stores;
    private final ConfigApi config;
    private final ProjectService projects;
    private final ForecastService forecast;
    private final ProjectDatesService dates;
    private final ProgressMeasureService progress;

    public PsB2Service(RecordStores stores, ConfigApi config, ProjectService projects, ForecastService forecast, ProjectDatesService dates, ProgressMeasureService progress) {
        this.stores = stores; this.config = config; this.projects = projects; this.forecast = forecast; this.dates = dates; this.progress = progress;
    }

    private RecordStore store() { return stores.of("ps"); }

    private Doc project(String number) { return store().find(PsDocTypes.PROJECT, number).orElseThrow(() -> new PlatformException.NotFound("Project " + number + " does not exist.")); }

    // ---- PS-011 hierarchy --------------------------------------------------------------------------------------------------------------------

    /** Checks the parent project of a project being saved (called from the project's own validation). Adds to {@code errors}; with the switch off a parent is refused. */
    public void validateParent(Doc d, List<String> errors) { validateParent(store(), config, d, errors); }

    public static void validateParent(RecordStore store, ConfigApi config, Doc d, List<String> errors) {
        String parent = Data.str(d.data(), "parentProject");
        if (parent == null || parent.isBlank()) return;
        if (!config.bool(PsB2.CFG_HIERARCHY, d.companyCode())) { errors.add("Projects in a programme are not switched on (ps.hierarchy.enabled)."); return; }
        if (parent.equals(d.number())) { errors.add("A project cannot be its own parent."); return; }
        Doc p = store.find(PsDocTypes.PROJECT, parent).orElse(null);
        if (p == null) { errors.add("Parent project " + parent + " does not exist."); return; }
        if (!java.util.Objects.equals(p.companyCode(), d.companyCode())) errors.add("The parent project is in company code " + p.companyCode() + "; a programme stays inside one company code.");
        if ("CANCELLED".equals(p.status()) || "ARCHIVED".equals(p.status())) errors.add("Parent project " + parent + " is " + p.status() + ".");
        int depth = 2; String cur = Data.str(p.data(), "parentProject"); Set<String> seen = new HashSet<>(); seen.add(parent);
        while (cur != null && !cur.isBlank()) {
            if (cur.equals(d.number())) { errors.add("The parent chain leads back to this project: a programme cannot contain itself."); return; }
            if (!seen.add(cur)) break;
            depth++;
            Doc up = store.find(PsDocTypes.PROJECT, cur).orElse(null);
            cur = up == null ? null : Data.str(up.data(), "parentProject");
        }
        long max = config.number(PsB2.CFG_HIERARCHY_DEPTH, d.companyCode());
        if (max > 0 && depth > max) errors.add("The programme would be " + depth + " levels deep; the configured limit is " + max + ".");
    }

    /** One programme: the project and every sub-project below it, with own and rolled-up budget and actual. Subtotals are kept per currency. */
    public Map<String, Object> programme(String root) {
        Doc top = project(root);
        Map<String, List<Doc>> kids = new HashMap<>();
        for (Doc p : store().list(RecordStore.Query.of(PsDocTypes.PROJECT).limit(20000))) {
            String par = Data.str(p.data(), "parentProject");
            if (par != null && !par.isBlank() && !"CANCELLED".equals(p.status())) kids.computeIfAbsent(par, k -> new ArrayList<>()).add(p);
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, long[]> totals = new TreeMap<>();
        walk(top, 1, kids, rows, totals, new HashSet<>());
        Map<String, Object> byCur = new LinkedHashMap<>();
        totals.forEach((c, v) -> byCur.put(c, Data.mapOf("budget", v[0], "actual", v[1], "remaining", v[0] - v[1])));
        return Data.mapOf("project", root, "enabled", config.bool(PsB2.CFG_HIERARCHY, top.companyCode()), "rows", rows, "totalsByCurrency", byCur, "projects", (long) rows.size());
    }

    @SuppressWarnings("unchecked")
    private long[] walk(Doc p, int level, Map<String, List<Doc>> kids, List<Map<String, Object>> rows, Map<String, long[]> totals, Set<String> seen) {
        if (!seen.add(p.number())) return new long[2];
        Map<String, Object> own = projects.budgetVsActual(p.number());
        long ob = (Long) own.get("totalBudget"), oa = (Long) own.get("totalActual");
        Map<String, Object> row = new LinkedHashMap<>();
        rows.add(row);
        long rb = ob, ra = oa;
        Map<String, long[]> sub = new TreeMap<>();
        List<Doc> ch = kids.getOrDefault(p.number(), List.of());
        for (Doc c : ch) {
            int before = rows.size();
            long[] v = walk(c, level + 1, kids, rows, totals, seen);
            if (c.currency() != null && c.currency().equals(p.currency())) { rb += v[0]; ra += v[1]; }
            else if (before < rows.size()) { /* another currency: counted in the totals by currency, not added to the parent's own currency */ }
        }
        totals.computeIfAbsent(p.currency(), k -> new long[2]);
        totals.get(p.currency())[0] += ob; totals.get(p.currency())[1] += oa;
        row.put("project", p.number()); row.put("name", Data.str(p.data(), "name")); row.put("level", (long) level); row.put("parent", Data.str(p.data(), "parentProject")); row.put("status", p.status()); row.put("currency", p.currency());
        row.put("ownBudget", ob); row.put("ownActual", oa); row.put("budget", rb); row.put("actual", ra); row.put("remaining", rb - ra); row.put("children", (long) ch.size());
        return new long[] {rb, ra};
    }

    // ---- PS-056 status report ----------------------------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    public Map<String, Object> statusReport(String number, LocalDate asOf) {
        Doc prj = project(number);
        Map<String, Object> budget = projects.budgetVsActual(number), fc = forecast.report(number), dt = dates.report(number), pr = progress.measure(number, asOf);
        List<Map<String, Object>> open = new ArrayList<>();
        long billed = 0, contract = 0;
        for (Doc bp : store().list(RecordStore.Query.of(PsDocTypes.BILLPLAN).data("project", number).status("ACTIVE").limit(10))) {
            contract += Data.lng(bp.data(), "contractValue");
            if (bp.data().get("invoices") instanceof List<?> inv) for (Object o : inv) if (o instanceof Map<?, ?> m && "POSTED".equals(m.get("status")) && m.get("net") instanceof Number n) billed += n.longValue();
            int i = 0;
            for (Map<String, Object> l : Data.lines(bp.data())) {
                i++;
                if (Boolean.TRUE.equals(l.get("achieved"))) continue;
                String due = Data.str(l, "forecastDate") != null ? Data.str(l, "forecastDate") : Data.str(l, "dueDate");
                open.add(Data.mapOf("plan", bp.number(), "line", (long) i, "milestone", Data.str(l, "name"), "due", due, "late", due != null && LocalDate.parse(due).isBefore(asOf)));
            }
        }
        List<Map<String, Object>> late = new ArrayList<>();
        for (Map<String, Object> r : (List<Map<String, Object>>) dt.get("rows")) if (Boolean.TRUE.equals(r.get("overdue")) || (r.get("slipDays") instanceof Number n && n.longValue() > 0)) late.add(r);
        Map<String, Object> total = (Map<String, Object>) fc.get("total");
        long tb = (Long) budget.get("totalBudget"), ta = (Long) budget.get("totalActual");
        long eac = ((Number) total.get("eac")).longValue();
        String rag = eac > tb && tb > 0 ? "RED" : ta * 10 > tb * 9 && tb > 0 ? "AMBER" : "GREEN";
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("project", number); out.put("name", Data.str(prj.data(), "name")); out.put("status", prj.status()); out.put("manager", Data.str(prj.data(), "manager")); out.put("customer", Data.str(prj.data(), "customer"));
        out.put("currency", prj.currency()); out.put("asOf", asOf.toString()); out.put("start", Data.str(prj.data(), "startDate")); out.put("end", Data.str(prj.data(), "endDate"));
        out.put("progressBp", pr.get("projectPercentBp")); out.put("budget", tb); out.put("actual", ta); out.put("estimateAtCompletion", eac); out.put("varianceAtCompletion", tb - eac); out.put("costRag", rag);
        out.put("revenue", total.get("revenue")); out.put("margin", total.get("margin")); out.put("marginBp", total.get("marginBp")); out.put("contractValue", contract); out.put("billedToDate", billed);
        out.put("openMilestones", open); out.put("lateElements", late); out.put("wbs", budget.get("rows"));
        out.put("note", "Cost RAG: RED when the estimate at completion is above the budget, AMBER when 90 % of the budget is used, else GREEN. The estimate uses the active forecast; elements without one show the remaining budget.");
        return out;
    }

    @SuppressWarnings("unchecked")
    public byte[] statusPdf(String number, LocalDate asOf, String company, String name, String footer) {
        Map<String, Object> r = statusReport(number, asOf);
        int dec = 2;
        TablePdf pdf = new TablePdf(name, "Project status report: " + number + " " + r.get("name"), "As of " + asOf + "  |  status " + r.get("status") + "  |  manager " + (r.get("manager") == null ? "-" : r.get("manager")) + "  |  amounts in " + r.get("currency"), footer);
        pdf.table(List.of("Measure", "Value"), new double[] {3, 2}, new boolean[] {false, true}, List.of(
                List.of("Progress (percent)", pct(r.get("progressBp"))), List.of("Budget", m(r.get("budget"), dec)), List.of("Actual cost", m(r.get("actual"), dec)), List.of("Estimate at completion", m(r.get("estimateAtCompletion"), dec)),
                List.of("Variance at completion", m(r.get("varianceAtCompletion"), dec)), List.of("Cost status", String.valueOf(r.get("costRag"))), List.of("Contract value", m(r.get("contractValue"), dec)), List.of("Billed to date", m(r.get("billedToDate"), dec)),
                List.of("Forecast margin", r.get("margin") == null ? "-" : m(r.get("margin"), dec))));
        pdf.heading("Work breakdown");
        List<List<String>> rows = new ArrayList<>();
        for (Map<String, Object> w : (List<Map<String, Object>>) r.get("wbs")) rows.add(List.of(String.valueOf(w.get("wbs")), String.valueOf(w.get("name")), m(w.get("budget"), dec), m(w.get("actual"), dec), m(w.get("remaining"), dec)));
        pdf.table(List.of("WBS", "Name", "Budget", "Actual", "Remaining"), new double[] {1, 3, 2, 2, 2}, new boolean[] {false, false, true, true, true}, rows);
        pdf.heading("Open milestones");
        List<List<String>> ms = new ArrayList<>();
        for (Map<String, Object> o : (List<Map<String, Object>>) r.get("openMilestones")) ms.add(List.of(String.valueOf(o.get("plan")), String.valueOf(o.get("milestone")), o.get("due") == null ? "-" : String.valueOf(o.get("due")), Boolean.TRUE.equals(o.get("late")) ? "LATE" : ""));
        pdf.table(List.of("Plan", "Milestone", "Due", ""), new double[] {2, 4, 2, 1}, null, ms);
        pdf.heading("Elements late or slipping");
        List<List<String>> lt = new ArrayList<>();
        for (Map<String, Object> o : (List<Map<String, Object>>) r.get("lateElements")) lt.add(List.of(String.valueOf(o.get("wbs")), String.valueOf(o.get("name")), String.valueOf(o.get("plannedFinish")), String.valueOf(o.get("slipDays"))));
        pdf.table(List.of("WBS", "Name", "Planned finish", "Slip (days)"), new double[] {1, 4, 2, 2}, new boolean[] {false, false, false, true}, lt);
        pdf.note((String) r.get("note"));
        return pdf.build();
    }

    private static String m(Object v, int dec) { return IndianMoney.group(v instanceof Number n ? n.longValue() : 0, dec); }

    private static String pct(Object bp) { long v = bp instanceof Number n ? n.longValue() : 0; return (v / 100) + "." + String.format("%02d", v % 100) + " %"; }

    // ---- PS-010 versions ---------------------------------------------------------------------------------------------------------------------

    /** Before a version is saved: the switch, the project, the lines (copied from the live project when none are given) and the element rules. */
    public Doc versionBeforeSave(Doc d, boolean creating) {
        Doc prj = project(Data.str(d.data(), "project"));
        if (!config.bool(PsB2.CFG_VERSIONS, prj.companyCode())) throw new PlatformException.Invalid("Project versions are not switched on (ps.versions.enabled).");
        List<Map<String, Object>> lines = Data.lines(d.data());
        if (lines.isEmpty() && creating) {
            for (Map<String, Object> l : Data.lines(prj.data())) {
                Map<String, Object> c = new LinkedHashMap<>();
                for (String k : List.of("wbs", "name", "parent", "budget", "start", "finish")) if (l.get(k) != null) c.put(k, l.get(k));
                lines.add(c);
            }
        }
        List<String> errors = new ArrayList<>();
        Set<String> codes = new HashSet<>();
        for (Map<String, Object> l : lines) if (!codes.add(Data.str(l, "wbs"))) errors.add("WBS element " + Data.str(l, "wbs") + " appears twice in the version.");
        Set<String> parents = new HashSet<>();
        for (Map<String, Object> l : lines) {
            String p = Data.str(l, "parent");
            if (p != null) { parents.add(p); if (!codes.contains(p)) errors.add("WBS element " + Data.str(l, "wbs") + ": parent " + p + " is not in the version."); }
            if (l.get("budget") != null && Data.lng(l, "budget") < 0) errors.add("WBS element " + Data.str(l, "wbs") + ": the budget must not be negative.");
            if (Data.str(l, "start") != null && Data.str(l, "finish") != null && LocalDate.parse(Data.str(l, "finish")).isBefore(LocalDate.parse(Data.str(l, "start")))) errors.add("WBS element " + Data.str(l, "wbs") + ": the finish is before the start.");
        }
        for (Map<String, Object> l : lines) if (parents.contains(Data.str(l, "wbs")) && l.get("budget") != null && Data.lng(l, "budget") != 0) errors.add("WBS element " + Data.str(l, "wbs") + " has children: budget the leaf elements.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", lines);
        m.put("totalBudget", lines.stream().filter(l -> !parents.contains(Data.str(l, "wbs"))).mapToLong(l -> l.get("budget") == null ? 0 : Data.lng(l, "budget")).sum());
        return d.withData(m);
    }

    /** A version against the live project: per WBS element the budget and date difference, elements added in or missing from the version, and the totals. */
    public Map<String, Object> compareVersion(String versionNumber) {
        Doc v = store().find(PsB2.VERSION, versionNumber).orElseThrow(() -> new PlatformException.NotFound("Version " + versionNumber + " does not exist."));
        Doc prj = project(Data.str(v.data(), "project"));
        Map<String, Map<String, Object>> live = new LinkedHashMap<>(), ver = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(prj.data())) live.put(Data.str(l, "wbs"), l);
        for (Map<String, Object> l : Data.lines(v.data())) ver.put(Data.str(l, "wbs"), l);
        Set<String> parentsLive = new HashSet<>(), parentsVer = new HashSet<>();
        live.values().forEach(l -> { if (Data.str(l, "parent") != null) parentsLive.add(Data.str(l, "parent")); });
        ver.values().forEach(l -> { if (Data.str(l, "parent") != null) parentsVer.add(Data.str(l, "parent")); });
        List<String> codes = new ArrayList<>(live.keySet());
        for (String c : ver.keySet()) if (!live.containsKey(c)) codes.add(c);
        List<Map<String, Object>> rows = new ArrayList<>();
        long lb = 0, vb = 0;
        for (String c : codes) {
            Map<String, Object> a = live.get(c), b = ver.get(c);
            long la = a == null || parentsLive.contains(c) || a.get("budget") == null ? 0 : Data.lng(a, "budget"), vbd = b == null || parentsVer.contains(c) || b.get("budget") == null ? 0 : Data.lng(b, "budget");
            lb += la; vb += vbd;
            String state = a == null ? "ADDED" : b == null ? "REMOVED" : la != vbd || !java.util.Objects.equals(Data.str(a, "finish"), Data.str(b, "finish")) || !java.util.Objects.equals(Data.str(a, "start"), Data.str(b, "start")) ? "CHANGED" : "SAME";
            rows.add(Data.mapOf("wbs", c, "name", Data.str(b != null ? b : a, "name"), "state", state, "liveBudget", la, "versionBudget", vbd, "budgetDifference", vbd - la,
                    "liveFinish", a == null ? null : Data.str(a, "finish"), "versionFinish", b == null ? null : Data.str(b, "finish")));
        }
        return Data.mapOf("version", versionNumber, "project", prj.number(), "versionKind", Data.str(v.data(), "versionKind"), "liveBudget", lb, "versionBudget", vb, "difference", vb - lb, "rows", rows,
                "note", "A version never changes the project. To adopt a plan, raise a change order or edit the project (planned status) by hand.");
    }
}
