package com.alphaxine.alphavyne.fi.api;

/**
 * Names for the TDS (tax deducted at source) mechanism, WP-02 and WP-03 of Wave 8. MECHANISM ONLY: no rate, threshold, section number, nature code or form number is
 * written anywhere in code. Every such value is a {@code TDSCODE} reference record that a qualified professional signs (sign_off_name and sign_off_date); the engine refuses a
 * code that is not signed. Section references are opaque TEXT, never an enum or a number. Everything is behind {@link #CFG_ENABLED}, default off.
 */
public final class FiTds {
    private FiTds() {}

    /** Reference kinds (Admin Console > Reference data): the signed rate table, the code assigned to a party (effective-dated), and a lower or nil deduction certificate. */
    public static final String TDSCODE = "TDSCODE", TDSPARTY = "TDSPARTY", TDSCERT = "TDSCERT";
    /** Documents: one row per deduction, an explicit write-off of a receivable, an exception raised for Finance, an imported Form 26AS row. */
    public static final String TDSENTRY = "TDSENTRY", TDSWRITEOFF = "TDSWRITEOFF", TDSEXC = "TDSEXC", TDS26AS = "TDS26AS";
    /** Document (payable side, WP-03): a deposit of withheld tax with the government, mapped back to the entries it discharges. */
    public static final String TDSCHALLAN = "TDSCHALLAN";
    /** Document (payable side, A-725): the link of a vendor credit note (a negative accounts-payable item) to the invoice it cancels, so that the credit reduces THAT invoice's TDS base before withholding. */
    public static final String TDSCREDITLINK = "TDSCREDITLINK";
    public static final String S_ACTIVE = "ACTIVE", S_CANCELLED = "CANCELLED";

    /** Direction of a deduction: we are the deductee (customer deducted from what it paid us) or the deductor (we withhold from a vendor payment). */
    public static final String RECEIVABLE = "RECEIVABLE", PAYABLE = "PAYABLE";

    /** Threshold bases of a code. */
    public static final String BASIS_SINGLE_OR_AGGREGATE = "SINGLE_OR_AGGREGATE", BASIS_AGGREGATE = "AGGREGATE", BASIS_ANY = "ANY";
    /** Base rules of a code. */
    public static final String BASE_EX_GST = "EX_GST", BASE_GROSS = "GROSS";

    /** Entry statuses. REVERSED is added to the three of the specification: an unapplied deduction must not stay OPEN. */
    public static final String S_OPEN = "OPEN", S_MATCHED_26AS = "MATCHED_26AS", S_WRITTEN_OFF = "WRITTEN_OFF", S_REVERSED = "REVERSED";

    /** Posting events (templates in Admin Console > Account determination; one item per determination key). */
    public static final String EVENT_RECEIVABLE_BOOK = "TDS_RECEIVABLE_BOOK", EVENT_RECEIVABLE_WRITEOFF = "TDS_RECEIVABLE_WRITEOFF";
    /** WP-03: a vendor payment with withholding (Dr payable gross, Cr bank net, Cr TDS payable) and the deposit of the withheld tax (Dr TDS payable, Cr bank). */
    public static final String EVENT_PAYABLE_PAYMENT = "VENDOR_PAYMENT_TDS", EVENT_CHALLAN_DEPOSIT = "TDS_CHALLAN_DEPOSIT";
    /** Account keys. The value of the determination dimension "Tax code" that selects the account is the TDSCODE's account-key field (blank = the code itself). */
    public static final String KEY_TDS_RECEIVABLE = "TDS_RECEIVABLE", KEY_TDS_WRITEOFF_EXPENSE = "TDS_WRITEOFF_EXPENSE", KEY_TDS_PAYABLE = "TDS_PAYABLE";

    public static final String P_READ = "fi.tds.read", P_MANAGE = "fi.tds.manage", P_WRITEOFF = "fi.tds.writeoff";
    /** Reverses the TDS part of a cash application of a customer receipt. */
    public static final String P_UNAPPLY = "fi.custreceipt.unapply";
    public static final String P_CODE_IMPORT = "fi.tdscode.import", P_PARTY_IMPORT = "fi.tdsparty.import";
    /** WP-03: deposit or cancel a challan; reverse a posted payment run (which gives back its withholding). Separate permissions, not implied by fi.tds.manage. */
    public static final String P_CHALLAN = "fi.tds.challan", P_PAYRUN_REVERSE = "fi.payrun.reverse";

    /** Settings (Admin Console > Configuration). */
    public static final String CFG_ENABLED = "fi.tds.enabled", CFG_BASE_EXCLUDES_TAX = "fi.tds.base_excludes_tax", CFG_TOL_MINOR = "fi.tds.match_tolerance_minor", CFG_TOL_BP = "fi.tds.match_tolerance_bp",
            CFG_HIGHER_RATE_NO_PAN_BP = "fi.tds.higher_rate_no_pan_bp", CFG_AUTO_WRITEOFF = "fi.tds.auto_writeoff_enabled", CFG_RECON_TOLERANCE = "fi.tds.recon_tolerance_minor",
            CFG_ROUND_TO_MINOR = "fi.tds.round_to_minor", CFG_TAX_YEAR_START_MONTH = "fi.tds.tax_year_start_month", CFG_PERIOD_LABEL = "i18n.period_label",
            CFG_PAYABLE_ENABLED = "fi.tds.payable_enabled";
}
