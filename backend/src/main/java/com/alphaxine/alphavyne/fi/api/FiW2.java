package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Gap wave 2 Finance (FI, CO and PS worktree w57): FI-135 saved reports (a report writer over the ledger), FI-009 income statement by function (functional area), FI-020 mass maintenance and copy of the account
 * assignment, FI-022 number range status and gap check. Every rule that changes data is behind a switch that is off by default; the reports read and change nothing. No statutory value ships.
 */
public final class FiW2 {
    private FiW2() {}

    public static final String REPORT_DEF = "FI_REPORT_DEF", FUNCTIONAL_AREA_MAP = "FUNCTIONAL_AREA_MAP";
    public static final String[] GROUP_BY = {"ACCOUNT", "MONTH", "PROFIT_CENTRE", "SEGMENT", "COST_CENTRE", "PROJECT", "WBS"};
    public static final String[] MEASURES = {"NET_DEBIT", "NET_CREDIT", "DEBIT", "CREDIT"};

    /** FI-020: with this on, the mass change of accounts and the copy of account assignments to another company code are carried out (off: they show a preview only). */
    public static final String CFG_MASS_CHANGE = "fi.account.mass_change_enabled";

    /** FI-093: with this on, the import of a bank statement accepts an MT940 or CAMT.053 file as the statement text (approval A-28 allowed the MT940 parser) and turns it into the statement lines; its opening and closing balance must equal the ones keyed on the document. Off: only the bank-neutral CSV. */
    public static final String CFG_STRUCTURED_IMPORT = "fi.bank.structured_import";
    /** FI-094: with this on, statement lines that a BANK_POSTING_RULE names (bank charges, interest) can be posted as a journal from the statement. Off: lines are only matched or parked, as before. */
    public static final String CFG_POSTING_RULES = "fi.bank.posting_rules_enabled";
    /** FI-081: payment differences on a customer receipt. Off by default; the two limits (minor units) are policy and ship as 0, which refuses. */
    public static final String CFG_PAYMENT_DIFFERENCES = "fi.ar.payment_differences", CFG_DIFFERENCE_TOLERANCE = "fi.ar.difference_tolerance_minor", CFG_BANK_CHARGE_MAX = "fi.ar.bank_charge_max_minor";

    /** FI-076: customer invoice without a sales order (interest, reimbursements, one-off services). Off by default; no tax is computed or typed: taxable supplies are invoiced from Sales. */
    public static final String CUSTINVOICE = "CUSTINVOICE", INCOME_CATEGORY = "FI_INCOME_CATEGORY", CFG_MANUAL_INVOICE = "fi.ar.manual_invoice_enabled", SRC_CUSTINVOICE = "FI_CUSTINVOICE";
    /** FI-088: interest on overdue customer items. The annual rate, the grace days and the day basis are policy and ship unset (rate 0 refuses). Computation only; an invoice is created as a draft on request. */
    public static final String CFG_OVERDUE_BP = "fi.ar.overdue_interest_bp", CFG_OVERDUE_GRACE = "fi.ar.overdue_grace_days", CFG_OVERDUE_BASIS = "fi.ar.overdue_day_basis";
    public static final String P_OVERDUE_INTEREST = "fi.overdueinterest.read", P_OVERDUE_INTEREST_INVOICE = "fi.overdueinterest.invoice";
    /** FI-050: expected credit loss on receivables by a provision matrix on days past due. The rates are policy (a chartered accountant signs them) and none ship; the two accounts ship unset. */
    public static final String ECL_RATE = "FI_ECL_RATE", CFG_ECL_ENABLED = "fi.ecl.enabled", CFG_ECL_EXPENSE = "fi.ecl.expense_account", CFG_ECL_ALLOWANCE = "fi.ecl.allowance_account";
    public static final String P_ECL_READ = "fi.ecl.read", P_ECL_POST = "fi.ecl.post";
    /** FI-045: clearing of old GR/IR balances. Off by default; the accounts and the age ship unset (policy: where the difference goes, how old). */
    public static final String GRIR_CLEARING = "FI_GRIR_CLEARING", CFG_GRIR_ENABLED = "fi.grir.clearing_enabled", CFG_GRIR_ACCOUNT = "fi.grir.clearing_account", CFG_GRIR_OFFSET = "fi.grir.offset_account", CFG_GRIR_MIN_AGE = "fi.grir.min_age_days";
    public static final String P_GRIR_READ = "fi.grirproposal.read", P_GRIR_POST = "fi.grirproposal.post";
    /** FI-139: a pack of saved reports run together. FI-118: group assets and the list of low-value assets (limit is policy, 0 = refused). */
    public static final String REPORT_PACK = "FI_REPORT_PACK", ASSET_GROUP = "FI_ASSET_GROUP", CFG_LOW_VALUE_LIMIT = "fi.asset.low_value_limit";
    public static final String P_ASSET_GROUPS = "fi.assetgroups.read";
    public static final String ASSET_COUNT = "FI_ASSET_COUNT";
    public static final String BANK_POSTING_RULE = "BANK_POSTING_RULE";
    public static final String P_BANK_POST_RULES = "fi.bankstmt.postrules";

    public static final String P_REPORT_RUN = "fi.reportwriter.run", P_FUNCTION_PNL = "fi.functionalstatement.read", P_MASS_CHANGE = "fi.account.massupdate", P_NUMBER_RANGES = "fi.numberranges.read", P_ASSET_INVENTORY = "fi.assetinventory.read";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_REPORT_RUN, "Run a saved report (FI_REPORT_DEF) over the ledger for a company code and period, and download it as CSV"),
                new PermissionDef(P_FUNCTION_PNL, "View the income statement by function (cost of sales, selling, administration) from the functional area map"),
                new PermissionDef(P_MASS_CHANGE, "Preview and, while fi.account.mass_change_enabled is on, carry out a mass change of accounts and the copy of account assignments to another company code"),
                new PermissionDef(P_OVERDUE_INTEREST, "View the interest on overdue customer items at the configured rate (computation only)"),
                new PermissionDef(P_OVERDUE_INTEREST_INVOICE, "Create draft customer invoices for the interest on overdue items"),
                new PermissionDef(P_ECL_READ, "View the expected credit loss on receivables by the provision matrix"),
                new PermissionDef(P_ECL_POST, "Post the true-up of the loss allowance for receivables to the ledger"),
                new PermissionDef(P_GRIR_READ, "View the GR/IR balances that are old enough to clear and the proposal"),
                new PermissionDef(P_GRIR_POST, "Post the clearing of old GR/IR balances to the offset account"),
                new PermissionDef(P_ASSET_GROUPS, "View group assets with their members and totals, and the assets below the low-value limit"),
                new PermissionDef(P_ASSET_INVENTORY, "View a physical inventory of fixed assets: counted, not counted, missing and damaged assets, and counted locations that differ from the register"),
                new PermissionDef(P_NUMBER_RANGES, "View the journal number ranges of a company code and the gaps in them"));
    }

    public static List<DocType> docTypes() {
        return List.of(DocType.of("fi", CUSTINVOICE, "Customer invoice without sales order").prefix("CI").statuses("DRAFT", "POSTED", "REVERSED", "CANCELLED").editable("DRAFT")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("customer", "Customer", Type.PARTNER, true)).field(new Field("docDate", "Invoice and posting date", Type.DATE, true))
                .field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true)).field(new Field("reference", "Reference printed on the invoice", Type.TEXT, false))
                .field(Field.enumOf("taxTreatment", "Tax treatment (taxable supplies are invoiced from Sales)", true, "EXEMPT", "OUT_OF_SCOPE", "NIL_RATED")).field(new Field("fiNumber", "Accounting document (set by the system)", Type.TEXT, false))
                .line(Field.ref("category", "Income category (the account comes from account determination)", true, INCOME_CATEGORY)).line(new Field("description", "Description", Type.TEXT, false)).line(new Field("net", "Amount (minor units)", Type.MONEY, true))
                .partner("customer", "CUSTOMER")
                .transition(new Transition("post", "Post", List.of("DRAFT"), "POSTED", "fi.custinvoice.post", true))
                .transition(new Transition("reverse", "Reverse", List.of("POSTED"), "REVERSED", "fi.custinvoice.post", false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", "fi.custinvoice.update")).build());
    }

    public static List<RefKind> refKinds() {
        return List.of(
                new RefKind("fi", REPORT_DEF, "Saved report (FI-135): the accounts it covers (codes and ranges, separated by commas, for example 400000-499999,510100), how the rows are grouped (account, month or a ledger dimension) and what is measured. Run on the report writer page for a company code and period; none ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("accounts", "Accounts: codes or ranges separated by commas, for example 400000-499999,510100", Type.TEXT, true), Field.enumOf("groupBy", "Rows by", true, GROUP_BY),
                                Field.enumOf("measure", "Measure", true, MEASURES), Field.enumOf("ledger", "Ledger (blank = IND_AS)", false, "IND_AS", "US_GAAP")), "reportdef"),
                new RefKind("fi", BANK_POSTING_RULE, "Bank statement posting rule (FI-094): an open statement line whose text contains the phrase, in the direction given, is posted as a journal between the statement's bank account and the counter account (a bank charge to an expense account, interest received to an income account). Used only while fi.bank.posting_rules_enabled is on; none ship",
                        List.of(new Field("phrase", "Text the line contains (not case sensitive)", Type.TEXT, true), Field.enumOf("direction", "Direction of the line", true, "OUT", "IN"), new Field("counterAccount", "Counter account (a postable G/L account that is not a reconciliation account)", Type.TEXT, true),
                                new Field("companyCode", "Company code (blank = every company)", Type.TEXT, false), new Field("costCentre", "Cost centre of the expense (blank = none; kept only while ledger dimensions are on)", Type.TEXT, false), new Field("text", "Text of the journal (blank = the line text)", Type.TEXT, false)), "bankpostingrule"),
                new RefKind("fi", INCOME_CATEGORY, "Income categories of customer invoices without a sales order (interest, reimbursement, one-off service); the G/L account is set per category in account determination (event SALES_BILLING, key REVENUE, material group = the code). None ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("description", "Description", Type.TEXT, false)), "incomecategory"),
                new RefKind("fi", ECL_RATE, "Provision matrix row (FI-050): for a company code, the loss rate in basis points for customer items that are between from and to days past due (a negative or zero from covers items not yet due). The rates are an accounting policy: none ship. Rows of a company must not overlap",
                        List.of(new Field("companyCode", "Company code", Type.TEXT, true), new Field("daysFrom", "From days past due (inclusive; 0 or below includes not yet due)", Type.NUMBER, true), new Field("daysTo", "To days past due (inclusive; 99999 for no upper limit)", Type.NUMBER, true), new Field("rateBp", "Expected loss in basis points of the open amount (0 to 10000)", Type.NUMBER, true)), "eclrate"),
                new RefKind("fi", GRIR_CLEARING, "A GR/IR balance line that was cleared by a journal (FI-045): purchase order, line, amount and the journal. Written by the system when the clearing is posted; keeps a line from being cleared twice",
                        List.of(new Field("po", "Purchase order", Type.TEXT, true), new Field("poLine", "Order line", Type.NUMBER, true), new Field("amount", "Amount cleared (minor units)", Type.NUMBER, true), new Field("journal", "Journal number", Type.TEXT, true), new Field("asOf", "As-of date of the proposal", Type.DATE, true)), "grirclearing"),
                new RefKind("fi", REPORT_PACK, "Report pack (FI-139): a named list of saved reports (FI_REPORT_DEF codes, separated by commas) that are run and downloaded together for a period. None ship",
                        List.of(new Field("name", "Name (for example Monthly management pack)", Type.TEXT, true), new Field("reports", "Saved report codes, separated by commas, in order", Type.TEXT, true)), "reportpack"),
                new RefKind("fi", ASSET_GROUP, "Group asset (FI-118): a named group of fixed assets (asset numbers separated by commas) that is reported together with the total cost. Assets stay separate in the books. None ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("companyCode", "Company code", Type.TEXT, true), new Field("assets", "Asset numbers, separated by commas", Type.TEXT, true)), "assetgroup"),
                new RefKind("fi", ASSET_COUNT, "Count of one fixed asset in a physical inventory (FI-116): which inventory, the asset, what was found (found, missing, damaged), where, when and by whom. Counting changes nothing in the books; the inventory report lists what is not counted, missing or somewhere else. None ship",
                        List.of(new Field("inventory", "Inventory (name of the count, for example 2026-03-31)", Type.TEXT, true), new Field("companyCode", "Company code", Type.TEXT, true), new Field("asset", "Fixed asset number (FA-...)", Type.TEXT, true),
                                Field.enumOf("result", "Result of the count", true, "FOUND", "MISSING", "DAMAGED"), new Field("location", "Where it was found (plant or place)", Type.TEXT, false), new Field("countedOn", "Counted on", Type.DATE, true), new Field("countedBy", "Counted by", Type.TEXT, false)), "assetcount"),
                new RefKind("fi", FUNCTIONAL_AREA_MAP, "Functional area map (FI-009): the accounts from the first to the last belong to a function (for example COST_OF_SALES, SELLING, ADMIN, RESEARCH). The income statement by function groups the expense accounts by it; ranges of active rows may not overlap. None ship",
                        List.of(new Field("accountFrom", "First account", Type.TEXT, true), new Field("accountTo", "Last account", Type.TEXT, true), new Field("functionalArea", "Function (code)", Type.TEXT, true), new Field("label", "Label shown on the statement", Type.TEXT, true)), "functionalarea"));
    }
}
