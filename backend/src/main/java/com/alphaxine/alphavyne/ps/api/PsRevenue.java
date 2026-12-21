package com.alphaxine.alphavyne.ps.api;

/** Wave A2 (A-1301): billing plans, rate cards, billing runs, revenue contracts and results analysis. Names of documents, reference kinds, keys and permissions. Every switch defaults to OFF. */
public final class PsRevenue {
    private PsRevenue() {}

    public static final String SVCPLAN = "SVCPLAN", BILLRUN = "BILLRUN", REVCONTRACT = "REVCONTRACT", RARUN = "RARUN", RATE_CARD = "RATE_CARD";
    public static final String[] PLAN_MODES = {"MILESTONE", "PERIODIC", "TM"};
    public static final String[] METHODS = {"POINT_IN_TIME", "COST_TO_COST", "INPUT_HOURS", "MILESTONE", "RATABLE"};

    public static final String CFG_BILLING_RUN = "ps.billing_run.enabled", CFG_BILLABLE_FROM_RULES = "ps.billing.billable_from_util_rules", CFG_FALLBACK_GRADE_RATE = "ps.billing.fallback_grade_bill_rate";

    public static final String P_PLAN_ACTIVATE = "ps.svcplan.activate", P_PLAN_ACHIEVE = "ps.svcplan.achieve", P_PLAN_CLOSE = "ps.svcplan.close", P_RUN_EXECUTE = "ps.billrun.execute",
            P_RC_ACTIVATE = "ps.revcontract.activate", P_RC_PROGRESS = "ps.revcontract.progress", P_RC_CLOSE = "ps.revcontract.close",
            P_RA_CALCULATE = "ps.rarun.calculate", P_RA_POST = "ps.rarun.post", P_RA_REVERSE = "ps.rarun.reverse", P_RA_CANCEL = "ps.rarun.cancel";
    /** Read-only reports of A2 (billing preview and reconciliation, results analysis preview, roll-forward) need these document read permissions. */
    public static final String P_RUN_READ = "ps.billrun.read", P_RA_READ = "ps.rarun.read", P_RATE_READ = "ps.ratecard.read";

    /** Statuses of a results analysis run. */
    public static final String RA_DRAFT = "DRAFT", RA_CALCULATED = "CALCULATED", RA_POSTED = "POSTED", RA_REVERSED = "REVERSED", RA_CANCELLED = "CANCELLED";
}
