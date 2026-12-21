package com.alphaxine.alphavyne.co.api;

/**
 * Wave A1 (Indian IT-services readiness) Controlling: names of the reference kinds, documents, configuration keys and permissions added for the open SAP gaps CO-003 (FI-CO reconciliation),
 * CO-005 (period lock), CO-008 (cost element master), CO-010 (cost centre master), CO-012 (line items and period reports), CO-013 (reposting), CO-014 (statistical key figures),
 * CO-016 (assessment cycles), CO-022 (sequences and test runs), CO-023 (internal order master), CO-029 (profit centre master), CO-047 (project availability), CO-048 (utilisation),
 * CO-055 (plan versions) and CO-077 (importers). Every feature switch defaults to off; no statutory or invented value ships.
 */
public final class CoA1 {
    private CoA1() {}

    // reference kinds (co.record kind = "ref." + name)
    public static final String COST_ELEMENT = "COST_ELEMENT", CC_CATEGORY = "CC_CATEGORY", PC_ATTR = "PC_ATTR", PC_SEGMENT = "PC_SEGMENT", PC_ASSIGNMENT = "PC_ASSIGNMENT", STAT_KEY = "STAT_KEY", ORDER_TYPE = "ORDER_TYPE",
            ACTIVITY_TYPE = "ACTIVITY_TYPE", ALLOC_SEQUENCE = "ALLOC_SEQUENCE", PERIOD_LOCK = "PERIOD_LOCK", REPORT_VARIANT = "REPORT_VARIANT";
    // documents
    public static final String REPOST = "COREPOST", STAT_VALUES = "STATVALUES";

    // configuration keys (all off or empty by default)
    public static final String CFG_COST_ELEMENT = "co.costelement.enforce", CFG_PERIOD_LOCK = "co.period.lock_enabled", CFG_CC_MASTER = "co.costcentre.enforce_master",
            CFG_PC_DUMMY = "co.profitcentre.dummy", CFG_PC_DERIVE = "co.profitcentre.derive", CFG_ORDER_TYPES = "co.order.enforce_types", CFG_PLAN_MULTI = "co.plan.multi_version", CFG_REPOST_STAT = "co.repost.allow_statistical", CFG_RECON_TOLERANCE = "co.reconciliation.tolerance";

    // permissions
    public static final String P_RECON_READ = "co.reconciliation.read", P_LINES_READ = "co.lineitems.read", P_PERIOD_READ = "co.periodreport.read",
            P_REPOST_POST = "co.corepost.post", P_STAT_POST = "co.statvalues.post", P_ALLOC_TEST = "co.allocrun.test", P_SEQ_CHECK = "co.runcheck.read", P_PC_RESOLVE = "co.profitcentre.resolve";
}
