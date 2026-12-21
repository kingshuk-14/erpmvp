package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsA1Types;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Budget documents (PS-013, SAP CJ30/CJ31/CJ32/CJ37): the original budget, supplements, returns, transfers between elements and the release of budget for spending. A document is approved like any other
 * (the workflow chain configured for it) and then applied to the project's element budgets; every change is kept in the project's budget history. Nothing already booked can be cut: a return or transfer
 * cannot take an element below its actual cost, and a release cannot exceed the budget.
 */
@Service
public class BudgetService {
    private final RecordStores stores;
    private final Clock clock;

    public BudgetService(RecordStores stores, Clock clock) { this.stores = stores; this.clock = clock; }

    private RecordStore store() { return stores.of("ps"); }

    private Doc project(String number) { return store().find(PsDocTypes.PROJECT, number).orElseThrow(() -> new PlatformException.Invalid("Project " + number + " does not exist.")); }

    public Doc beforeSave(Doc d) {
        Doc prj = project(Data.str(d.data(), "project"));
        List<String> errors = new ArrayList<>();
        if (!List.of("PLANNED", "ACTIVE").contains(prj.status())) errors.add("Project " + prj.number() + " is " + prj.status() + "; budget documents apply to a planned or released project.");
        String kind = Data.str(d.data(), "budgetKind");
        Map<String, Map<String, Object>> el = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(prj.data())) el.put(Data.str(l, "wbs"), l);
        int i = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            i++;
            String w = Data.str(l, "wbs"), to = Data.str(l, "toWbs");
            if (!el.containsKey(w) || !Data.bool(el.get(w), "leaf")) errors.add("Line " + i + ": WBS element " + w + " is not a leaf element of project " + prj.number() + ".");
            if (Data.lng(l, "amount") <= 0) errors.add("Line " + i + ": the amount must be greater than zero.");
            if ("TRANSFER".equals(kind)) {
                if (to == null) errors.add("Line " + i + ": a transfer needs the element the budget moves to.");
                else if (to.equals(w)) errors.add("Line " + i + ": a transfer needs two different elements.");
                else if (!el.containsKey(to) || !Data.bool(el.get(to), "leaf")) errors.add("Line " + i + ": WBS element " + to + " is not a leaf element of project " + prj.number() + ".");
            } else if (to != null) errors.add("Line " + i + ": only a transfer names a target element.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.withCurrency(prj.currency());
    }

    private long actual(String project, String wbs) {
        long sum = 0;
        for (Doc c : store().list(RecordStore.Query.of(PsDocTypes.COST).data("project", project).limit(100000))) if ("POSTED".equals(c.status()) && wbs.equals(Data.str(c.data(), "wbs"))) sum += c.amount();
        return sum;
    }

    private static long budget(Map<String, Object> l) { return l.get("budget") == null ? 0 : Data.lng(l, "budget"); }

    /** Applies the document to the project (inside the action's transaction). */
    public Doc apply(Doc d, Principal by) {
        String project = Data.str(d.data(), "project");
        Doc prj = store().findForUpdate(PsDocTypes.PROJECT, project).orElseThrow(() -> new PlatformException.Invalid("Project " + project + " does not exist."));
        if (!List.of("PLANNED", "ACTIVE").contains(prj.status())) throw new PlatformException.Conflict("Project " + project + " is " + prj.status() + ".");
        String kind = Data.str(d.data(), "budgetKind");
        List<Map<String, Object>> lines = Data.lines(prj.data());
        Map<String, Map<String, Object>> el = new LinkedHashMap<>();
        for (Map<String, Object> l : lines) el.put(Data.str(l, "wbs"), l);
        List<String> errors = new ArrayList<>();
        List<Object> applied = new ArrayList<>();
        for (Map<String, Object> bl : Data.lines(d.data())) {
            String w = Data.str(bl, "wbs");
            long amt = Data.lng(bl, "amount");
            Map<String, Object> e = el.get(w);
            if (e == null) { errors.add("WBS element " + w + " is not in the project any more."); continue; }
            long before = budget(e);
            switch (kind) {
                case "ORIGINAL" -> { if (before > 0) errors.add("WBS element " + w + " already has a budget of " + before + "; use a supplement."); else e.put("budget", amt); }
                case "SUPPLEMENT" -> e.put("budget", before + amt);
                case "RETURN", "TRANSFER" -> {
                    long act = actual(project, w);
                    if (before - amt < act) errors.add("WBS element " + w + ": budget " + before + " less " + amt + " would fall below the cost already booked (" + act + ").");
                    else e.put("budget", before - amt);
                    if ("TRANSFER".equals(kind)) { Map<String, Object> t = el.get(Data.str(bl, "toWbs")); if (t == null) errors.add("Target element " + Data.str(bl, "toWbs") + " is not in the project."); else t.put("budget", budget(t) + amt); }
                }
                case "RELEASE" -> {
                    long rel = (e.get("released") == null ? 0 : Data.lng(e, "released")) + amt;
                    if (rel > before) errors.add("WBS element " + w + ": releasing " + rel + " in total exceeds the budget " + before + ".");
                    else e.put("released", rel);
                }
                default -> errors.add("Unknown budget kind " + kind + ".");
            }
            applied.add(Data.mapOf("wbs", w, "toWbs", Data.str(bl, "toWbs") == null ? "" : Data.str(bl, "toWbs"), "amount", amt, "budgetBefore", before, "budgetAfter", budget(e)));
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(prj.data());
        m.put("lines", lines);
        m.put("totalBudget", lines.stream().filter(l -> Data.bool(l, "leaf")).mapToLong(BudgetService::budget).sum());
        List<Object> hist = prj.data().get("budgetHistory") instanceof List<?> h ? new ArrayList<>((List<Object>) (List<?>) h) : new ArrayList<>();
        hist.add(Data.mapOf("document", d.number(), "kind", kind, "on", LocalDate.now(clock).toString(), "by", by.username(), "reason", Data.str(d.data(), "reason"), "lines", applied, "totalBudgetAfter", Data.lng(m, "totalBudget")));
        m.put("budgetHistory", hist);
        if (!store().update(prj.withData(m))) throw new PlatformException.Conflict("The project was changed by someone else; retry.");
        return d.put("appliedBy", by.username()).put("applied", applied);
    }
}
