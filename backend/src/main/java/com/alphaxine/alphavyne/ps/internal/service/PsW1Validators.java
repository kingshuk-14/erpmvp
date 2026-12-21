package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW1;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Checks of the gap wave 1 Project System records. Registered as components. */
public final class PsW1Validators {
    private PsW1Validators() {}

    @org.springframework.stereotype.Component
    public static class BudgetYearValidator implements RefValidator {
        private final RecordStores stores;
        private final ConfigApi config;

        public BudgetYearValidator(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsW1.BUDGET_YEAR; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String project = Data.str(cx.data(), "project"), wbs = Data.str(cx.data(), "wbs");
            long year = Data.lng(cx.data(), "fiscalYear"), amount = Data.lng(cx.data(), "amount");
            if (year < 2000 || year > 2200) e.add("The fiscal year must be four digits, for example 2026.");
            if (amount <= 0) e.add("The budget of a year must be greater than zero.");
            RecordStore ps = stores.of("ps");
            Doc prj = project == null ? null : ps.find(PsDocTypes.PROJECT, project).orElse(null);
            if (prj == null) { e.add("Project " + project + " does not exist."); return e; }
            Map<String, Object> el = Data.lines(prj.data()).stream().filter(l -> wbs != null && wbs.equals(Data.str(l, "wbs"))).findFirst().orElse(null);
            if (el == null || !Data.bool(el, "leaf")) { e.add("WBS element " + wbs + " is not a leaf element of project " + project + "."); return e; }
            if (!config.bool(PsW1.CFG_BUDGET_YEARS, null)) return e;
            long others = 0;
            for (Doc o : ps.list(RecordStore.Query.of("ref." + PsW1.BUDGET_YEAR).status("ACTIVE").limit(20000))) {
                if (o.number().equals(cx.code()) || !project.equals(Data.str(o.data(), "project")) || !wbs.equals(Data.str(o.data(), "wbs"))) continue;
                if (Data.lng(o.data(), "fiscalYear") == year && cx.active()) e.add("Fiscal year " + year + " of element " + wbs + " already has a budget (" + o.number() + ").");
                others += Data.lng(o.data(), "amount");
            }
            long budget = el.get("budget") == null ? 0 : Data.lng(el, "budget");
            if (cx.active() && others + amount > budget) e.add("The years of element " + wbs + " would add up to " + (others + amount) + ", above its budget of " + budget + " (minor units).");
            return e;
        }
    }
}
