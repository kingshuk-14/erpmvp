package com.alphaxine.alphavyne.fi.api;

/**
 * Wave B2 Finance (FI-066 balance by period of a customer or vendor, FI-136 budget against actual at G/L level, FI-046 regrouping of receivables and payables, FI-098 cheque register, FI-032 journal templates,
 * FI-140 CSV export of these reports): names of the reference kinds, document types, configuration keys and permissions. Every rule that changes behaviour defaults to OFF; the reports read the ledger and
 * sub-ledger and change nothing. No statutory value ships.
 */
public final class FiB2 {
    private FiB2() {}

    /** FI-136: a budget per account, company code and year, with one amount per month in minor units of the company currency (income as positive revenue, expense as positive cost). Code = company-year-account. */
    public static final String GL_BUDGET = "GL_BUDGET";
    /** FI-098: a lot of cheque leaves of a bank account: prefix and first and last number. Code = the lot. */
    public static final String CHEQUE_LOT = "CHEQUE_LOT";
    /** FI-098: one cheque leaf issued, with its payee and amount, until it is presented, voided or stale. */
    public static final String CHEQUE = "CHEQUE";
    /** FI-032: a journal template (sample document): the lines of a recurring entry, filled in when a journal is keyed. */
    public static final String JOURNAL_TEMPLATE = "JOURNALTEMPLATE";

    public static final String CFG_BUDGET = "fi.budget.gl_enabled", CFG_CHEQUES = "fi.cheques.enabled", CFG_TEMPLATES = "fi.journal.templates_enabled", CFG_REGROUP_CURRENT_DAYS = "fi.regroup.current_days";

    public static final String P_BALANCE_READ = "fi.balancebyperiod.read", P_BUDGET_READ = "fi.glbudgetreport.read", P_REGROUP_READ = "fi.regrouping.read", P_CHEQUE_REGISTER_READ = "fi.chequeregister.read", P_TEMPLATE_DRAFT = "fi.journaltemplate.draft";
}
