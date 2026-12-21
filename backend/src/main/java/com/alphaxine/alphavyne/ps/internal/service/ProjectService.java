package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.co.api.CostingApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.config.PsModuleConfig;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Projects: WBS validation, cost bookings against leaf elements with budget control, rolled-up budget against actual. Cost goes to Controlling on the project's cost centre when it is booked. */
@Service
public class ProjectService {
    private final RecordStores stores;
    private final CostingApi costing;
    private final OrgDirectory org;
    private final ConfigApi config;

    private final StructureRules structure;
    private final AvailabilityControl avc;
    private final CloseChecks closeChecks;

    public ProjectService(RecordStores stores, CostingApi costing, OrgDirectory org, ConfigApi config) { this(stores, costing, org, config, null, null, null); }

    /** With the Wave A1 rules (profiles, element status, availability control, close checks); the four-argument constructor leaves them out. */
    @org.springframework.beans.factory.annotation.Autowired
    public ProjectService(RecordStores stores, CostingApi costing, OrgDirectory org, ConfigApi config, StructureRules structure, AvailabilityControl avc, CloseChecks closeChecks) {
        this.stores = stores; this.costing = costing; this.org = org; this.config = config; this.structure = structure; this.avc = avc; this.closeChecks = closeChecks;
    }

    RecordStore store() { return stores.of("ps"); }

    public Doc projectBeforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        if (!org.costCentreExists(Data.str(d.data(), "costCentre"))) errors.add("Cost centre " + Data.str(d.data(), "costCentre") + " does not exist in the organisation structure.");
        if (LocalDate.parse(Data.str(d.data(), "endDate")).isBefore(LocalDate.parse(Data.str(d.data(), "startDate")))) errors.add("The planned end is before the start.");
        if (org.companyCurrency(d.companyCode()).map(c -> !c.equals(d.currency())).orElse(false)) errors.add("Projects are budgeted in the company currency.");
        List<Map<String, Object>> lines = Data.lines(d.data());
        if (lines.isEmpty()) errors.add("A project needs at least one WBS element.");
        Map<String, Map<String, Object>> byCode = new HashMap<>();
        for (Map<String, Object> l : lines) if (byCode.put(Data.str(l, "wbs"), l) != null) errors.add("WBS element " + Data.str(l, "wbs") + " appears twice.");
        Set<String> parents = new HashSet<>();
        for (Map<String, Object> l : lines) {
            String p = Data.str(l, "parent");
            if (p != null) { parents.add(p); if (!byCode.containsKey(p)) errors.add("WBS element " + Data.str(l, "wbs") + ": parent " + p + " is not in this project."); }
            String cur = p; int guard = 0;
            while (cur != null && byCode.containsKey(cur) && guard++ < 50) { if (cur.equals(Data.str(l, "wbs"))) { errors.add("WBS element " + cur + " is its own ancestor."); break; } cur = Data.str(byCode.get(cur), "parent"); }
        }
        for (Map<String, Object> l : lines) {
            boolean leaf = !parents.contains(Data.str(l, "wbs"));
            long b = l.get("budget") == null ? 0 : Data.lng(l, "budget");
            if (b < 0) errors.add("WBS element " + Data.str(l, "wbs") + ": the budget must not be negative.");
            if (!leaf && b != 0) errors.add("WBS element " + Data.str(l, "wbs") + " has children: budget the leaf elements; the parent rolls them up.");
            l.put("leaf", leaf);
            if (Data.str(l, "start") != null && Data.str(l, "finish") != null && LocalDate.parse(Data.str(l, "finish")).isBefore(LocalDate.parse(Data.str(l, "start")))) errors.add("WBS element " + Data.str(l, "wbs") + ": the finish is before the start.");
        }
        ProjectDatesService.validate(lines, config.bool(com.alphaxine.alphavyne.ps.api.PsB1.CFG_PROGRESS_METHODS, d.companyCode()), config.bool(com.alphaxine.alphavyne.ps.api.PsB1.CFG_DATES_STRICT, d.companyCode()), LocalDate.now(), errors);   // B1: PS-005, PS-017
        PsB2Service.validateParent(store(), config, d, errors);   // B2 PS-011
        Map<String, Object> defaults = structure == null ? Map.of() : structure.beforeSave(d, lines, errors);
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("lines", lines); m.putAll(defaults);
        m.put("totalBudget", lines.stream().filter(l -> Data.bool(l, "leaf")).mapToLong(l -> l.get("budget") == null ? 0 : Data.lng(l, "budget")).sum());
        return d.withData(m);
    }

    public Doc projectTransition(Doc d, String action) { return projectTransition(d, action, Map.of(), null); }

    public Doc projectTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        if ("close".equals(action)) {
            Map<String, Object> m = closeChecks == null || by == null ? new LinkedHashMap<>(d.data()) : closeChecks.enforce(d, params == null ? Map.of() : params, by);
            m.put("closedOn", LocalDate.now().toString());
            if (structure != null) m = structure.onClose(d.withData(m));
            return d.withData(m);
        }
        if ("release".equals(action) && structure != null) return d.withData(structure.onRelease(d));
        if ("archive".equals(action)) {
            Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("archivedOn", LocalDate.now().toString()); if (by != null) m.put("archivedBy", by.username());
            return d.withData(m);
        }
        return d;
    }

    private long actualOf(String project, String wbs) {
        long sum = 0;
        for (Doc c : store().list(RecordStore.Query.of(PsDocTypes.COST).data("project", project).limit(50000)))
            if ("POSTED".equals(c.status()) && (wbs == null || wbs.equals(Data.str(c.data(), "wbs")))) sum += c.amount();
        return sum;
    }

    /** Project-level access (PS-053): a viewer or an outsider may not book cost on a project when access control is on. */
    public void requireWrite(String project, Principal by) { if (structure != null && by != null) structure.requireWrite(store().find(PsDocTypes.PROJECT, project).orElse(null), by); }

    public Doc costBeforeSave(Doc d, Principal by) {
        Doc prj = store().find(PsDocTypes.PROJECT, Data.str(d.data(), "project")).orElseThrow(() -> new PlatformException.Invalid("Project " + Data.str(d.data(), "project") + " does not exist."));
        List<String> errors = new ArrayList<>();
        if (!"ACTIVE".equals(prj.status())) errors.add("Project " + prj.number() + " is " + prj.status() + "; cost can only be booked on a released project.");
        if (!prj.companyCode().equals(d.companyCode())) errors.add("The project belongs to company code " + prj.companyCode() + ".");
        if (!prj.currency().equals(d.currency())) errors.add("Currency must be the project currency " + prj.currency() + ".");
        Map<String, Object> el = Data.lines(prj.data()).stream().filter(l -> Data.str(d.data(), "wbs").equals(Data.str(l, "wbs"))).findFirst().orElse(null);
        if (el == null) errors.add("WBS element " + Data.str(d.data(), "wbs") + " is not in project " + prj.number() + ".");
        else if (!Data.bool(el, "leaf")) errors.add("WBS element " + Data.str(d.data(), "wbs") + " has children; book on a leaf element.");
        if (d.amount() == 0) errors.add("The amount must not be zero.");
        if (el != null && Data.bool(el, "leaf") && structure != null) errors.addAll(structure.costBlockers(prj, el));
        if (config.bool(com.alphaxine.alphavyne.ps.internal.config.PsA1Config.COST_ELEMENT_STRICT, null)) {
            String ce = Data.str(d.data(), "costElement");
            if (ce != null && store().find("ref." + com.alphaxine.alphavyne.ps.api.PsA1Types.COST_ELEMENT, ce.toUpperCase(java.util.Locale.ROOT)).filter(x -> "ACTIVE".equals(x.status())).isEmpty()) errors.add("Cost element " + ce + " is not an active project cost element (configuration).");
        }
        List<String> gates = StageGateService.unmet(store(), prj.number(), "blocksCost");
        if (!gates.isEmpty()) errors.add("Stage gate " + String.join(", ", gates) + " must be passed before cost can be booked on project " + prj.number() + ".");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        long budget = el.get("budget") == null ? 0 : Data.lng(el, "budget"), after = actualOf(prj.number(), Data.str(d.data(), "wbs")) + d.amount();
        boolean over = after > budget;
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("costCentre", Data.str(prj.data(), "costCentre")); m.put("overBudget", over);
        m.put("budgetAtBooking", budget); m.put("actualAfter", after);
        AvailabilityControl.Decision avcDecision = avc == null ? null : avc.check(prj, el, after - d.amount(), d.amount());
        if (avcDecision != null) {
            // availability control (PS-014): the profile's thresholds replace the binary comparison with the budget
            m.put("avcLevel", avcDecision.level()); m.put("avcUsedBp", avcDecision.usedBp()); m.put("avcCommitments", avcDecision.commitments());
            if (!avcDecision.message().isEmpty()) m.put("avcMessage", avcDecision.message());
            if ("ERROR".equals(avcDecision.level()) && config.bool(PsModuleConfig.Keys.BLOCK_OVERRUN, null)) return d.withStatus("BLOCKED").withData(m);
            return d.withData(m);
        }
        if (over && config.bool(PsModuleConfig.Keys.BLOCK_OVERRUN, null)) return d.withStatus("BLOCKED").withData(m);   // waits for a user with the override permission
        return d.withData(m);
    }

    /** After the document is stored the cost goes to Controlling; a reversal books the opposite. */
    public void costPosted(Doc d, String actor) {
        costing.record(new CostingApi.Actual(Data.str(d.data(), "costCentre"), d.companyCode(), d.docDate(), Data.str(d.data(), "costElement"), d.amount(), d.currency(), d.number(), "Project " + Data.str(d.data(), "project") + " " + Data.str(d.data(), "wbs")), actor);
    }

    public Doc costReversed(Doc d, String actor) {
        costing.record(new CostingApi.Actual(Data.str(d.data(), "costCentre"), d.companyCode(), LocalDate.now(), Data.str(d.data(), "costElement"), -d.amount(), d.currency(), d.number(), "Reversal of " + d.number()), actor);
        return d;
    }

    /** Budget, actual, remaining and percentage per WBS element; parents are the sum of their children. */
    public Map<String, Object> budgetVsActual(String project) {
        Doc prj = store().find(PsDocTypes.PROJECT, project).orElseThrow(() -> new PlatformException.NotFound("Project " + project + " does not exist."));
        List<Map<String, Object>> lines = Data.lines(prj.data());
        Map<String, long[]> val = new LinkedHashMap<>();
        for (Map<String, Object> l : lines) val.put(Data.str(l, "wbs"), new long[] {l.get("budget") == null ? 0 : Data.lng(l, "budget"), actualOf(project, Data.str(l, "wbs"))});
        Map<String, Map<String, Object>> byCode = new HashMap<>();
        for (Map<String, Object> l : lines) byCode.put(Data.str(l, "wbs"), l);
        for (Map<String, Object> l : lines) if (Data.bool(l, "leaf")) {
            String p = Data.str(l, "parent"); int guard = 0;
            while (p != null && guard++ < 50) { long[] pv = val.get(p); pv[0] += val.get(Data.str(l, "wbs"))[0]; pv[1] += val.get(Data.str(l, "wbs"))[1]; p = Data.str(byCode.get(p), "parent"); }
        }
        List<Object> rows = new ArrayList<>();
        for (Map<String, Object> l : lines) {
            long[] v = val.get(Data.str(l, "wbs"));
            rows.add(Data.mapOf("wbs", Data.str(l, "wbs"), "name", Data.str(l, "name"), "parent", Data.str(l, "parent") == null ? "" : Data.str(l, "parent"), "leaf", Data.bool(l, "leaf"), "budget", v[0], "actual", v[1], "remaining", v[0] - v[1], "percent", v[0] == 0 ? 0.0 : Math.round(v[1] * 1000.0 / v[0]) / 10.0));
        }
        long tb = lines.stream().filter(l -> Data.bool(l, "leaf")).mapToLong(l -> val.get(Data.str(l, "wbs"))[0]).sum(), ta = actualOf(project, null);
        return Data.mapOf("project", project, "status", prj.status(), "rows", rows, "totalBudget", tb, "totalActual", ta, "remaining", tb - ta);
    }

    /**
     * Reconciles the project's cost bookings with Controlling (PS-006): every booking has to be in Controlling at its own amount on the project cost centre (a released-then-reversed booking nets to
     * zero). Returns the bookings that differ and the totals; the FI ledger is not part of it because project bookings are management-accounting entries (see the approval on ledger reconciliation).
     */
    public Map<String, Object> reconcile(String project) {
        Doc prj = store().find(PsDocTypes.PROJECT, project).orElseThrow(() -> new PlatformException.NotFound("Project " + project + " does not exist."));
        List<Object> diffs = new ArrayList<>();
        long ps = 0, co = 0, checked = 0;
        for (Doc c : store().list(RecordStore.Query.of(PsDocTypes.COST).data("project", project).limit(50000))) {
            if ("BLOCKED".equals(c.status())) continue;       // blocked bookings are not posted anywhere
            long expected = "POSTED".equals(c.status()) ? c.amount() : 0, found = costing.actualBySource(c.number());
            checked++; ps += expected; co += found;
            if (expected != found) diffs.add(Data.mapOf("booking", c.number(), "status", c.status(), "psAmount", expected, "controllingAmount", found, "difference", found - expected));
        }
        return Data.mapOf("project", project, "costCentre", Data.str(prj.data(), "costCentre"), "bookingsChecked", checked, "psTotal", ps, "controllingTotal", co, "difference", co - ps, "reconciled", diffs.isEmpty(), "differences", diffs);
    }

    /** Budget and actual of every project of a company grouped by the cost centre that collects its cost, with the share of each project; the cost-centre level of the budget-against-actual view. */
    public Map<String, Object> costCentreView(String company) {
        Map<String, List<Object>> byCc = new java.util.TreeMap<>();
        Map<String, long[]> tot = new java.util.TreeMap<>();
        for (Doc p : store().list(RecordStore.Query.of(PsDocTypes.PROJECT).company(company).limit(5000))) {
            if ("CANCELLED".equals(p.status())) continue;
            String cc = Data.str(p.data(), "costCentre");
            long budget = Data.lines(p.data()).stream().filter(l -> Data.bool(l, "leaf")).mapToLong(l -> l.get("budget") == null ? 0 : Data.lng(l, "budget")).sum(), actual = actualOf(p.number(), null);
            long[] t = tot.computeIfAbsent(cc, k -> new long[2]); t[0] += budget; t[1] += actual;
            byCc.computeIfAbsent(cc, k -> new ArrayList<>()).add(Data.mapOf("project", p.number(), "name", Data.str(p.data(), "name"), "status", p.status(), "budget", budget, "actual", actual, "remaining", budget - actual));
        }
        List<Object> rows = new ArrayList<>();
        byCc.forEach((cc, ps) -> { long[] t = tot.get(cc); rows.add(Data.mapOf("costCentre", cc, "budget", t[0], "actual", t[1], "remaining", t[0] - t[1], "percent", t[0] == 0 ? 0.0 : Math.round(t[1] * 1000.0 / t[0]) / 10.0, "projects", ps)); });
        return Data.mapOf("company", company, "rows", rows, "totalBudget", tot.values().stream().mapToLong(t -> t[0]).sum(), "totalActual", tot.values().stream().mapToLong(t -> t[1]).sum());
    }

    /**
     * The activity level of the portfolio -> project -> WBS -> activity drill-down (WP-14): for a WBS element (and every element below it) the activities of the project's networks
     * that are charged to it and the cost bookings on it. Read only; a parent element gathers its children.
     */
    public Map<String, Object> wbsActivities(String project, String wbs) {
        Doc prj = store().find(PsDocTypes.PROJECT, project).orElseThrow(() -> new PlatformException.NotFound("Project " + project + " does not exist."));
        List<Map<String, Object>> elements = Data.lines(prj.data());
        Map<String, Object> el = elements.stream().filter(l -> wbs.equals(Data.str(l, "wbs"))).findFirst().orElseThrow(() -> new PlatformException.NotFound("WBS element " + wbs + " is not in project " + project + "."));
        java.util.Set<String> scope = new java.util.LinkedHashSet<>();
        scope.add(wbs);
        boolean grew = true;
        while (grew) { grew = false; for (Map<String, Object> l : elements) if (scope.contains(Data.str(l, "parent")) && scope.add(Data.str(l, "wbs"))) grew = true; }
        List<Object> activities = new ArrayList<>();
        for (Doc n : store().list(RecordStore.Query.of(PsDocTypes.NETWORK).data("project", project).limit(1000)))
            for (Map<String, Object> a : Data.lines(n.data())) if (scope.contains(Data.str(a, "wbs")))
                activities.add(Data.mapOf("network", n.number(), "id", Data.str(a, "id"), "name", Data.str(a, "name"), "wbs", Data.str(a, "wbs"), "duration", a.get("duration"), "cost", a.get("cost") == null ? 0 : Data.lng(a, "cost"), "resource", Data.str(a, "resource")));
        List<Object> bookings = new ArrayList<>();
        long total = 0;
        for (Doc c : store().list(RecordStore.Query.of(PsDocTypes.COST).data("project", project).status("POSTED").limit(50000))) {
            if (!scope.contains(Data.str(c.data(), "wbs"))) continue;
            bookings.add(Data.mapOf("booking", c.number(), "date", c.docDate() == null ? null : c.docDate().toString(), "wbs", Data.str(c.data(), "wbs"), "costElement", Data.str(c.data(), "costElement"), "amount", c.amount(), "source", Data.str(c.data(), "source")));
            total += c.amount();
        }
        return Data.mapOf("project", project, "wbs", wbs, "name", Data.str(el, "name"), "includes", new ArrayList<>(scope), "activities", activities, "bookings", bookings, "bookedTotal", total, "currency", prj.currency());
    }
}
