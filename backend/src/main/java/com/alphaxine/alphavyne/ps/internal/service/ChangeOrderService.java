package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import org.springframework.stereotype.Service;

/**
 * Change orders / variations (PS-007). A change order lists budget changes per leaf WBS element, new planned finish dates, a new project end date and a contract-value increase. Approval (the
 * approval chain is configured like any document's) re-baselines the project: element budgets and dates change, the total budget is recomputed, the previous baseline is kept in the project's
 * baseline history, and a contract increase is appended to the billing plan as a variation milestone. Nothing already booked can be cut: a budget cannot go below the actual cost on its element.
 */
@Service
public class ChangeOrderService {
    private final RecordStores stores;
    private final Clock clock;
    private final NetworkService networks;

    public ChangeOrderService(RecordStores stores, Clock clock, NetworkService networks) { this.stores = stores; this.clock = clock; this.networks = networks; }

    private RecordStore store() { return stores.of("ps"); }

    private long actual(String project, String wbs) {
        long sum = 0;
        for (Doc c : store().list(RecordStore.Query.of(PsDocTypes.COST).data("project", project).limit(100000))) if ("POSTED".equals(c.status()) && wbs.equals(Data.str(c.data(), "wbs"))) sum += c.amount();
        return sum;
    }

    private Doc activePlan(String project) {
        for (Doc o : store().list(RecordStore.Query.of(PsDocTypes.BILLPLAN).data("project", project).limit(100))) if ("ACTIVE".equals(o.status()) || "DRAFT".equals(o.status())) return o;
        return null;
    }

    private void validate(Doc d, Doc prj) {
        List<String> errors = new ArrayList<>();
        if (!"ACTIVE".equals(prj.status())) errors.add("Project " + prj.number() + " is " + prj.status() + "; change orders re-baseline a released project.");
        Map<String, Map<String, Object>> el = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(prj.data())) el.put(Data.str(l, "wbs"), l);
        Set<String> seen = new HashSet<>();
        List<Map<String, Object>> lines = Data.lines(d.data());
        long delta = d.data().get("contractDelta") == null ? 0 : Data.lng(d.data(), "contractDelta");
        if (lines.isEmpty() && delta == 0 && Data.str(d.data(), "newEndDate") == null) errors.add("The change order changes nothing.");
        for (Map<String, Object> l : lines) {
            String w = Data.str(l, "wbs");
            Map<String, Object> e = el.get(w);
            if (Data.str(l, "addName") != null) {
                // a NEW element: it must not exist, its parent must exist, and the parent must not already carry budget or cost (it would stop being a leaf)
                if (e != null) { errors.add("WBS element " + w + " already exists; leave the new-element name empty to change it."); continue; }
                String par = Data.str(l, "addParent");
                if (par != null) {
                    Map<String, Object> pe = el.get(par);
                    if (pe == null) errors.add("New WBS element " + w + ": parent " + par + " is not in project " + prj.number() + ".");
                    else if (Data.bool(pe, "leaf") && ((pe.get("budget") == null ? 0 : Data.lng(pe, "budget")) != 0 || actual(prj.number(), par) != 0)) errors.add("New WBS element " + w + ": parent " + par + " carries budget or cost; it cannot become a summary element.");
                }
                if (!seen.add(w)) errors.add("WBS element " + w + " is listed twice.");
                if (l.get("budgetDelta") != null && Data.lng(l, "budgetDelta") < 0) errors.add("New WBS element " + w + ": the budget cannot be negative.");
                continue;
            }
            if (e == null || !Data.bool(e, "leaf")) { errors.add("WBS element " + w + " is not a leaf of project " + prj.number() + "."); continue; }
            if (!seen.add(w)) errors.add("WBS element " + w + " is listed twice.");
            long bd = l.get("budgetDelta") == null ? 0 : Data.lng(l, "budgetDelta"), nb = (e.get("budget") == null ? 0 : Data.lng(e, "budget")) + bd;
            if (bd == 0 && Data.str(l, "newFinish") == null) errors.add("WBS element " + w + ": nothing changes.");
            if (nb < actual(prj.number(), w)) errors.add("WBS element " + w + ": the new budget " + nb + " is below the cost already booked " + actual(prj.number(), w) + ".");
            String fin = Data.str(l, "newFinish"), start = Data.str(e, "start") == null ? Data.str(prj.data(), "startDate") : Data.str(e, "start");
            if (fin != null && LocalDate.parse(fin).isBefore(LocalDate.parse(start))) errors.add("WBS element " + w + ": the new finish is before its start " + start + ".");
        }
        if (Data.str(d.data(), "newEndDate") != null && LocalDate.parse(Data.str(d.data(), "newEndDate")).isBefore(LocalDate.parse(Data.str(prj.data(), "startDate")))) errors.add("The new end date is before the project start.");
        if (delta < 0) errors.add("A contract reduction is not supported yet: credit the customer through Sales and adjust the plan manually.");
        if (delta > 0 && activePlan(prj.number()) == null) errors.add("A contract increase needs a billing plan on the project.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
    }

    public Doc beforeSave(Doc d) {
        Doc prj = store().find(PsDocTypes.PROJECT, Data.str(d.data(), "project")).orElseThrow(() -> new PlatformException.Invalid("Project not found."));
        validate(d, prj);
        long totalDelta = Data.lines(d.data()).stream().mapToLong(l -> l.get("budgetDelta") == null ? 0 : Data.lng(l, "budgetDelta")).sum();
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("budgetImpact", totalDelta); m.put("budgetBefore", Data.lng(prj.data(), "totalBudget"));
        return d.withData(m);
    }

    @SuppressWarnings("unchecked")
    public Doc onTransition(Doc d, String action, Map<String, Object> p, String by) {
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        if ("reject".equals(action)) { m.put("rejectReason", Data.str(p, "reason")); m.put("rejectedBy", by); return d.withData(m); }
        Doc prj = store().findForUpdate(PsDocTypes.PROJECT, Data.str(d.data(), "project")).orElseThrow();
        validate(d, prj);   // the project may have moved on since the order was written
        Map<String, Object> pm = new LinkedHashMap<>(prj.data());
        List<Map<String, Object>> baselines = pm.get("baselines") instanceof List<?> l ? new ArrayList<>((List<Map<String, Object>>) (List<?>) l) : new ArrayList<>();
        if (baselines.isEmpty()) baselines.add(Data.mapOf("version", 0L, "changeOrder", null, "on", Data.str(prj.data(), "startDate"), "totalBudget", Data.lng(prj.data(), "totalBudget"), "endDate", Data.str(prj.data(), "endDate")));
        List<Map<String, Object>> lines = Data.lines(prj.data());
        List<String> added = new ArrayList<>();
        for (Map<String, Object> c : Data.lines(d.data())) if (Data.str(c, "addName") != null) {
            Map<String, Object> ne = new LinkedHashMap<>();
            ne.put("wbs", Data.str(c, "wbs")); ne.put("name", Data.str(c, "addName")); if (Data.str(c, "addParent") != null) ne.put("parent", Data.str(c, "addParent"));
            ne.put("budget", c.get("budgetDelta") == null ? 0L : Data.lng(c, "budgetDelta")); ne.put("leaf", true);
            if (Data.str(c, "newFinish") != null) ne.put("finish", Data.str(c, "newFinish"));
            for (Map<String, Object> e : lines) if (Data.str(c, "addParent") != null && Data.str(c, "addParent").equals(Data.str(e, "wbs"))) { e.put("leaf", false); e.remove("budget"); }
            lines.add(ne); added.add(Data.str(c, "wbs"));
        }
        for (Map<String, Object> c : Data.lines(d.data()))
            for (Map<String, Object> e : lines) if (!added.contains(Data.str(c, "wbs")) && Data.str(c, "wbs").equals(Data.str(e, "wbs"))) {
                if (c.get("budgetDelta") != null) e.put("budget", (e.get("budget") == null ? 0 : Data.lng(e, "budget")) + Data.lng(c, "budgetDelta"));
                if (Data.str(c, "newFinish") != null) e.put("finish", Data.str(c, "newFinish"));
            }
        long total = lines.stream().filter(l -> Data.bool(l, "leaf")).mapToLong(l -> l.get("budget") == null ? 0 : Data.lng(l, "budget")).sum();
        pm.put("lines", lines); pm.put("totalBudget", total);
        if (Data.str(d.data(), "newEndDate") != null) pm.put("endDate", Data.str(d.data(), "newEndDate"));
        m.put("addedElements", added);
        List<String> rebased = rebaseNetworks(d, prj.number());
        m.put("rebasedNetworks", rebased);
        long version = baselines.size();
        baselines.add(Data.mapOf("version", version, "changeOrder", d.number(), "on", LocalDate.now(clock).toString(), "totalBudget", total, "endDate", String.valueOf(pm.get("endDate"))));
        pm.put("baselines", baselines);
        store().update(prj.withData(pm));
        long delta = d.data().get("contractDelta") == null ? 0 : Data.lng(d.data(), "contractDelta");
        if (delta > 0) {
            Doc plan = store().findForUpdate(PsDocTypes.BILLPLAN, activePlan(prj.number()).number()).orElseThrow();
            Map<String, Object> qm = new LinkedHashMap<>(plan.data());
            List<Map<String, Object>> pl = Data.lines(plan.data());
            long next = pl.stream().mapToLong(l -> Data.lng(l, "lineNo")).max().orElse(0) + 1;
            pl.add(Data.mapOf("lineNo", next, "name", "Variation " + d.number() + ": " + Data.str(d.data(), "title"), "amount", delta, "gross", delta, "kind", "VARIATION", "changeOrder", d.number()));
            qm.put("lines", pl); qm.put("contractValue", Data.lng(plan.data(), "contractValue") + delta);
            store().update(plan.withData(qm));
            m.put("billingPlanLine", next);
        }
        m.put("approvedBy", by); m.put("baselineVersion", version); m.put("budgetAfter", total);
        return d.withData(m);
    }

    /**
     * Schedule re-baselining: for each active activity network of the project the schedule as it stood before the change is recorded as a baseline (activity, early start and finish, project
     * finish), the new planned finish of a WBS element becomes the deadline of the activities on it (so a schedule that cannot meet it shows negative float), and a new project end date
     * becomes the network's target date. The activities themselves are rescheduled by the network engine from these constraints the next time the schedule is read.
     */
    @SuppressWarnings("unchecked")
    private List<String> rebaseNetworks(Doc co, String project) {
        List<String> done = new ArrayList<>();
        Map<String, String> finishOf = new LinkedHashMap<>();
        for (Map<String, Object> c : Data.lines(co.data())) if (Data.str(c, "newFinish") != null) finishOf.put(Data.str(c, "wbs"), Data.str(c, "newFinish"));
        String newEnd = Data.str(co.data(), "newEndDate");
        if (finishOf.isEmpty() && newEnd == null) return done;
        for (Doc n : store().list(RecordStore.Query.of(PsDocTypes.NETWORK).data("project", project).limit(1000))) {
            if (!"ACTIVE".equals(n.status())) continue;
            Map<String, Object> sch = networks.schedule(n.number());
            Map<String, Object> m = new LinkedHashMap<>(n.data());
            List<Map<String, Object>> bl = m.get("scheduleBaselines") instanceof List<?> l ? new ArrayList<>((List<Map<String, Object>>) (List<?>) l) : new ArrayList<>();
            List<Map<String, Object>> snap = new ArrayList<>();
            for (Map<String, Object> r : (List<Map<String, Object>>) sch.get("rows")) snap.add(Data.mapOf("id", r.get("id"), "start", r.get("earlyStart"), "finish", r.get("earlyFinish")));
            bl.add(Data.mapOf("changeOrder", co.number(), "on", LocalDate.now(clock).toString(), "finish", sch.get("finish"), "activities", snap));
            m.put("scheduleBaselines", bl);
            List<Map<String, Object>> lines = Data.lines(n.data());
            for (Map<String, Object> l : lines) if (Data.str(l, "wbs") != null && finishOf.containsKey(Data.str(l, "wbs"))) l.put("deadline", finishOf.get(Data.str(l, "wbs")));
            m.put("lines", lines);
            if (newEnd != null) m.put("targetDate", newEnd);
            store().update(n.withData(m));
            done.add(n.number());
        }
        return done;
    }
}
