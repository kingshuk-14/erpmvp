package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Gap wave 1 Finance (the A1 and B1 remainder): FI-095 clearing of bank statement lines against G/L items, FI-140 scheduled and e-mailed reports, FI-115 asset opening review, FI-136 commitment reporting and
 * further rows. Names of configuration keys, permissions and kinds. Every rule that changes behaviour defaults to OFF; reports read and change nothing. No statutory value ships.
 */
public final class FiW1 {
    private FiW1() {}

    /** FI-095: with this on, statement lines are also matched against G/L postings on the bank account that no receipt or payment run explains (bank charges, transfers, manual journals), alone or in groups. */
    public static final String CFG_BANK_GL_ITEMS = "fi.bank.gl_item_matching";

    /** A reference kind of Controlling that a master data change request may change (CO-075: cost rates); the request applies it in module co. */
        public static final String CO_COST_RATE = "COST_RATE";

    /** FI-080: which cash application rules propose (comma list of EXACT_AMOUNT, REFERENCE_MENTIONS_DOCUMENT, OLDEST_FIRST, WITHIN_TOLERANCE; blank = all but the tolerance rule) and the amount tolerance. */
    public static final String CFG_CASH_RULES = "fi.ar.cash_rules", CFG_CASH_TOLERANCE = "fi.ar.cash_amount_tolerance";

    /** FI-052: the explanation of an intercompany item that has no counterpart in the other company (reference kind). Read by the document-level intercompany reconciliation; it changes nothing in the ledger. */
    public static final String IC_RESOLUTION = "IC_RESOLUTION";
    public static final String P_IC_RECON = "fi.icrecon.read";

    /** FI-019: an account blocked for posting or marked for deletion (reference kind); enforced by the posting controls only while fi.account.control_enabled is on. */
    public static final String ACCOUNT_CONTROL = "ACCOUNT_CONTROL", CFG_ACCOUNT_CONTROL = "fi.account.control_enabled";
    /** FI-013: an account group: the number interval and the account type that accounts of the group must have (reference kind); checked by the account group report. */
    public static final String ACCOUNT_GROUP = "ACCOUNT_GROUP";
    public static final String P_ACCOUNT_GROUP_READ = "fi.accountgroup.read";

    /** FI-032: with this on, the draft of a copy of a posted journal entry can be fetched (nothing is posted by it). */
    public static final String CFG_JOURNAL_COPY = "fi.journal.copy_enabled";
    public static final String P_JOURNAL_COPY = "fi.journalcopy.read";

    /** FI-140 / CO-064: a report that is e-mailed on a day of the month to named people (reference kind). */
    public static final String REPORT_SCHEDULE = "REPORT_SCHEDULE";
    /** FI-140: with this on, the job fi-report-schedule e-mails the reports of the active schedules of the company (also needs mail.enabled and the job name in alphavyne.jobs.names). */
    public static final String CFG_REPORT_SCHEDULE = "fi.reports.schedule_enabled";

    public static final String P_BANK_GL_READ = "fi.bankglitems.read", P_REPORT_READ = "fi.scheduledreport.read";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_BANK_GL_READ, "View the G/L postings on a bank account that are not matched to any statement line yet"),
                new PermissionDef(P_JOURNAL_COPY, "Get the draft of a copy (or mirror image) of a posted journal entry, to key it in the journal screen"),
                new PermissionDef(P_IC_RECON, "View the document-level intercompany reconciliation (receivables of one company against the payables of the other)"),
                new PermissionDef(P_REPORT_READ, "List the reports that can be downloaded as CSV and distributed on a schedule, and download one for a company and month"));
    }

    public static List<RefKind> refKinds() {
        return List.of(new RefKind("fi", ACCOUNT_CONTROL, "Account posting control (FI-019): an account that is blocked for posting or marked for deletion. While fi.account.control_enabled is on, a posting to it is refused (system documents such as reversals of opening balances are exempt); marking for deletion is a block that says why. None ship",
                        List.of(new Field("account", "Account code", Type.TEXT, true), new Field("companyCode", "Company code (blank = every company)", Type.TEXT, false), Field.enumOf("status", "Status", true, "BLOCKED_FOR_POSTING", "MARKED_FOR_DELETION"), new Field("reason", "Reason", Type.TEXT, true)), "accountcontrol"),
                new RefKind("fi", ACCOUNT_GROUP, "Account group (FI-013): the interval of account numbers and the account type that the accounts of the group must have; the account group report lists accounts that lie outside it. None ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("numberFrom", "First account number of the interval", Type.TEXT, true), new Field("numberTo", "Last account number of the interval", Type.TEXT, true), Field.enumOf("accountType", "Account type (blank = any)", false, "ASSET", "LIABILITY", "EQUITY", "INCOME", "EXPENSE")), "accountgroup"),
                new RefKind("fi", IC_RESOLUTION, "Intercompany difference resolution (FI-052): the status and explanation of one open intercompany item that the other company has no matching item for. Shown on the intercompany reconciliation; nothing is posted",
                List.of(new Field("companyCode", "Company code that holds the item", Type.TEXT, true), new Field("document", "Document number of the item", Type.TEXT, true), Field.enumOf("status", "Status", true, "OPEN", "EXPLAINED", "DISPUTED", "AGREED_TO_CORRECT"),
                        new Field("note", "Explanation", Type.TEXT, false)), "icresolution"),
                new RefKind("fi", REPORT_SCHEDULE, "Report schedule (FI-140, CO-064): the report is e-mailed as a CSV file on a day of the month to the recipients, for the month that has ended. Recipients must be inside mail.internal_domains (an unattended job never mails outside). Used only when fi.reports.schedule_enabled is on; none ship",
                List.of(new Field("companyCode", "Company code", Type.TEXT, true), new Field("report", "Report (the id from the report list, for example TRIAL_BALANCE)", Type.TEXT, true), new Field("recipients", "E-mail addresses, separated by commas", Type.TEXT, true),
                        new Field("dayOfMonth", "Day of the month it is sent, 1 to 28 (it is sent for the month before)", Type.NUMBER, true)), "reportschedule"));
    }
}
