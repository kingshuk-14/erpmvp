package com.alphaxine.alphavyne.fi.api;

/**
 * Wave A2 accounts payable completeness (approval A-1302): names of the document types, reference kinds, configuration keys and permissions. Every feature is behind a switch that defaults to off;
 * no statutory value (MSME days, patterns) is defined here: they are configuration a person supplies.
 */
public final class FiA2Pay {
    private FiA2Pay() {}

    // documents
    public static final String NONPO_INVOICE = "NONPO_INVOICE", VENDOR_MEMO = "VENDOR_MEMO", VENDOR_BANK_CHANGE = "VENDOR_BANK_CHANGE", VENDOR_PAY = "VENDOR_PAY", EXPENSE_CLAIM = "EXPENSE_CLAIM";
    // reference kinds
    public static final String VENDOR_BANK = "VENDOR_BANK", AP_EXPENSE_CATEGORY = "AP_EXPENSE_CATEGORY", CLAIM_CATEGORY = "CLAIM_CATEGORY";
    // business events (posting templates in fi V25)
    public static final String EV_NONPO_INVOICE = "AP_NONPO_INVOICE", EV_NONPO_CREDIT = "AP_NONPO_CREDIT", EV_VENDOR_ADVANCE = "VENDOR_ADVANCE", EV_CLAIM_BOOK = "EXPENSE_CLAIM_BOOK", EV_REIMBURSEMENT = "EXPENSE_REIMBURSEMENT";
    // source types
    public static final String SRC_NONPO = "FI_NONPO", SRC_MEMO = "FI_VMEMO", SRC_PAY = "FI_VPAY", SRC_CLAIM = "FI_CLAIM", SRC_CLAIM_PAY = "FI_CLAIMPAY";

    // configuration keys (all default off / unset)
    public static final String CFG_NONPO = "fi.ap.nonpo.enabled", CFG_NONPO_SEPARATE_POSTER = "fi.ap.nonpo.separate_poster", CFG_NONPO_COST_OBJECT = "fi.ap.nonpo.require_cost_object",
            CFG_MEMO = "fi.ap.memo.enabled",
            CFG_BANK = "fi.ap.vendorbank.enabled", CFG_BANK_FOUR_EYES = "fi.ap.vendorbank.four_eyes", CFG_BANK_HOLD_DAYS = "fi.ap.vendorbank.hold_days",
            CFG_PAY = "fi.ap.payment.manual_enabled",
            CFG_MSME = "fi.ap.msme.enabled", CFG_MSME_DAYS = "fi.ap.msme.max_days", CFG_MSME_MODE = "fi.ap.msme.mode", CFG_UDYAM_PATTERN = "fi.ap.msme.udyam_pattern",
            CFG_CLAIM = "fi.ap.expense.enabled", CFG_CLAIM_MAX_AGE = "fi.ap.expense.max_age_days",
            CFG_FX = "fi.ap.fxpayment.enabled", CFG_FX_CA_SIGNED = "fi.ap.fxpayment.ca_signed";

    // permissions
    public static final String P_NONPO_POST = "fi.nonpoinvoice.post", P_MEMO_POST = "fi.vendormemo.post", P_BANKCHANGE_APPLY = "fi.vendorbankchange.apply", P_PAY_POST = "fi.vendorpayment.post",
            P_CLAIM_SUBMIT = "fi.expenseclaim.submit", P_CLAIM_APPROVE = "fi.expenseclaim.approve", P_CLAIM_POST = "fi.expenseclaim.post", P_CLAIM_PAY = "fi.expenseclaim.pay",
            P_AP_REPORT = "fi.apreport.read";
}
