package com.alphaxine.alphavyne.fi.api;

/**
 * Wave A2 revenue recognition (approval A-1301, Chairman 2026-12-09): names of the configuration keys and posting events of Ind AS 115 recognition postings (contract assets and liabilities,
 * deferred revenue, contract-cost WIP). Everything defaults to OFF. The recognition switch cannot be turned on until the chartered accountant has signed the method
 * ({@link #CFG_METHOD_SIGNED}, with the signer's name and the date of signing): the console refuses it, and the posting code refuses to run without it as well. With every switch off no
 * posting of this feature exists and the ledger is byte-identical to the ledger without it.
 */
public final class FiRevenue {
    private FiRevenue() {}

    // configuration keys (per company code or for all)
    public static final String CFG_ENABLED = "fi.revenue.recognition.enabled", CFG_METHOD_SIGNED = "fi.revenue.method_signed", CFG_SIGNER = "fi.revenue.method_signer", CFG_SIGNED_ON = "fi.revenue.method_signed_on",
            CFG_WIP_ENABLED = "fi.revenue.wip.enabled", CFG_WIP_LABOUR = "fi.revenue.wip.include_labour", CFG_EXCLUDED_COSTS = "fi.revenue.progress_excluded_cost_elements", CFG_HOURS_BASIS = "fi.revenue.input_method.hours_basis";

    // posting events (templates in migration fi V22; the accounts are mapped by the owner in account determination, none ships)
    /** Debit memo: customer receivable against revenue and output tax (the mirror of SALES_CREDIT_MEMO). */
    public static final String SALES_DEBIT_MEMO = "SALES_DEBIT_MEMO";
    /** Revenue recognised in excess of what was billed: Dr contract asset, Cr revenue. */
    public static final String RA_CONTRACT_ASSET = "RA_CONTRACT_ASSET";
    /** Billed in excess of revenue recognised (work still to do): Dr revenue, Cr contract liability. */
    public static final String RA_CONTRACT_LIABILITY = "RA_CONTRACT_LIABILITY";
    /** The same for a ratable (time-based) obligation billed in advance: Dr revenue, Cr deferred revenue. */
    public static final String RA_DEFERRED_REVENUE = "RA_DEFERRED_REVENUE";
    /** Contract-fulfilment cost held back until the revenue is recognised: Dr contract WIP, Cr cost deferral. */
    public static final String RA_WIP = "RA_WIP";

    /** Source type under which recognition postings are registered (sourceModule ps). */
    public static final String SOURCE_RA = "PS_RARUN";

    /** What is missing for the recognition method to count as signed in the scope; empty = signed. The same facts the configuration guard checks, checked again at run time. */
    public static java.util.List<String> signedProblems(com.alphaxine.alphavyne.platform.config.api.ConfigApi cfg, String scope) {
        java.util.List<String> p = new java.util.ArrayList<>();
        if (!cfg.bool(CFG_METHOD_SIGNED, scope)) p.add("The revenue recognition method is not signed (" + CFG_METHOD_SIGNED + " is off): approval A-1301 is pending the chartered accountant's signature.");
        if (blank(cfg.string(CFG_SIGNER, scope))) p.add("The signer of the revenue recognition method is not recorded (" + CFG_SIGNER + ").");
        String on = cfg.string(CFG_SIGNED_ON, scope);
        if (blank(on)) p.add("The date the revenue recognition method was signed is not recorded (" + CFG_SIGNED_ON + ").");
        else try { java.time.LocalDate.parse(on.trim()); } catch (java.time.format.DateTimeParseException e) { p.add(CFG_SIGNED_ON + " must be a date, YYYY-MM-DD."); }
        return p;
    }

    public static boolean blank(String s) { return s == null || s.isBlank() || "unsigned".equalsIgnoreCase(s.trim()); }
}
