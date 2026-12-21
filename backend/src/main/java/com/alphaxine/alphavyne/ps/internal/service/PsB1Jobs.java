package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Wave B1 scheduled job of the Project System (PS-057). Opt-in: name "ps-period-close" in alphavyne.jobs.names AND ps.jobs.labour_booking_enabled AND ps.labour_cost.enabled; the service principal holds only the labour booking permission. Idempotent: a timesheet line is booked once. */
@Component
public class PsB1Jobs implements ScheduledJob {
    static final Principal SYSTEM = new Principal("system", "system", "Scheduler (project period close)", Set.of("ps.labourcost.book"), Map.of(Principal.SCOPE_COMPANY_CODE, Set.of(Principal.ALL)));
    private final ProjectPeriodService service;

    public PsB1Jobs(ProjectPeriodService service) { this.service = service; }

    @Override public String name() { return "ps-period-close"; }

    @Override public Duration interval() { return Duration.ofHours(24); }

    @Override public void run() { service.jobRun(SYSTEM); }
}
