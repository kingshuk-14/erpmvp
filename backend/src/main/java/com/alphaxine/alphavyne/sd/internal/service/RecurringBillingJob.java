package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Bills the recurring plans that are due (SD-004). Opt-in ("sd-recurring-billing" in alphavyne.jobs.names); runs as a service principal that holds only the billing permission. */
@Component
public class RecurringBillingJob implements ScheduledJob {
    static final Principal SYSTEM = new Principal("system", "system", "Scheduler (recurring billing)", Set.of("sd.subscription.bill"),
            Map.of(Principal.SCOPE_COMPANY_CODE, Set.of(Principal.ALL)));
    private final RecurringBillingRunner runner;
    private final Clock clock;

    public RecurringBillingJob(RecurringBillingRunner runner, Clock clock) { this.runner = runner; this.clock = clock; }

    @Override public String name() { return "sd-recurring-billing"; }

    @Override public Duration interval() { return Duration.ofHours(24); }

    @Override public void run() { runner.run(LocalDate.now(clock), SYSTEM); }
}
