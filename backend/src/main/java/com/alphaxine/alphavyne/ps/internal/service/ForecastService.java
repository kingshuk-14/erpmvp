package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.ps.api.PsB1;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Forecast to complete (PS-059). A project forecast document holds, per leaf WBS element, the cost still to be incurred (estimate to complete, optionally phased by period) and, for the project, the revenue still
 * to be earned. The report puts them next to budget and actual: estimate at completion = actual + estimate to complete; an element without a forecast line falls back to its remaining budget and is marked COMPUTED,
 * never silently treated as zero. Forecast revenue is the manual forecast (billed to date plus the forecast still to earn) or else the value of the active billing plan; the forecast margin is revenue less estimate at
 * completion. Only one forecast per project is ACTIVE; activating one supersedes the previous. Money is exact minor units.
 */
@Service
public class ForecastService {
    private final RecordStores stores;

    public ForecastService(RecordStores stores) { this.stores = stores; }

    private RecordStore store() { return stores.of("ps"); }

    public Doc beforeSave(Doc d) {
        Doc prj = store().find(PsDocTypes.PROJECT, Data.str(d.data(), "project")).orElseThrow(() -> new PlatformException.Invalid("Project " + Data.str(d.data(), "project") + " does not exist."));
        Set<String> leaves = new HashSet<>();
        for (Map<String, Object> l : Data.lines(prj.data())) if (Data.bool(l, "leaf")) leaves.add(Data.str(l, "wbs"));
        List<String> errors = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        List<Map<String, Object>> lines = Data.lines(d.data());
        if (lines.isEmpty()) errors.add("Enter at least one forecast line.");
        for (int i = 0; i < lines.size(); i++) {
            Map<String, Object> l = lines.get(i);
            String kind = Data.str(l, "kind"), w = Data.str(l, "wbs"), p = Data.str(l, "period");
            if ("COST".equals(kind)) {
                if (w == null) errors.add("Line " + (i + 1) + ": a cost line needs a WBS element.");
                else if (!leaves.contains(w)) errors.add("Line " + (i + 1) + ": WBS element " + w + " is not a leaf of project " + prj.number() + ".");
            } else if ("REVENUE".equals(kind) && w != null) errors.add("Line " + (i + 1) + ": revenue is forecast for the whole project; leave the WBS element blank.");
            if (p != null && !p.matches("\\d{4}-(0[1-9]|1[0-2])")) errors.add("Line " + (i + 1) + ": the period looks like 2026-11.");
            if (Data.lng(l, "amount") < 0) errors.add("Line " + (i + 1) + ": the amount must not be negative.");
            if (!seen.add(kind + "|" + w + "|" + p)) errors.add("Line " + (i + 1) + " repeats an earlier line (same kind, element and period).");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    public Doc onActivate(Doc d) {
        for (Doc o : store().list(RecordStore.Query.of(PsB1.FORECAST).data("project", Data.str(d.data(), "project")).status("ACTIVE").limit(100)))
            if (!o.number().equals(d.number())) store().update(o.withStatus("SUPERSEDED").put("supersededBy", d.number()));
        return d;
    }

    private long actual(String project, String wbs) {
        long s = 0;
        for (Doc c : store().list(RecordStore.Query.of(PsDocTypes.COST).data("project", project).limit(100000)))
            if ("POSTED".equals(c.status()) && wbs.equals(Data.str(c.data(), "wbs"))) s += c.amount();
        return s;
    }

    public Map<String, Object> report(String project) {
        Doc prj = store().find(PsDocTypes.PROJECT, project).orElseThrow(() -> new PlatformException.NotFound("Project " + project + " does not exist."));
        Doc fc = store().list(RecordStore.Query.of(PsB1.FORECAST).data("project", project).status("ACTIVE").limit(10)).stream().findFirst().orElse(null);
        Map<String, Long> etcByWbs = new LinkedHashMap<>();
        Map<String, Long> costByPeriod = new TreeMap<>(), revByPeriod = new TreeMap<>();
        long revenueToEarn = 0; boolean hasRevenue = false;
        if (fc != null) for (Map<String, Object> l : Data.lines(fc.data())) {
            long a = Data.lng(l, "amount"); String per = Data.str(l, "period") == null ? "(not phased)" : Data.str(l, "period");
            if ("COST".equals(Data.str(l, "kind"))) { etcByWbs.merge(Data.str(l, "wbs"), a, Long::sum); costByPeriod.merge(per, a, Long::sum); }
            else { revenueToEarn += a; hasRevenue = true; revByPeriod.merge(per, a, Long::sum); }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        long tb = 0, ta = 0, te = 0, tf = 0; long computed = 0;
        for (Map<String, Object> l : Data.lines(prj.data())) {
            if (!Data.bool(l, "leaf")) continue;
            String w = Data.str(l, "wbs");
            long budget = l.get("budget") == null ? 0 : Data.lng(l, "budget"), act = actual(project, w);
            boolean manual = etcByWbs.containsKey(w);
            long etc = manual ? etcByWbs.get(w) : Math.max(0, budget - act), eac = act + etc;
            if (!manual) computed++;
            tb += budget; ta += act; te += etc; tf += eac;
            rows.add(Data.mapOf("wbs", w, "name", Data.str(l, "name"), "budget", budget, "actual", act, "etc", etc, "eac", eac, "variance", budget - eac, "source", manual ? "FORECAST" : "COMPUTED"));
        }
        long billed = 0, contract = 0;
        for (Doc bp : store().list(RecordStore.Query.of(PsDocTypes.BILLPLAN).data("project", project).status("ACTIVE").limit(10))) {
            contract += Data.lng(bp.data(), "contractValue");
            Object inv = bp.data().get("invoices");
            if (inv instanceof List<?> li) for (Object o : li) if (o instanceof Map<?, ?> m && "POSTED".equals(m.get("status")) && m.get("net") instanceof Number n) billed += n.longValue();
        }
        String revSource = hasRevenue ? "FORECAST" : contract > 0 ? "BILLING_PLAN" : "NONE";
        long revenue = hasRevenue ? billed + revenueToEarn : contract;
        Long margin = "NONE".equals(revSource) ? null : revenue - tf;
        Map<String, Object> total = Data.mapOf("budget", tb, "actual", ta, "etc", te, "eac", tf, "variance", tb - tf, "revenue", "NONE".equals(revSource) ? null : revenue, "revenueSource", revSource, "billedToDate", billed,
                "margin", margin, "marginBp", margin == null || revenue == 0 ? null : margin * 10000 / revenue);
        return Data.mapOf("project", project, "currency", prj.currency(), "forecast", fc == null ? null : fc.number(), "forecastAsOf", fc == null ? null : Data.str(fc.data(), "asOf"), "rows", rows, "total", total,
                "costByPeriod", costByPeriod, "revenueByPeriod", revByPeriod, "computedElements", computed,
                "note", "Elements marked COMPUTED have no forecast line and show the remaining budget as estimate to complete; enter a forecast to replace it. Revenue source NONE: no forecast revenue and no active billing plan.");
    }
}
