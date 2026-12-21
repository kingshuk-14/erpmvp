package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import org.springframework.stereotype.Component;

/** Fixed-asset document types (FI-004) and the asset-class configuration. */
@Component
public class FiDocTypes implements DocTypeProvider {
    public static final String MODULE = "fi";
    public static final String ASSET = "ASSET";
    public static final String DEPRUN = "DEPRUN";
    public static final String PAYRUN = "PAYRUN";
    public static final String PAYRUN_PROPOSE = "fi.payrun.propose", PAYRUN_POST = "fi.payrun.post";
    public static final String ASSET_CLASS = "ASSET_CLASS";
    public static final String CUSTRECEIPT = "CUSTRECEIPT", DUNNINGRUN = "DUNNINGRUN", DUNNING_PROCEDURE = "DUNNING_PROCEDURE", DUNNING_LEVEL = "DUNNING_LEVEL";
    public static final String CUSTRECEIPT_POST = "fi.custreceipt.post", CUSTRECEIPT_APPLY = "fi.custreceipt.apply", DUNNING_PROPOSE = "fi.dunningrun.propose", DUNNING_ISSUE = "fi.dunningrun.issue";
    public static final String VENDOR_BLOCK = "VENDOR_BLOCK", INVOICE_BLOCK = "INVOICE_BLOCK", VENDSTMT = "VENDSTMT";
    /** FI-003: dunning blocks. DUNNING_BLOCK: code = customer number; DUNNING_ITEM_BLOCK: code = accounting document number of the customer invoice with / written as -. */
    public static final String DUNNING_BLOCK = "DUNNING_BLOCK", DUNNING_ITEM_BLOCK = "DUNNING_ITEM_BLOCK";
    public static final String VENDSTMT_READ = "fi.vendstmt.read", VENDSTMT_COMPARE = "fi.vendstmt.compare", VENDSTMT_CLOSE = "fi.vendstmt.close";
    public static final String PARKJV = "PARKJV", PARKJV_POST = "fi.parkjv.post";
    public static final String CLOSERUN = "CLOSERUN", CLOSE_TASK = "CLOSE_TASK", REPORT_PACK = "REPORT_PACK", ACCRUAL_TEMPLATE = "ACCRUAL_TEMPLATE";
    public static final String CLOSERUN_RUN = "fi.closerun.run", CLOSERUN_OVERRIDE = "fi.closerun.override";
    public static final String BANKSTMT = "BANKSTMT";
    public static final String BANKSTMT_READ = "fi.bankstmt.read", BANKSTMT_IMPORT = "fi.bankstmt.import", BANKSTMT_MATCH = "fi.bankstmt.match", BANKSTMT_RECONCILE = "fi.bankstmt.reconcile";
    public static final String[] METHODS = {"STRAIGHT_LINE", "DECLINING_BALANCE"};
    public static final String CAPITALISE = "fi.asset.capitalise", DISPOSE = "fi.asset.dispose", REVALUE = "fi.asset.revalue", DEPRECIATE = "fi.asset.depreciate";

    @Override
    public List<DocType> docTypes() {
        DocType asset = DocType.of(MODULE, ASSET, "Fixed asset").prefix("FA")
                .statuses("DRAFT", "ACTIVE", "DISPOSED").editable("DRAFT")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.ref("assetClass", "Asset class", true, ASSET_CLASS))
                .field(new Field("description", "Description", Type.TEXT, true)).field(new Field("acquisitionDate", "Acquisition date", Type.DATE, true))
                .field(new Field("currency", "Currency (must be the company currency)", Type.CURRENCY, true))
                .field(new Field("acquisitionCost", "Acquisition cost (minor units)", Type.MONEY, true)).field(new Field("residualValue", "Residual value (minor units)", Type.MONEY, false))
                .field(Field.enumOf("method", "Book 1 method (default from class)", false, METHODS)).field(new Field("lifeMonths", "Book 1 useful life (months)", Type.NUMBER, false))
                .field(new Field("rateBp", "Book 1 declining-balance rate (basis points per year)", Type.NUMBER, false))
                .field(Field.enumOf("method2", "Book 2 method (US GAAP, tracked in the sub-ledger only)", false, METHODS)).field(new Field("lifeMonths2", "Book 2 useful life (months)", Type.NUMBER, false))
                .field(new Field("rateBp2", "Book 2 declining-balance rate (basis points per year)", Type.NUMBER, false))
                .field(new Field("plant", "Plant", Type.PLANT, false)).field(new Field("costCenter", "Cost centre", Type.TEXT, false))
                .amount("acquisitionCost").date("acquisitionDate").plant("plant")
                .transition(new Transition("capitalise", "Capitalise", List.of("DRAFT"), "ACTIVE", CAPITALISE))
                .transition(new Transition("revalue", "Revalue", List.of("ACTIVE"), "ACTIVE", REVALUE, false,
                        List.of(new Field("newGrossValue", "New gross value (minor units)", Type.MONEY, true), new Field("revaluationDate", "Revaluation date", Type.DATE, true))))
                .transition(new Transition("dispose", "Dispose", List.of("ACTIVE"), "DISPOSED", DISPOSE, false,
                        List.of(new Field("disposalDate", "Disposal date", Type.DATE, true), new Field("proceeds", "Sale proceeds (minor units, 0 = scrapped)", Type.MONEY, true))))
                .build();
        DocType run = DocType.of(MODULE, DEPRUN, "Depreciation run").prefix("DR")
                .statuses("DRAFT", "POSTED").editable("DRAFT")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("period", "Period (YYYY-MM)", Type.TEXT, true))
                .field(new Field("postingDate", "Posting date", Type.DATE, true)).date("postingDate")
                .transition(new Transition("post", "Post", List.of("DRAFT"), "POSTED", DEPRECIATE)).build();
        DocType pay = DocType.of(MODULE, PAYRUN, "Payment run").prefix("PY")
                .statuses("DRAFT", "PROPOSED", "POSTED", "CANCELLED", "REVERSED").editable("DRAFT")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("dueUntil", "Pay everything due up to (date)", Type.DATE, true))
                .field(new Field("postingDate", "Payment date", Type.DATE, true)).field(new Field("vendor", "Only this vendor (blank = all)", Type.PARTNER, false)).date("postingDate")
                .transition(new Transition("propose", "Propose payments", List.of("DRAFT"), "PROPOSED", PAYRUN_PROPOSE))
                .transition(new Transition("exclude", "Exclude a vendor", List.of("PROPOSED"), "PROPOSED", PAYRUN_PROPOSE, false, List.of(new Field("vendor", "Vendor", Type.PARTNER, true))))
                .transition(new Transition("post", "Post payments and clear invoices", List.of("PROPOSED"), "POSTED", PAYRUN_POST, true))
                .transition(new Transition("reverse", "Reverse the posted run (payments, clearing and withholding)", List.of("POSTED"), "REVERSED", FiTds.P_PAYRUN_REVERSE, false,
                        List.of(new Field("reason", "Reason (required)", Type.TEXT, true))))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "PROPOSED"), "CANCELLED", PAYRUN_PROPOSE)).build();
        DocType rec = DocType.of(MODULE, CUSTRECEIPT, "Customer receipt (cash application)").prefix("CR").statuses("DRAFT", "POSTED", "CANCELLED").editable("DRAFT")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("customer", "Customer", Type.PARTNER, true))
                .field(new Field("postingDate", "Receipt date", Type.DATE, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                .field(new Field("rate", "Exchange rate of the receipt date (company-currency units per 1 unit of the receipt currency; RBI reference rate, type M). Blank = the rate in Master data > Exchange rates", Type.TEXT, false))
                .field(new Field("amount", "Amount received (minor units)", Type.MONEY, true)).field(new Field("bankReference", "Bank reference / remittance text", Type.TEXT, false))
                .amount("amount").partner("customer", "CUSTOMER").date("postingDate")
                .transition(new Transition("post", "Post receipt", List.of("DRAFT"), "POSTED", CUSTRECEIPT_POST))
                .transition(new Transition("apply", "Apply to invoices", List.of("POSTED"), "POSTED", CUSTRECEIPT_APPLY, false,
                        List.of(new Field("documents", "FI document numbers to clear (comma separated; blank = oldest invoices first)", Type.TEXT, false))))
                .transition(new Transition("apply_difference", "Apply with a difference (small difference or bank charge; fi.ar.payment_differences)", List.of("POSTED"), "POSTED", CUSTRECEIPT_APPLY, false,
                        List.of(new Field("documents", "FI document numbers to clear (comma separated)", Type.TEXT, true), Field.enumOf("reason", "Why the invoices were paid short", true, "SMALL_DIFFERENCE", "BANK_CHARGE"))))
                .transition(new Transition("autoapply", "Apply automatically (policy permitting)", List.of("POSTED"), "POSTED", CUSTRECEIPT_APPLY))
                .transition(new Transition("unapply", "Reverse the last TDS application", List.of("POSTED"), "POSTED", FiTds.P_UNAPPLY, false,
                        List.of(new Field("reason", "Reason (required)", Type.TEXT, true))))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", CUSTRECEIPT_POST)).build();
        DocType dun = DocType.of(MODULE, DUNNINGRUN, "Dunning run (proposal)").prefix("DN").statuses("DRAFT", "PROPOSED", "ISSUED", "CANCELLED").editable("DRAFT")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.ref("procedure", "Dunning procedure", true, DUNNING_PROCEDURE))
                .field(new Field("runDate", "Run date", Type.DATE, true)).date("runDate").currency(null)
                .transition(new Transition("propose", "Propose notices", List.of("DRAFT", "PROPOSED"), "PROPOSED", DUNNING_PROPOSE))
                .transition(new Transition("issue", "Mark as issued", List.of("PROPOSED"), "ISSUED", DUNNING_ISSUE))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "PROPOSED"), "CANCELLED", DUNNING_PROPOSE)).build();
        DocType bank = DocType.of(MODULE, BANKSTMT, "Bank statement (import and reconciliation)").prefix("BS").statuses("DRAFT", "IMPORTED", "RECONCILED", "CANCELLED").editable("DRAFT")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("bankAccount", "Bank account (G/L account of the bank)", Type.TEXT, true))
                .field(new Field("statementDate", "Statement date", Type.DATE, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                .field(new Field("openingBalance", "Opening balance (minor units, signed)", Type.NUMBER, true)).field(new Field("closingBalance", "Closing balance (minor units, signed)", Type.NUMBER, true))
                .field(new Field("statementText", "Statement lines, one per row: date,reference,description,amount (YYYY-MM-DD; amount signed in major units, money in positive)", Type.TEXTAREA, true))
                .date("statementDate")
                .transition(new Transition("import", "Import lines", List.of("DRAFT"), "IMPORTED", BANKSTMT_IMPORT))
                .transition(new Transition("automatch", "Match automatically", List.of("IMPORTED"), "IMPORTED", BANKSTMT_MATCH))
                .transition(new Transition("post_rules", "Post open lines by bank posting rules (fi.bank.posting_rules_enabled)", List.of("IMPORTED"), "IMPORTED", FiW2.P_BANK_POST_RULES))
                .transition(new Transition("match", "Match a line by hand", List.of("IMPORTED"), "IMPORTED", BANKSTMT_MATCH, false,
                        List.of(new Field("line", "Statement line number", Type.NUMBER, true), new Field("item", "Book item (e.g. CUSTRECEIPT:CR-000001 or PAYRUN:PY-000001/VENDOR)", Type.TEXT, true))))
                .transition(new Transition("clear", "Clear a line against several book items (fi.bank.gl_item_matching)", List.of("IMPORTED"), "IMPORTED", BANKSTMT_MATCH, false,
                        List.of(new Field("line", "Statement line number", Type.NUMBER, true), new Field("items", "Book items, separated by commas (their amounts must add up to the line)", Type.TEXT, true))))
                .transition(new Transition("unmatch", "Undo a match or park", List.of("IMPORTED"), "IMPORTED", BANKSTMT_MATCH, false, List.of(new Field("line", "Statement line number", Type.NUMBER, true))))
                .transition(new Transition("park", "Park a line with a reason", List.of("IMPORTED"), "IMPORTED", BANKSTMT_MATCH, false,
                        List.of(new Field("line", "Statement line number", Type.NUMBER, true), new Field("reason", "Why there is no book document yet", Type.TEXT, true))))
                .transition(new Transition("reconcile", "Mark reconciled", List.of("IMPORTED"), "RECONCILED", BANKSTMT_RECONCILE))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", BANKSTMT_IMPORT)).build();
        DocType vs = DocType.of(MODULE, VENDSTMT, "Vendor statement reconciliation").prefix("VS").statuses("DRAFT", "COMPARED", "CLOSED", "CANCELLED").editable("DRAFT")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("vendor", "Vendor", Type.PARTNER, true))
                .field(new Field("statementDate", "Statement date", Type.DATE, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                .field(new Field("statementText", "Open items on the vendor's statement, one per row: invoice or document reference,date,amount (amount in major units, what the vendor says is still open; credits negative)", Type.TEXTAREA, true))
                .partner("vendor", "VENDOR").date("statementDate")
                .transition(new Transition("compare", "Compare with our open items", List.of("DRAFT", "COMPARED"), "COMPARED", VENDSTMT_COMPARE))
                .transition(new Transition("close", "Close", List.of("COMPARED"), "CLOSED", VENDSTMT_CLOSE))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "COMPARED"), "CANCELLED", VENDSTMT_COMPARE)).build();
        DocType jv = DocType.of(MODULE, PARKJV, "Parked journal (maker-checker)").prefix("PJ").statuses("DRAFT", "POSTED", "CANCELLED").editable("DRAFT")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("postingDate", "Posting date", Type.DATE, true))
                .field(new Field("narration", "Narration (for a reversal: the reason)", Type.TEXT, true))
                .field(new Field("linesText", "Lines, one per row: account,debit,credit,memo,partner[,costCentre,profitCentre,segment,project,wbs] (minor units; the dimensions are optional and used only when fi.ledger.dimensions.enabled is on; leave empty for a reversal)", Type.TEXTAREA, false))
                .field(new Field("reverseOf", "Reverse this entry number instead of posting lines (optional)", Type.TEXT, false)).date("postingDate")
                .transition(new Transition("post", "Post (second person)", List.of("DRAFT"), "POSTED", PARKJV_POST, true))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", PARKJV_POST)).build();
        DocType close = DocType.of(MODULE, CLOSERUN, "Period-end close checklist").prefix("CL").statuses("DRAFT", "IN_PROGRESS", "CLOSED", "CANCELLED").editable("DRAFT")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("period", "Period (YYYY-MM)", Type.TEXT, true)).currency(null)
                .transition(new Transition("start", "Start (build the checklist)", List.of("DRAFT"), "IN_PROGRESS", CLOSERUN_RUN))
                .transition(new Transition("checks", "Run the automatic checks", List.of("IN_PROGRESS"), "IN_PROGRESS", CLOSERUN_RUN))
                .transition(new Transition("accruals", "Post accrual and deferral journals", List.of("IN_PROGRESS"), "IN_PROGRESS", CLOSERUN_RUN))
                .transition(new Transition("signoff", "Sign off a manual task", List.of("IN_PROGRESS"), "IN_PROGRESS", CLOSERUN_RUN, false,
                        List.of(new Field("task", "Task number", Type.NUMBER, true), Field.enumOf("result", "Result (default DONE)", false, "DONE", "SKIPPED"), new Field("note", "Note (required to skip)", Type.TEXT, false))))
                .transition(new Transition("close", "Close the period", List.of("IN_PROGRESS"), "CLOSED", CLOSERUN_RUN))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "IN_PROGRESS"), "CANCELLED", CLOSERUN_RUN)).build();
        List<DocType> all = new java.util.ArrayList<>(List.of(asset, run, pay, rec, dun, bank, vs, jv, close));
        all.addAll(FiExtTypes.docTypes());
        all.addAll(FiTaxTypes.docTypes());
        all.addAll(FiTdsTypes.docTypes());
        all.addAll(FiA1Types.docTypes());
        all.addAll(FiB1Types.docTypes());
        all.addAll(FiB2Types.docTypes());
        all.addAll(FiA2PayTypes.docTypes());
        all.addAll(FiW2.docTypes());
        all.addAll(FiW3.docTypes());   // gap wave 3
        return all;
    }

    @Override
    public List<RefKind> refKinds() {
        List<RefKind> all = new java.util.ArrayList<>(FiExtTypes.refKinds());
        all.addAll(FiTaxTypes.refKinds());
        all.addAll(FiTdsTypes.refKinds());
        all.addAll(FiA1Types.refKinds());
        all.addAll(FiA2PayTypes.refKinds());
        all.addAll(FiLedgerDimTypes.refKinds());
        all.addAll(FiGstTypes.refKinds());
        all.addAll(FiB1Types.refKinds());
        all.addAll(FiW1.refKinds());   // gap wave 1
        all.addAll(FiW2.refKinds());   // gap wave 2
        all.addAll(FiW3.refKinds());   // gap wave 3
        all.addAll(FiB2Types.refKinds());
        all.addAll(coreRefKinds());
        return all;
    }

    private List<RefKind> coreRefKinds() {
        return List.of(new RefKind(MODULE, CLOSE_TASK, "Period-end close tasks (the checklist of every close; leave the company empty for all companies)",
                        List.of(new Field("name", "Task", Type.TEXT, true), new Field("companyCode", "Company code (empty = all)", Type.TEXT, false), new Field("sequence", "Order", Type.NUMBER, false),
                                Field.enumOf("kind", "Kind", true, "AUTO", "MANUAL"), Field.enumOf("check", "Automatic check", false, "TRIAL_BALANCE_BALANCED", "SUBLEDGER_RECONCILED", "NO_PARKED_JOURNALS", "FX_REVALUED", "DEPRECIATION_POSTED", "CO_RUNS_COMPLETE"),
                                new Field("owner", "Owner (user name; empty = anyone with the permission)", Type.TEXT, false)), "closetask"),
                new RefKind(MODULE, REPORT_PACK, "Country report packs (structure only: which statements, framework and comparatives a country or company reports; no statutory content is shipped)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("country", "Country (ISO code)", Type.TEXT, true), Field.enumOf("framework", "Reporting framework", true, "IND_AS", "US_GAAP"),
                                new Field("statements", "Statements, comma separated (INCOME_STATEMENT, BALANCE_SHEET, CASH_FLOW)", Type.TEXT, true),
                                Field.enumOf("comparative", "Show prior-year comparatives", true, "YES", "NO"), new Field("companyCodes", "Company codes, comma separated (empty = all)", Type.TEXT, false)), "reportpack"),
                new RefKind(MODULE, ACCRUAL_TEMPLATE, "Accrual, deferral and recurring journal templates posted by the period-end close (accounts and amounts are yours; nothing statutory)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("companyCode", "Company code (empty = all)", Type.TEXT, false), Field.enumOf("kind", "Kind", true, "ACCRUAL", "DEFERRAL", "RECURRING"),
                                new Field("debitAccount", "Debit account", Type.TEXT, true), new Field("creditAccount", "Credit account", Type.TEXT, true), new Field("amount", "Amount per period (minor units; the fixed amount, needed for method FIXED)", Type.MONEY, false),
                                Field.enumOf("autoReverse", "Reverse on the first day of the next period", true, "YES", "NO"), new Field("narration", "Narration", Type.TEXT, false),
                                Field.enumOf("interval", "Interval of the runs (blank = MONTHLY; used with the first period)", false, "MONTHLY", "QUARTERLY", "HALF_YEARLY", "YEARLY"), new Field("firstPeriod", "First period (YYYY-MM; blank = every period)", Type.TEXT, false), new Field("lastPeriod", "Last period (YYYY-MM; blank = no end)", Type.TEXT, false),
                                Field.enumOf("method", "Amount method (blank = FIXED): FIXED, PERCENT_OF_ACCOUNT (a percentage of the net movement of a base account in the period) or SPREAD (a total spread over the runs)", false, "FIXED", "PERCENT_OF_ACCOUNT", "SPREAD"),
                                new Field("basisAccount", "Base account (PERCENT_OF_ACCOUNT)", Type.TEXT, false), new Field("percentBp", "Percentage in basis points of the base movement (PERCENT_OF_ACCOUNT; 250 = 2.5%)", Type.NUMBER, false),
                                new Field("totalAmount", "Total to spread (SPREAD; minor units)", Type.MONEY, false), new Field("costObject", "Cost object the accrual belongs to (cost centre or project; written on the journal and used by the accrual report)", Type.TEXT, false)), "accrualtemplate"),
                new RefKind(MODULE, VENDOR_BLOCK, "Vendor payment blocks (code = vendor number; an active block keeps the vendor out of payment runs)",
                        List.of(new Field("reason", "Reason for the block", Type.TEXT, true)), "vendorblock"),
                new RefKind(MODULE, INVOICE_BLOCK, "Invoice payment blocks (code = accounting document number of the vendor invoice with / written as -, e.g. JV-26-27-000002; an active block keeps that invoice out of payment runs)",
                        List.of(new Field("reason", "Reason for the block", Type.TEXT, true)), "invoiceblock"),
                new RefKind(MODULE, DUNNING_BLOCK, "Customer dunning blocks (code = customer number; an active block keeps the whole customer out of dunning runs; set Blocked until to let it lapse on its own)",
                        List.of(new Field("reason", "Reason for the block (for example a dispute or a payment promise)", Type.TEXT, true), new Field("blockedUntil", "Blocked until (date, optional; empty = until switched off)", Type.DATE, false)), "dunningblock"),
                new RefKind(MODULE, DUNNING_ITEM_BLOCK, "Invoice dunning blocks (code = accounting document number of the customer invoice with / written as -, e.g. JV-26-27-000002; an active block keeps that invoice out of dunning runs)",
                        List.of(new Field("reason", "Reason for the block", Type.TEXT, true), new Field("blockedUntil", "Blocked until (date, optional; empty = until switched off)", Type.DATE, false)), "dunningitemblock"),
                new RefKind(MODULE, DUNNING_PROCEDURE, "Dunning procedures (structure only: no statutory text, no fees are posted)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("description", "Description", Type.TEXT, false)), "dunningprocedure"),
                new RefKind(MODULE, DUNNING_LEVEL, "Dunning levels (days overdue, minimum balance, optional fee and notice text you supply)",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.ref("procedure", "Dunning procedure", true, DUNNING_PROCEDURE), new Field("level", "Level number (1 = first)", Type.NUMBER, true),
                                new Field("daysOverdue", "Days overdue from which the level applies", Type.NUMBER, true), new Field("minBalance", "Minimum overdue balance (minor units)", Type.MONEY, false),
                                new Field("fee", "Dunning fee recorded on the notice (minor units; not posted)", Type.MONEY, false), new Field("noticeText", "Notice text (your own wording)", Type.TEXTAREA, false),
                        new Field("interestBp", "Interest rate for this level, basis points a year, recorded on the notice when fi.dunning.compute_interest is on (you supply the rate; nothing ships; not posted)", Type.NUMBER, false),
                        new Field("minDaysSincePrevious", "Days that must pass after the previous notice before this level is issued (used when fi.dunning.carry_level is on)", Type.NUMBER, false)), "dunninglevel"),
                new RefKind(MODULE, ASSET_CLASS, "Asset classes (defaults for depreciation; account determination uses the class as material group)",
                List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("defaultMethod", "Default method", false, METHODS),
                        new Field("defaultLifeMonths", "Default useful life (months)", Type.NUMBER, false),
                        new Field("defaultRateBp", "Default declining-balance rate (basis points per year)", Type.NUMBER, false),
                        new Field("residualBp", "Book 1 residual value as basis points of cost (500 = 5%); 0 for a leasehold improvement", Type.NUMBER, false),
                        new Field("book2BlockRateBp", "Book 2 (Income-tax) block rate, basis points per year, written-down-value; book 2 never posts to the ledger", Type.NUMBER, false),
                        Field.enumOf("lifeBasis", "Life basis", false, "FIXED", "SHORTER_OF_LEASE_AND_LIFE"),
                        new Field("ownedOnly", "Only for owned property (building)", Type.BOOL, false),
                        new Field("effectiveFrom", "Rates effective from", Type.DATE, false), new Field("effectiveTo", "Rates effective to (blank = open)", Type.DATE, false),
                        new Field("signOffName", "Signed off by (name; blank until the CA signs)", Type.TEXT, false), new Field("signOffMembership", "Membership number of the signing accountant (blank until signed)", Type.TEXT, false),
                        new Field("signOffDate", "Signed off on (blank until signed)", Type.DATE, false)), "assetclass"));
    }

    @Override
    public List<RefSeed> demoReferenceData() {
        return List.of(new RefSeed(DUNNING_PROCEDURE, "STD", java.util.Map.of("name", "Standard three-level procedure (demo)")),
                new RefSeed(DUNNING_LEVEL, "STD1", java.util.Map.of("name", "Reminder (demo)", "procedure", "STD", "level", 1L, "daysOverdue", 7L)),
                new RefSeed(DUNNING_LEVEL, "STD2", java.util.Map.of("name", "Second notice (demo)", "procedure", "STD", "level", 2L, "daysOverdue", 21L)),
                new RefSeed(DUNNING_LEVEL, "STD3", java.util.Map.of("name", "Final notice (demo)", "procedure", "STD", "level", 3L, "daysOverdue", 45L)),
                new RefSeed(ASSET_CLASS, "MACH", java.util.Map.of("name", "Plant and machinery (demo)", "defaultMethod", "STRAIGHT_LINE", "defaultLifeMonths", 120L)),
                new RefSeed(ASSET_CLASS, "IT", java.util.Map.of("name", "IT equipment (demo)", "defaultMethod", "DECLINING_BALANCE", "defaultRateBp", 4000L)));
    }
}
