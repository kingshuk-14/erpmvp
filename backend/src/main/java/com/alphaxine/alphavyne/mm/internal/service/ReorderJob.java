package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Creates DRAFT purchase requisitions for materials at or below their reorder point (a person still approves them). Opt-in ("mm-reorder" in
 * alphavyne.jobs.names). Runs as a service principal that holds only mm.pr.create, for all plants and company codes.
 */
@Component
public class ReorderJob implements ScheduledJob {
    static final Principal SYSTEM = new Principal("system", "system", "Scheduler (reorder)", Set.of("mm.pr.create"),
            Map.of(Principal.SCOPE_PLANT, Set.of(Principal.ALL), Principal.SCOPE_COMPANY_CODE, Set.of(Principal.ALL)));
    private final InventoryInsights insights;

    public ReorderJob(InventoryInsights insights) { this.insights = insights; }

    @Override public String name() { return "mm-reorder"; }

    @Override public Duration interval() { return Duration.ofHours(24); }

    @Override
    public void run() {
        if (!insights.reorder(null, SYSTEM).isEmpty()) insights.createRequisitions(null, null, SYSTEM);
    }
}
