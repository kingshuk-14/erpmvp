package com.alphaxine.alphavyne.fi.api;

/**
 * Wave A1 (Indian IT-services readiness): names of the reference kinds, document types, configuration keys and permissions that Finance gained for the open SAP gaps
 * FI-055 (payment terms), FI-074 (customer and vendor Finance data), FI-092 (house banks), FI-002 (account aliases), FI-095 (bank matching rules), FI-146 (master data change requests),
 * FI-025 / FI-026 (recurring and accrual engine), FI-082 (dunning state) and the asset movement schedule (FI-114). No statutory value is defined here: every rate, pattern and
 * threshold is configuration a person supplies, and every feature switch defaults to off.
 */
public final class FiA1 {
    private FiA1() {}

    // reference kinds (fi.record kind = "ref." + name)
    public static final String PAYMENT_TERM = "PAYMENT_TERM", VENDOR_FI = "VENDOR_FI", CUSTOMER_FI = "CUSTOMER_FI", CUSTOMER_SHIPTO = "CUSTOMER_SHIPTO", ACCOUNT_ALIAS = "ACCOUNT_ALIAS",
            HOUSE_BANK = "HOUSE_BANK", BANK_ACCOUNT = "BANK_ACCOUNT", BANK_MATCH_RULE = "BANK_MATCH_RULE";
    /** Document types. */
    public static final String MASTER_CHANGE = "MASTER_CHANGE";
    /** Internal state record (not a document, not editable): the dunning level last issued for a customer invoice. */
    public static final String DUNNING_STATE = "DUNNING_STATE";

    // configuration keys (all default off / empty)
    public static final String CFG_TERMS_MASTER = "fi.terms.master_enabled", CFG_DUNNING_CARRY = "fi.dunning.carry_level", CFG_DUNNING_CUSTOMER_PROC = "fi.dunning.use_customer_procedure",
            CFG_DUNNING_INTEREST = "fi.dunning.compute_interest", CFG_DUNNING_DAY_BASIS = "fi.dunning.interest_day_basis", CFG_BANK_REQUIRE_MASTER = "fi.bank.require_master", CFG_IFSC_PATTERN = "fi.bank.ifsc_pattern", CFG_BANK_EXTENDED = "fi.bank.extended_matching",
            CFG_GSTIN_PATTERN = "fi.customer.gstin_pattern", CFG_ACCRUAL_ENGINE = "fi.accrual.engine_enabled", CFG_CHANGE_CONTROL = "fi.masterdata.change_control";

    // permissions
    public static final String P_ASSET_SCHEDULE_READ = "fi.assetschedule.read", P_ACCOUNT_UPDATE = "fi.account.update", P_RECURRING_RUN = "fi.recurring.run", P_TERMS_READ = "fi.terms.read",
            P_ACCRUAL_REPORT = "fi.accrualreport.read", P_DUNNING_NOTICE = "fi.dunningnotice.read", P_ALIAS_READ = "fi.accountalias.resolve", P_MASTER_CHANGE_APPLY = "fi.masterchange.apply";
}
