package com.alphaxine.alphavyne.mm.api;

/** Wave B2 (gap analysis B1 rows of MM): names of switches and permissions. Every switch defaults to OFF; with all of them off behaviour and ledger are those of wave B1. */
public final class MmB2 {
    private MmB2() {}

    public static final String CFG_PURCH_GROUP_REQUIRED = "mm.b2.purch_group_required", CFG_VENDOR_DATA = "mm.b2.vendor_data_enforced", CFG_SOURCE_LIST = "mm.b2.source_list_enforce",
            CFG_RELEASE_RULES = "mm.b2.release_rules", CFG_AUTH_LIMITS = "mm.b2.auth_limits", CFG_MIN_QTY = "mm.b2.pricecond_min_qty", CFG_TOLERANCE_KEYS = "mm.b2.tolerance_keys",
            CFG_DELIVERY_COMPLETE = "mm.b2.delivery_completion", CFG_INVOICING_PLAN = "mm.b2.invoicing_plan", CFG_PRICE_ADJ = "mm.b2.price_adjustments", CFG_TEXTS = "mm.b2.po_texts",
            CFG_SES = "mm.b2.service_entry", CFG_OVERDUE_DAYS = "mm.b2.overdue_grace_days";
    public static final String P_PRCONVERT = "mm.prconvert.execute", P_B2REPORT = "mm.b2report.read", P_DUPLICATES = "mm.vendorduplicates.read", P_KEYDATE = "mm.keydatestock.read", P_HISTORY = "mm.changehistory.read";
}
