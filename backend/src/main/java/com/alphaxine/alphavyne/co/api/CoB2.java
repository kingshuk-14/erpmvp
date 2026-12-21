package com.alphaxine.alphavyne.co.api;

import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Wave B2 Controlling: CO-028 internal order report across orders, CO-064 and CO-079 export and PDF of the cost and order reports, CO-075 approval routing of allocation runs, settlements and cost-estimate
 * release, CO-080 scheduled allocation run, CO-052 reconciliation of profitability analysis revenue to the ledger. Every switch defaults to off.
 */
public final class CoB2 {
    private CoB2() {}

    /** CO-080: a cycle that the allocation job runs every month for a company code (code of the record is free; the cycle must be active). */
    public static final String SCHEDULED_CYCLE = "CO_SCHEDULED_CYCLE";

    public static final String CFG_APPROVAL_ACTIONS = "co.approval.actions", CFG_JOB_ALLOC = "co.jobs.allocation_enabled", CFG_PA_REVENUE_ACCOUNTS = "co.pa.revenue_accounts", CFG_PA_TOLERANCE = "co.pa.reconciliation_tolerance_minor";

    public static final String P_ORDER_REPORT = "co.orderreport.read", P_ORDER_EXPORT = "co.orderreport.export", P_PA_RECON = "co.pareconciliation.read", P_REPORT_PRINT = "co.report.print", P_ACTUALS_EXPORT = "co.actuals.export";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_ORDER_REPORT, "View the internal order report: budget, collected cost, remaining budget and settlement of every order"),
                new PermissionDef(P_ORDER_EXPORT, "Download the internal order report as CSV or PDF"),
                new PermissionDef(P_PA_RECON, "View the reconciliation of profitability revenue with the ledger"),
                new PermissionDef(P_REPORT_PRINT, "Print the cost report by element group as PDF"),
                new PermissionDef(P_ACTUALS_EXPORT, "Download posted cost-centre actuals as CSV"));
    }

    public static List<RefKind> refKinds() {
        return List.of(new RefKind("co", SCHEDULED_CYCLE, "Allocation cycles the monthly job runs (CO-080): the job creates and executes an allocation run for the previous month when none exists. Used only when co.jobs.allocation_enabled is on and the job is named in alphavyne.jobs.names; none ship",
                List.of(new Field("companyCode", "Company code", Type.TEXT, true), new Field("cycle", "Allocation cycle number", Type.TEXT, true)), "scheduledcycle"));
    }
}
