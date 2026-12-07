package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Automatic reorder trigger of Plant Maintenance spares (PM-006): every day it creates the one draft purchase requisition per plant for the maintenance spares that are short
 * (a person still approves it). Opt-in ("pm-spares-reorder" in alphavyne.jobs.names). Runs as a service principal that holds only the permissions it needs.
 */
@Component
public class SparesReorderJob implements ScheduledJob {
    static final Principal SYSTEM = new Principal("system", "system", "Scheduler (maintenance spares)", Set.of("mm.pr.create", "mm.pr.read", "pm.spares.reorder", "pm.spares.read"),
            Map.of(Principal.SCOPE_PLANT, Set.of(Principal.ALL), Principal.SCOPE_COMPANY_CODE, Set.of(Principal.ALL)));
    private final SparesService spares;

    public SparesReorderJob(SparesService spares) { this.spares = spares; }

    @Override public String name() { return "pm-spares-reorder"; }

    @Override public Duration interval() { return Duration.ofHours(24); }

    @Override public void run() { spares.autoRequisitions(SYSTEM); }
}
