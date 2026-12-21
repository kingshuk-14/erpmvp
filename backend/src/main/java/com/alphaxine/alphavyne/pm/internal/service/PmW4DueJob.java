package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.pm.api.PmW4;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Scheduled generation of due maintenance orders (PM-R58): creates the orders of every plan that is due, as {@link PmFlows#generateDue} does on request. Opt-in twice: the job name "pm-generate-due" in
 * alphavyne.jobs.names and the switch pm.w4.generate_due_job_enabled; with the switch off a run does nothing. Idempotent (a plan with an open order is skipped).
 */
@Component
public class PmW4DueJob implements ScheduledJob {
    static final Principal SYSTEM = new Principal("system", "system", "Scheduler (due maintenance)", Set.of("pm.maintorder.create", "pm.maintorder.read", "pm.equipment.read", "pm.maintplan.read", "pm.flow.create", "pm.tasklist.read", "pm.equipbom.read", "pm.notification.read"),
            Map.of(Principal.SCOPE_PLANT, Set.of(Principal.ALL), Principal.SCOPE_COMPANY_CODE, Set.of(Principal.ALL), PmW4.SCOPE_PLANNER_GROUP, Set.of(Principal.ALL)));
    private final PmFlows flows;
    private final ConfigApi config;
    private final Clock clock;

    public PmW4DueJob(PmFlows flows, ConfigApi config, Clock clock) { this.flows = flows; this.config = config; this.clock = clock; }

    @Override public String name() { return "pm-generate-due"; }

    @Override public Duration interval() { return Duration.ofHours(24); }

    @Override public void run() { if (config.bool(PmW4.CFG_JOB, null)) flows.generateDue(LocalDate.now(clock), SYSTEM); }
}
