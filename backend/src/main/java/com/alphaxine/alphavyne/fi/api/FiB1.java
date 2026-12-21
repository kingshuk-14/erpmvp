package com.alphaxine.alphavyne.fi.api;

/**
 * Wave B1 posting controls (gap FI-005, FI-006, FI-014, FI-145): names of the reference kinds, configuration keys and permissions. Every switch defaults to OFF; with all of them off the
 * ledger is identical to the ledger without this feature (the policy is {@code PostingControlPolicy.OFF}) and nothing is read. No statutory value ships: the rules are company data.
 */
public final class FiB1 {
    private FiB1() {}

    // reference kinds (fi.record kind = "ref." + name)
    /** FI-005: per account type (ASSET, LIABILITY, EQUITY, INCOME, EXPENSE) or sub-ledger type (AR, AP) the window of posting dates that is open. Code = the type. */
    public static final String POSTING_PERIOD_RULE = "POSTING_PERIOD_RULE";
    /** FI-014: accounts that are reconciliation accounts of a sub-ledger that Finance has no open-item control for (assets, inventory): a manual journal cannot post to them. Code = account. */
    public static final String RECON_ACCOUNT = "RECON_ACCOUNT";
    /** FI-145: largest amount one manual entry may post to an account range, for one user or for everybody. */
    public static final String POSTING_LIMIT = "POSTING_LIMIT";
    /** FI-006: field status per account: memo / partner of a line and the entry reference are REQUIRED, OPTIONAL or FORBIDDEN. Code = account. */
    public static final String FIELD_STATUS = "FIELD_STATUS";

    /** FI-027: the reasons a document may be reversed for, each with a rule for the reversal posting date (ORIGINAL: the date of the original, TODAY: the current date, ANY). */
    public static final String REVERSAL_REASON = "REVERSAL_REASON";

    /** FI-029: a change of the text or reference of a posted entry, as a four-eyes document with the old and the new value. The entry itself (lines, amounts, hash) is never touched. */
    public static final String ENTRY_CHANGE = "ENTRYCHANGE";
    public static final String P_ENTRY_CHANGE_APPLY = "fi.entrychange.apply";

    /** FI-087: collections. A dispute case on a customer invoice, a promise to pay, and a collection activity (call, e-mail, visit) with the next action date. */
    public static final String DISPUTE = "DISPUTE", PROMISE = "PROMISE", COLLACT = "COLLACT";
    public static final String P_DISPUTE_RESOLVE = "fi.dispute.resolve", P_PROMISE_CLOSE = "fi.promise.close", P_COLLECTIONS_READ = "fi.collections.read";

    /** FI-083, FI-084, FI-151, FI-152: printed output (PDF) and e-mail of Finance documents. */
    public static final String P_OUTPUT_PRINT = "fi.output.print", P_OUTPUT_EMAIL = "fi.output.email";

    // configuration keys
    public static final String CFG_PERIOD_RULES = "fi.posting.period_rules.enabled", CFG_RECON_BLOCK = "fi.posting.recon_block.enabled", CFG_LIMITS = "fi.posting.limits.enabled",
            CFG_LIMIT_DEFAULT = "fi.posting.limits.default_minor", CFG_FIELD_STATUS = "fi.posting.field_status.enabled",
            CFG_OUTPUT = "fi.output.enabled", CFG_OUTPUT_NAME = "fi.output.company_name", CFG_OUTPUT_ADDRESS = "fi.output.company_address", CFG_OUTPUT_FOOTER = "fi.output.footer", CFG_COLLECTIONS = "fi.collections.enabled", CFG_JOB_ACCRUALS = "fi.jobs.accruals.enabled", CFG_ENTRY_CHANGE = "fi.entrychange.enabled", CFG_ENTRY_CHANGE_FIELDS = "fi.entrychange.fields", CFG_REVERSAL_REASONS = "fi.reversal.reason_codes.enabled", CFG_REVERSAL_MASS = "fi.reversal.mass.enabled", CFG_REVERSAL_MASS_MAX = "fi.reversal.mass.max_entries";

    public static final String REQUIRED = "REQUIRED", OPTIONAL = "OPTIONAL", FORBIDDEN = "FORBIDDEN";

    // permissions
    public static final String P_POSTING_CONTROL_READ = "fi.postingcontrol.read";
}
