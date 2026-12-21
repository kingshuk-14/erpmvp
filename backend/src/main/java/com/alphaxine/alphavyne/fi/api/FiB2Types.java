package com.alphaxine.alphavyne.fi.api;

import static com.alphaxine.alphavyne.fi.api.FiDocTypes.MODULE;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.ArrayList;
import java.util.List;

/** Wave B2 Finance document types and reference kinds (FI-136 G/L budget, FI-098 cheques, FI-032 journal templates). They ship empty. */
final class FiB2Types {
    private FiB2Types() {}

    static List<DocType> docTypes() {
        return List.of(
                DocType.of(MODULE, FiB2.CHEQUE, "Cheque issued").prefix("CQ").statuses("ISSUED", "PRESENTED", "VOID", "STALE").initial("ISSUED").editable("ISSUED").company("companyCode").date("chequeDate").currency(null).amount("amount")
                        .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.ref("lot", "Cheque lot", true, FiB2.CHEQUE_LOT)).field(new Field("chequeNumber", "Cheque number (blank = the next number of the lot)", Type.TEXT, false))
                        .field(new Field("chequeDate", "Date on the cheque", Type.DATE, true)).field(new Field("payee", "Payee", Type.TEXT, true)).field(new Field("amount", "Amount (minor units, company currency)", Type.MONEY, true))
                        .field(new Field("paymentReference", "Payment run or payment document it belongs to", Type.TEXT, false)).field(new Field("note", "Note", Type.TEXT, false))
                        .transition(new Transition("present", "Mark presented (cleared at the bank)", List.of("ISSUED"), "PRESENTED", "fi.cheque.update", false, List.of(new Field("on", "Cleared on", Type.DATE, false))))
                        .transition(new Transition("void", "Void (the leaf is not used)", List.of("ISSUED"), "VOID", "fi.cheque.void", false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                        .transition(new Transition("stale", "Mark stale (not presented in time)", List.of("ISSUED"), "STALE", "fi.cheque.void", false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build(),
                DocType.of(MODULE, FiB2.JOURNAL_TEMPLATE, "Journal template (sample document)").prefix("JT").statuses("ACTIVE", "INACTIVE").initial("ACTIVE").editable("ACTIVE").company("companyCode").date(null).currency(null)
                        .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("name", "Name", Type.TEXT, true)).field(new Field("memo", "Entry text", Type.TEXT, false))
                        .line(new Field("account", "Account", Type.TEXT, true)).line(new Field("debit", "Debit (minor units; blank = 0)", Type.MONEY, false)).line(new Field("credit", "Credit (minor units; blank = 0)", Type.MONEY, false))
                        .line(new Field("memo", "Line text", Type.TEXT, false)).line(new Field("partner", "Business partner (blank = keyed when used)", Type.TEXT, false))
                        .transition(new Transition("deactivate", "Deactivate", List.of("ACTIVE"), "INACTIVE", "fi.journaltemplate.update")).build());
    }

    static List<RefKind> refKinds() {
        List<Field> months = new ArrayList<>();
        for (int i = 1; i <= 12; i++) months.add(new Field("m" + i, "Month " + i + " of the budget year (minor units; blank = 0)", Type.NUMBER, false));
        List<Field> budget = new ArrayList<>(List.of(new Field("companyCode", "Company code", Type.TEXT, true), new Field("year", "Budget year (the calendar year the fiscal year starts in)", Type.NUMBER, true), new Field("account", "Account", Type.TEXT, true)));
        budget.addAll(months);
        budget.add(new Field("note", "Basis of the budget", Type.TEXT, false));
        return List.of(
                new RefKind(MODULE, FiB2.GL_BUDGET, "Budget of one account for one year (FI-136): one amount per month, compared with the ledger in the budget against actual report. Used only when fi.budget.gl_enabled is on; none ship", budget, "glbudget"),
                new RefKind(MODULE, FiB2.CHEQUE_LOT, "Lot of cheque leaves of a bank account (FI-098): an optional prefix, the first and last number and the next number to use. Used only when fi.cheques.enabled is on; none ship",
                        List.of(new Field("companyCode", "Company code", Type.TEXT, true), new Field("bankAccount", "Bank account or house bank", Type.TEXT, true), new Field("prefix", "Prefix printed before the number (blank = none)", Type.TEXT, false),
                                new Field("firstNumber", "First number of the lot", Type.NUMBER, true), new Field("lastNumber", "Last number of the lot", Type.NUMBER, true), new Field("nextNumber", "Next number to use (blank = the first)", Type.NUMBER, false)), "chequelot"));
    }
}
