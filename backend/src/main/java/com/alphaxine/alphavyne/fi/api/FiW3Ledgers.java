package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Gap wave 3, Finance, ledgers (worktree w60): FI-039 leading and non-leading ledgers, FI-040 ledger groups and accounting principles, FI-041 ledger-specific adjustments. The leading ledger (journal_entry, its hash chain
 * v1/v2/v3, its sub-ledgers) is never touched by this feature. A non-leading ledger is an additive, append-only store (record kind NLE) with its own per-(company, ledger) hash chain. No ledger, group or principle ships.
 */
public final class FiW3Ledgers {
    private FiW3Ledgers() {}

    public static final String LEDGER = "FI_LEDGER", LEDGER_GROUP = "FI_LEDGER_GROUP", PRINCIPLE = "FI_ACCOUNTING_PRINCIPLE";
    public static final String LEDGER_ADJ = "LEDGERADJ";
    public static final String ENTRY = "NLE", HEAD = "NLHEAD";
    public static final String CFG_NONLEADING = "fi.ledger.nonleading.enabled";
    /** FI-008: zero balancing of a document by profit centre and segment (not document splitting of receivable, payable, tax and bank lines). */
    public static final String CFG_ZERO_BALANCE = "fi.ledger.zerobalance.enabled", CFG_ZERO_BALANCE_ACCOUNT = "fi.ledger.zerobalance.account";
    public static final String P_ADJ_POST = "fi.ledgeradj.post", P_LEDGER_REPORT = "fi.ledgers.report", P_LEDGER_MIRROR = "fi.ledgers.mirror", P_LEDGER_VERIFY = "fi.ledgers.verify";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_LEDGER_REPORT, "View the trial balance of a non-leading ledger and compare it with the leading ledger"),
                new PermissionDef(P_LEDGER_MIRROR, "Copy the leading ledger's entries of a period into a non-leading ledger (idempotent; the leading ledger is not changed)"),
                new PermissionDef(P_LEDGER_VERIFY, "Verify the hash chain of a non-leading ledger"));
    }

    public static List<DocType> docTypes() {
        return List.of(DocType.of("fi", LEDGER_ADJ, "Ledger-specific adjustment").prefix("LA").statuses("DRAFT", "POSTED", "CANCELLED").editable("DRAFT")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.ref("ledger", "Non-leading ledger", true, LEDGER)).field(new Field("postingDate", "Posting date", Type.DATE, true)).date("postingDate")
                .field(new Field("reason", "Reason (the accounting difference this adjustment records)", Type.TEXT, true))
                .line(new Field("account", "Account (6 digits)", Type.TEXT, true)).line(new Field("debit", "Debit, minor units", Type.MONEY, false)).line(new Field("credit", "Credit, minor units", Type.MONEY, false)).line(new Field("memo", "Memo", Type.TEXT, false))
                .transition(new Transition("post", "Post to the ledger", List.of("DRAFT"), "POSTED", P_ADJ_POST, true))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", "fi." + LEDGER_ADJ.toLowerCase() + ".update")).build());
    }

    public static List<RefKind> refKinds() {
        return List.of(
                new RefKind("fi", PRINCIPLE, "Accounting principle of a ledger (FI-040), for example the group's IFRS or a tax basis. The scope says which of the leading ledger's reporting-scope entries a mirror copies (ALL, IND_AS or US_GAAP). None ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("leadingScope", "Entries of the leading ledger it takes over (ALL, IND_AS, US_GAAP)", Type.TEXT, false)), "accountingprinciples"),
                new RefKind("fi", LEDGER, "Ledger (FI-039): the leading ledger, or a non-leading ledger for parallel accounting. A non-leading ledger needs fi.ledger.nonleading.enabled. None ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("ledgerType", "LEADING or NON_LEADING", Type.TEXT, true), new Field("principle", "Accounting principle (FI_ACCOUNTING_PRINCIPLE code)", Type.TEXT, false),
                                new Field("companyCode", "Company code it belongs to (blank = every company code)", Type.TEXT, false)), "ledgers"),
                new RefKind("fi", LEDGER_GROUP, "Ledger group (FI-040): the ledgers that an area, a posting or a report treats together. A group of one ledger is allowed. None ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("ledgers", "Ledger codes, separated by commas", Type.TEXT, true)), "ledgergroups"));
    }
}
