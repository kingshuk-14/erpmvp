package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoA1;
import com.alphaxine.alphavyne.co.api.CoW1;
import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Scheduled period-end runs (CO-080, the part CO-080 of wave B2 left out): the allocation sequences and the costing runs. Opt-in twice, like the allocation job: the job name co-period-runs in alphavyne.jobs.names
 * and co.jobs.period_runs_enabled for the company code. For every active CO_SCHEDULED_RUN whose day of the month has come:
 * SEQUENCE: the cycles of the sequence in order; each gets an allocation run for the previous month unless one exists (any status but REVERSED); the pass stops at the first cycle that is not active or whose run does
 * not reach EXECUTED (approval routing, an error), so a later cycle never runs before an earlier one. COSTING: one costing run of the plant, costing date the last day of the previous month, release NO: the job
 * never releases estimates. A second pass of the same month creates nothing. Activity-based costing runs are not scheduled (they need driver quantities typed in for the period).
 */
@Component
public class CoW1Jobs implements ScheduledJob {
    static final Principal SYSTEM = new Principal("system", "system", "Scheduler (period-end runs)", Set.of("co.allocrun.create", "co.allocrun.read", "co.allocrun.execute", "co.costrun.create", "co.costrun.read", "co.costrun.execute"),
            Map.of(Principal.SCOPE_COMPANY_CODE, Set.of(Principal.ALL), Principal.SCOPE_PLANT, Set.of(Principal.ALL)));
    private final RecordStores stores;
    private final ConfigApi config;
    private final DocEngine engine;
    private final Clock clock;
    private final OrgDirectory org;

    public CoW1Jobs(RecordStores stores, ConfigApi config, DocEngine engine, Clock clock, OrgDirectory org) { this.org = org; this.stores = stores; this.config = config; this.engine = engine; this.clock = clock; }

    @Override public String name() { return "co-period-runs"; }

    @Override public Duration interval() { return Duration.ofHours(24); }

    @Override public void run() { runOnce(LocalDate.now(clock)); }

    /** One pass; returns one line per run created or skipped, for the log and the tests. */
    public List<String> runOnce(LocalDate today) {
        List<String> done = new ArrayList<>();
        YearMonth period = YearMonth.from(today).minusMonths(1);
        RecordStore co = stores.of("co");
        for (Doc s : co.list(RecordStore.Query.of("ref." + CoW1.SCHEDULED_RUN).status("ACTIVE").limit(1000))) {
            String company = Data.str(s.data(), "companyCode"), kind = Data.str(s.data(), "runKind"), target = Data.str(s.data(), "target");
            if (company == null || kind == null || target == null || !config.bool(CoW1.CFG_JOB_PERIOD_RUNS, company)) continue;
            if (today.getDayOfMonth() < Data.lng(s.data(), "dayOfMonth")) continue;
            try {
                if ("SEQUENCE".equals(kind)) sequence(co, company, target, period, done); else if ("COSTING".equals(kind)) costing(co, company, target, period, done);
            } catch (RuntimeException e) { done.add(s.number() + " " + period + ": FAILED " + e.getMessage()); }
        }
        return done;
    }

    private void sequence(RecordStore co, String company, String code, YearMonth period, List<String> done) {
        Doc seq = co.find("ref." + CoA1.ALLOC_SEQUENCE, code.trim().toUpperCase()).filter(d -> "ACTIVE".equals(d.status())).orElse(null);
        if (seq == null) { done.add(company + " sequence " + code + ": missing or not active, skipped"); return; }
        for (String c : Data.str(seq.data(), "cycles").split(",")) {
            String cycle = c.trim();
            if (cycle.isEmpty()) continue;
            Doc cyc = co.find(CoDocTypes.CYCLE, cycle).orElse(null);
            if (cyc == null || !"ACTIVE".equals(cyc.status())) { done.add(company + " " + code + " " + cycle + ": cycle missing or not active, the sequence stops here"); return; }
            Doc existing = co.list(RecordStore.Query.of(CoDocTypes.RUN).company(company).limit(100000)).stream()
                    .filter(r -> cycle.equals(Data.str(r.data(), "cycle")) && period.toString().equals(Data.str(r.data(), "period")) && !"REVERSED".equals(r.status())).findFirst().orElse(null);
            if (existing != null) { if (!"EXECUTED".equals(existing.status())) { done.add(company + " " + code + " " + cycle + ": run " + existing.number() + " is " + existing.status() + ", the sequence waits"); return; } continue; }
            Doc run = engine.create("co", CoDocTypes.RUN, Data.mapOf("companyCode", company, "cycle", cycle, "period", period.toString(), "postingDate", period.atEndOfMonth().toString()), List.of(), SYSTEM);
            Doc after = engine.transition("co", CoDocTypes.RUN, run.number(), "execute", Map.of(), SYSTEM);
            done.add(company + " " + code + " " + cycle + " " + period + ": " + after.number() + " " + after.status());
            if (!"EXECUTED".equals(after.status())) return;
        }
    }

    private void costing(RecordStore co, String company, String plant, YearMonth period, List<String> done) {
        String date = period.atEndOfMonth().toString();
        boolean exists = co.list(RecordStore.Query.of(CoDocTypes.COSTRUN).company(company).limit(100000)).stream().anyMatch(r -> plant.equals(Data.str(r.data(), "plant")) && date.equals(Data.str(r.data(), "costingDate")));
        if (exists) return;
        String currency = org.companyCurrency(company).orElseThrow(() -> new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Company code " + company + " is not set up."));
        Doc run = engine.create("co", CoDocTypes.COSTRUN, Data.mapOf("companyCode", company, "plant", plant, "costingDate", date, "currency", currency, "release", "NO"), List.of(), SYSTEM);
        Doc after = engine.transition("co", CoDocTypes.COSTRUN, run.number(), "execute", Map.of(), SYSTEM);
        done.add(company + " costing " + plant + " " + date + ": " + after.number() + " " + after.status() + " (not released)");
    }
}
