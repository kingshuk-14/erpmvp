package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Creates DRAFT purchase requisitions for materials at or below their reorder point (a person still approves them). Opt-in ("mm-reorder" in
 * alphavyne.jobs.names). Runs as a service principal that holds only mm.pr.create and is scoped to exactly ONE plant and ONE company code
 * (MM_REORDER_PLANT, MM_REORDER_COMPANY_CODE; WP-12, A-244): with either unset the job refuses to be scheduled and refuses to run (never "all plants").
 */
@Component
public class ReorderJob implements ScheduledJob {
    private final InventoryInsights insights;
    private final String plant, companyCode;

    public ReorderJob(InventoryInsights insights, @Value("${alphavyne.jobs.mm-reorder.plant:}") String plant,
                      @Value("${alphavyne.jobs.mm-reorder.company-code:}") String companyCode) {
        this.insights = insights;
        this.plant = plant == null ? "" : plant.trim();
        this.companyCode = companyCode == null ? "" : companyCode.trim();
    }

    @Override public String name() { return "mm-reorder"; }

    @Override public Duration interval() { return Duration.ofHours(24); }

    private boolean scoped() { return !plant.isEmpty() && !companyCode.isEmpty() && !plant.equals(Principal.ALL) && !companyCode.equals(Principal.ALL) && !plant.contains(",") && !companyCode.contains(","); }

    @Override
    public String startupProblem() {
        return scoped() ? null : "its service principal must be scoped to exactly one plant and one company code: set MM_REORDER_PLANT and MM_REORDER_COMPANY_CODE (a single value each, not '*')";
    }

    /** The service principal: mm.pr.create only, one plant, one company code. */
    public Principal principal() {
        if (!scoped()) throw new IllegalStateException("mm-reorder: " + startupProblem());
        return new Principal("system", "system", "Scheduler (reorder)", Set.of("mm.pr.create"),
                Map.of(Principal.SCOPE_PLANT, Set.of(plant), Principal.SCOPE_COMPANY_CODE, Set.of(companyCode)));
    }

    @Override
    public void run() {
        Principal who = principal();
        if (!insights.reorder(plant, who).isEmpty()) insights.createRequisitions(plant, null, who);
    }
}
