package com.alphaxine.alphavyne.co.api;

/** Wave B1 names of Controlling (CO-007, 009, 015, 019 and 063 and 065). Every switch defaults to off. */
public final class CoB1 {
    private CoB1() {}

    public static final String ACTIVITY_TYPE = "ACTIVITY_TYPE", CE_GROUP = "CE_GROUP", REPORT_DEF = "CO_REPORT_DEF", ACT_USAGE = "ACTUSAGE";
    public static final String CFG_ACTIVITY_PRICES = "co.activitytype.enforce", CFG_BY_RESPONSIBILITY = "co.access.by_responsibility", CFG_PRICE_TOLERANCE_BP = "co.activityprice.tolerance_bp";
    public static final String P_ACTPRICE_ANALYSE = "co.activityprice.analyse", P_ACTPRICE_PROPOSE = "co.activityprice.propose", P_GROUP_REPORT = "co.groupreport.read", P_BUDGETHOLDER = "co.budgetholder.read", P_ACCESS_ALL = "co.access.all",
            P_REPORT_RUN = "co.reportdef.run";
}
