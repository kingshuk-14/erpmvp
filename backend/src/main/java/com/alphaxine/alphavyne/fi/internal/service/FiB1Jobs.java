package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiB1;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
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
 * Wave B1 scheduled Finance job (FI-154): the recurring accrual run. Opt-in three times: the name "fi-accruals" in alphavyne.jobs.names, {@code fi.jobs.accruals.enabled} for the company and the
 * accrual engine switch. Each run posts the due templates of the month that has just ended for each company; running it again the same month posts nothing (the engine skips posted templates).
 * A company whose run fails is reported in the log of the result and the others still run.
 */
@Component
public class FiB1Jobs implements ScheduledJob {
    static final Principal SYSTEM = new Principal("system", "system", "Scheduler (Finance)", Set.of("fi.journal.post"), Map.of(Principal.SCOPE_COMPANY_CODE, Set.of(Principal.ALL)));
    private final AccrualEngine accruals;
    private final LedgerStore store;
    private final ConfigApi config;
    private final Clock clock;

    public FiB1Jobs(AccrualEngine accruals, LedgerStore store, ConfigApi config, Clock clock) { this.accruals = accruals; this.store = store; this.config = config; this.clock = clock; }

    @Override public String name() { return "fi-accruals"; }

    @Override public Duration interval() { return Duration.ofHours(24); }

    @Override public String startupProblem() { return accruals.enabled() ? null : "the accrual engine is off (fi.accrual.engine_enabled); the fi-accruals job has nothing to run"; }

    @Override public void run() { runOnce(); }

    /** The run itself; returns one line per company for tests and the log. */
    public List<String> runOnce() {
        List<String> out = new ArrayList<>();
        if (!accruals.enabled()) return out;
        YearMonth period = YearMonth.from(LocalDate.now(clock).minusDays(1));
        for (Company c : store.companies()) {
            if (!config.bool(FiB1.CFG_JOB_ACCRUALS, c.code())) continue;
            try {
                int posted = CurrentUser.runAs(SYSTEM, () -> (int) accruals.run(c.code(), period, "system", "JOB").stream().filter(r -> "POSTED".equals(r.get("status"))).count());
                out.add(c.code() + " " + period + ": " + posted + " posted");
            } catch (RuntimeException e) {
                out.add(c.code() + " " + period + ": FAILED " + e.getMessage());
            }
        }
        return out;
    }
}
