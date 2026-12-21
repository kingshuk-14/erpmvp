package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.ps.api.PsA1Types;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.config.PsA1Config;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Cost and revenue planning (PS-012, SAP CJ40/CJ9ECP/CJR2): a plan document holds time-phased plan lines by WBS element, cost element and period, with unit costing (quantity times unit cost). A
 * proposal-stage ESTIMATE needs no WBS element. Activating a plan supersedes the previous active plan of the same purpose; the active PLAN is the baseline for plan-against-actual reports and, with
 * {@code ps.plan.evm_planned_value}, for earned value planned value.
 */
@Service
public class PlanService {
    static final Pattern PERIOD = Pattern.compile("\\d{4}-(0[1-9]|1[0-2])");
    private final RecordStores stores;
    private final ConfigApi config;

    public PlanService(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

    private RecordStore store() { return stores.of("ps"); }

    public Doc beforeSave(Doc d) {
        Doc prj = store().find(PsDocTypes.PROJECT, Data.str(d.data(), "project")).orElseThrow(() -> new PlatformException.Invalid("Project " + Data.str(d.data(), "project") + " does not exist."));
        boolean plan = "PLAN".equals(Data.str(d.data(), "purpose"));
        List<String> errors = new ArrayList<>();
        if (List.of("CLOSED", "CANCELLED", "ARCHIVED").contains(prj.status())) errors.add("Project " + prj.number() + " is " + prj.status() + ".");
        Map<String, Map<String, Object>> el = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(prj.data())) el.put(Data.str(l, "wbs"), l);
        boolean strict = config.bool(PsA1Config.COST_ELEMENT_STRICT, null);
        long cost = 0, revenue = 0;
        List<Map<String, Object>> lines = new ArrayList<>();
        int i = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            i++;
            String w = Data.str(l, "wbs");
            if (w == null && plan) errors.add("Line " + i + ": a plan line needs a WBS element (only an estimate may leave it out).");
            if (w != null) {
                Map<String, Object> e = el.get(w);
                if (e == null || !Data.bool(e, "leaf")) errors.add("Line " + i + ": WBS element " + w + " is not a leaf element of project " + prj.number() + ".");
                else if (Boolean.FALSE.equals(e.get("planningElement"))) errors.add("Line " + i + ": WBS element " + w + " is not a planning element.");
            }
            if (!PERIOD.matcher(Data.str(l, "period")).matches()) errors.add("Line " + i + ": the period looks like 2026-11.");
            boolean costLine = "COST".equals(Data.str(l, "kind"));
            if (costLine && Data.str(l, "costElement") == null) errors.add("Line " + i + ": a cost line needs a cost element.");
            if (costLine && strict && Data.str(l, "costElement") != null && store().find("ref." + PsA1Types.COST_ELEMENT, Data.str(l, "costElement").toUpperCase(java.util.Locale.ROOT)).filter(x -> "ACTIVE".equals(x.status())).isEmpty())
                errors.add("Line " + i + ": cost element " + Data.str(l, "costElement") + " is not an active project cost element.");
            long amount;
            if (l.get("amount") != null) amount = Data.lng(l, "amount");
            else if (l.get("qty") != null && l.get("unitCost") != null) amount = Qty.value(Qty.milli(l, "qty"), Data.lng(l, "unitCost"));
            else { errors.add("Line " + i + ": give an amount, or a quantity and a unit cost."); amount = 0; }
            l.put("amount", amount);
            if (costLine) cost += amount; else revenue += amount;
            lines.add(l);
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", lines); m.put("totalCost", cost); m.put("totalRevenue", revenue);
        return d.withData(m).withCurrency(prj.currency());
    }

    /** Activation: the previous active plan of the same purpose becomes SUPERSEDED. */
    public Doc activate(Doc d) {
        for (Doc o : store().list(RecordStore.Query.of(PsA1Types.PLAN).data("project", Data.str(d.data(), "project")).status("ACTIVE").limit(1000)))
            if (Data.str(o.data(), "purpose").equals(Data.str(d.data(), "purpose")) && !o.number().equals(d.number())) {
                Doc lock = store().findForUpdate(PsA1Types.PLAN, o.number()).orElseThrow();
                store().update(lock.withStatus("SUPERSEDED").put("supersededBy", d.number()));
            }
        return d;
    }

    /** The active plan of the purpose, or null. */
    public Doc active(String project, String purpose) {
        for (Doc o : store().list(RecordStore.Query.of(PsA1Types.PLAN).data("project", project).status("ACTIVE").limit(1000))) if (purpose.equals(Data.str(o.data(), "purpose"))) return o;
        return null;
    }
}
