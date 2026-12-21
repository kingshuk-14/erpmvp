package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoB2;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Duration;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Scheduled allocation (CO-080). Opt-in twice: the job name co-allocation-run in alphavyne.jobs.names and co.jobs.allocation_enabled for the company code. For every active CO_SCHEDULED_CYCLE of the company
 * the job creates an allocation run for the previous month and executes it, unless a run of that cycle and period exists already (any status but REVERSED), so a second run does nothing. The service
 * principal holds only the allocation run permissions. With approval routing on for ALLOCRUN.execute the run stays a draft awaiting its approver; the job then leaves it alone.
 */
@Component
public class CoB2Jobs implements ScheduledJob {
    static final Principal SYSTEM = new Principal("system", "system", "Scheduler (allocation)", Set.of("co.allocrun.create", "co.allocrun.read", "co.allocrun.execute"), Map.of(Principal.SCOPE_COMPANY_CODE, Set.of(Principal.ALL)));
    private final RecordStores stores;
    private final ConfigApi config;
    private final DocEngine engine;
    private final Clock clock;

    public CoB2Jobs(RecordStores stores, ConfigApi config, DocEngine engine, Clock clock) { this.stores = stores; this.config = config; this.engine = engine; this.clock = clock; }

    @Override public String name() { return "co-allocation-run"; }

    @Override public Duration interval() { return Duration.ofHours(24); }

    @Override public void run() { runOnce(); }

    /** One pass; returns one line per run created, for the log and the tests. */
    public List<String> runOnce() {
        List<String> done = new ArrayList<>();
        YearMonth period = YearMonth.now(clock).minusMonths(1);
        RecordStore co = stores.of("co");
        for (Doc s : co.list(RecordStore.Query.of("ref." + CoB2.SCHEDULED_CYCLE).status("ACTIVE").limit(1000))) {
            String company = Data.str(s.data(), "companyCode"), cycle = Data.str(s.data(), "cycle");
            if (company == null || cycle == null || !config.bool(CoB2.CFG_JOB_ALLOC, company)) continue;
            Doc cyc = co.find(CoDocTypes.CYCLE, cycle).orElse(null);
            if (cyc == null || !"ACTIVE".equals(cyc.status())) { done.add(company + " " + cycle + ": cycle missing or not active, skipped"); continue; }
            boolean exists = co.list(RecordStore.Query.of(CoDocTypes.RUN).company(company).limit(100000)).stream()
                    .anyMatch(r -> cycle.equals(Data.str(r.data(), "cycle")) && period.toString().equals(Data.str(r.data(), "period")) && !"REVERSED".equals(r.status()));
            if (exists) continue;
            Doc run = engine.create("co", CoDocTypes.RUN, Data.mapOf("companyCode", company, "cycle", cycle, "period", period.toString(), "postingDate", period.atEndOfMonth().toString()), List.of(), SYSTEM);
            Doc after = engine.transition("co", CoDocTypes.RUN, run.number(), "execute", Map.of(), SYSTEM);
            done.add(company + " " + cycle + " " + period + ": " + after.number() + " " + after.status());
        }
        return done;
    }
}
