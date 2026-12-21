package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Gap wave 3 Finance, group reporting (FI-141 extension) and cross-company postings (FI-010). Eliminations beyond the receivable and payable pairs are rows of FI_ELIM_RULE: income against expense of two
 * companies, and the investment of a parent against the equity of a subsidiary with the share held and the non-controlling interest. Everything is computed from the ledgers of the run's companies; nothing is posted
 * (approval A-405 stands); no ownership share ships. Cross-company journals (FI-010) post one entry in each company with the intercompany clearing accounts of FI_IC_CLEARING.
 */
public final class FiW3Group {
    private FiW3Group() {}

    public static final String ELIM_RULE = "FI_ELIM_RULE", IC_CLEARING = "FI_IC_CLEARING", CC_JOURNAL = "CCJOURNAL";
    public static final String CFG_ELIM = "fi.consolidation.rules.enabled", CFG_CROSS = "fi.crosscompany.enabled";
    public static final String P_ELIM_REPORT = "fi.consolidation.extended", P_CC_POST = "fi.ccjournal.post";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_ELIM_REPORT, "View the consolidated trial balance of an elimination run with the rule-based eliminations (income against expense, investment against equity with non-controlling interest); nothing is posted"));
    }

    public static List<DocType> docTypes() {
        return List.of(DocType.of("fi", CC_JOURNAL, "Cross-company journal").prefix("XC").statuses("DRAFT", "POSTED", "CANCELLED").editable("DRAFT")
                .field(new Field("companyCode", "Company code (initiating)", Type.COMPANY, true)).field(new Field("partnerCompany", "Other company code", Type.TEXT, true)).field(new Field("postingDate", "Posting date", Type.DATE, true)).date("postingDate")
                .field(new Field("currency", "Currency (the local currency of both companies)", Type.CURRENCY, true)).field(new Field("reason", "Reason", Type.TEXT, true))
                .line(Field.enumOf("company", "Company", true, "INITIATING", "OTHER")).line(new Field("account", "Account (6 digits)", Type.TEXT, true)).line(new Field("debit", "Debit, minor units", Type.MONEY, false))
                .line(new Field("credit", "Credit, minor units", Type.MONEY, false)).line(new Field("memo", "Memo", Type.TEXT, false))
                .transition(new Transition("post", "Post in both companies", List.of("DRAFT"), "POSTED", P_CC_POST, true))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", "fi." + CC_JOURNAL.toLowerCase() + ".update")).build());
    }

    public static List<RefKind> refKinds() {
        return List.of(
                new RefKind("fi", ELIM_RULE, "Consolidation rule (FI-141): PL_PAIR eliminates the income of company A (account A) against the expense of company B (account B); INVESTMENT_EQUITY eliminates the investment of company A (account A) against the equity accounts of company B "
                        + "(account B, comma separated) at the ownership share in basis points, with the difference to a goodwill or capital reserve account and the rest to a non-controlling interest account. The share and the accounts are the group accountant's; none ship",
                        List.of(new Field("kind", "PL_PAIR or INVESTMENT_EQUITY", Type.TEXT, true), new Field("companyA", "Company A (income side, or parent)", Type.TEXT, true), new Field("accountA", "Account A (6 digits)", Type.TEXT, true),
                                new Field("companyB", "Company B (expense side, or subsidiary)", Type.TEXT, true), new Field("accountB", "Account B (6 digits; for INVESTMENT_EQUITY a comma separated list of equity accounts)", Type.TEXT, true),
                                new Field("ownershipBp", "INVESTMENT_EQUITY: share held by A, basis points (10000 = whole)", Type.NUMBER, false), new Field("goodwillAccount", "INVESTMENT_EQUITY: account for the difference (debit goodwill, credit capital reserve)", Type.TEXT, false),
                                new Field("nciAccount", "INVESTMENT_EQUITY: account for the non-controlling interest", Type.TEXT, false)), "eliminationrules"),
                new RefKind("fi", IC_CLEARING, "Intercompany clearing accounts (FI-010): in company A, the account that holds what B owes A (receivable) and what A owes B (payable). One row per ordered pair. None ship",
                        List.of(new Field("companyA", "Company the accounts belong to", Type.TEXT, true), new Field("companyB", "Counterpart company", Type.TEXT, true), new Field("receivableAccount", "Account for what B owes A", Type.TEXT, true),
                                new Field("payableAccount", "Account for what A owes B", Type.TEXT, true)), "icclearing"));
    }
}
