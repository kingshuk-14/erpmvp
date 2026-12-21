package com.alphaxine.alphavyne.fi.api;

import static com.alphaxine.alphavyne.fi.api.FiDocTypes.MODULE;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;

/** Wave B1 Finance reference kinds: posting controls (FI-005, FI-006, FI-014, FI-145). They ship empty. */
final class FiB1Types {
    private FiB1Types() {}

    static List<DocType> docTypes() {
        return List.of(DocType.of(MODULE, FiB1.ENTRY_CHANGE, "Change of a posted entry (text or reference)").prefix("EC").statuses("DRAFT", "APPLIED", "REJECTED").editable("DRAFT").company("companyCode").date(null).currency(null)
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("entryNumber", "Journal entry number", Type.TEXT, true))
                .field(Field.enumOf("field", "What is changed", true, "NARRATION", "REFERENCE")).field(new Field("newValue", "New value", Type.TEXT, true))
                .field(new Field("oldValue", "Value now (set by the system)", Type.TEXT, false)).field(new Field("reason", "Reason for the change", Type.TEXT, true))
                .transition(new Transition("apply", "Approve and apply (a second person)", List.of("DRAFT"), "APPLIED", FiB1.P_ENTRY_CHANGE_APPLY, true))
                .transition(new Transition("reject", "Reject", List.of("DRAFT"), "REJECTED", FiB1.P_ENTRY_CHANGE_APPLY)).build(),
                DocType.of(MODULE, FiB1.DISPUTE, "Customer dispute").prefix("DSP").statuses("OPEN", "RESOLVED", "CANCELLED").initial("OPEN").editable("OPEN").company("companyCode").date("openedOn").currency(null)
                        .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("openedOn", "Opened on", Type.DATE, true)).field(new Field("customer", "Customer", Type.PARTNER, true))
                        .field(new Field("entryNumber", "Invoice (journal entry number)", Type.TEXT, false)).field(new Field("amount", "Amount in dispute (minor units, company currency)", Type.MONEY, true))
                        .field(Field.enumOf("reason", "Reason", true, "PRICE", "QUANTITY", "QUALITY", "DELIVERY", "DUPLICATE", "OTHER")).field(new Field("description", "What the customer says", Type.TEXT, false)).field(new Field("owner", "Owner (user name)", Type.TEXT, false))
                        .field(new Field("outcome", "Outcome (set when resolved)", Type.TEXT, false))
                        .transition(new Transition("resolve", "Resolve", List.of("OPEN"), "RESOLVED", FiB1.P_DISPUTE_RESOLVE, false, List.of(Field.enumOf("outcome", "Outcome", true, "CUSTOMER_RIGHT", "CUSTOMER_WRONG", "SETTLED"), new Field("note", "Note", Type.TEXT, false))))
                        .transition(new Transition("cancel", "Cancel (raised in error)", List.of("OPEN"), "CANCELLED", FiB1.P_DISPUTE_RESOLVE)).build(),
                DocType.of(MODULE, FiB1.PROMISE, "Promise to pay").prefix("PTP").statuses("OPEN", "KEPT", "BROKEN").initial("OPEN").editable("OPEN").company("companyCode").date("promisedOn").currency(null)
                        .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("customer", "Customer", Type.PARTNER, true)).field(new Field("amount", "Amount promised (minor units, company currency)", Type.MONEY, true))
                        .field(new Field("promisedOn", "Promised payment date", Type.DATE, true)).field(new Field("givenBy", "Given by (customer contact)", Type.TEXT, false)).field(new Field("note", "Note", Type.TEXT, false))
                        .transition(new Transition("kept", "Kept: the customer paid", List.of("OPEN"), "KEPT", FiB1.P_PROMISE_CLOSE))
                        .transition(new Transition("broken", "Broken: the customer did not pay", List.of("OPEN"), "BROKEN", FiB1.P_PROMISE_CLOSE)).build(),
                DocType.of(MODULE, FiB1.COLLACT, "Collection activity").prefix("COL").statuses("DONE").initial("DONE").editable().company("companyCode").date("doneOn").currency(null)
                        .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("customer", "Customer", Type.PARTNER, true)).field(new Field("doneOn", "Done on", Type.DATE, true))
                        .field(Field.enumOf("channel", "Channel", true, "CALL", "EMAIL", "LETTER", "VISIT", "OTHER")).field(new Field("note", "What was said or agreed", Type.TEXT, true)).field(new Field("nextActionOn", "Next action on", Type.DATE, false)).build());
    }

    static List<RefKind> refKinds() {
        String[] s = {FiB1.REQUIRED, FiB1.OPTIONAL, FiB1.FORBIDDEN};
        return List.of(
                new RefKind(MODULE, FiB1.POSTING_PERIOD_RULE, "Posting window per account type (code ASSET, LIABILITY, EQUITY, INCOME, EXPENSE) or sub-ledger type (AR, AP): a line of such an account posts only inside it, on top of the fiscal period being open. Used only when fi.posting.period_rules.enabled is on; none ship",
                        List.of(new Field("openFrom", "Open from (blank = no lower limit)", Type.DATE, false), new Field("openTo", "Open to (blank = no upper limit)", Type.DATE, false), new Field("note", "Note", Type.TEXT, false)), "postingperiodrule"),
                new RefKind(MODULE, FiB1.RECON_ACCOUNT, "Reconciliation accounts of a sub-ledger that is not posted through Finance open items (code = account): a manual journal cannot post to them, only the owning module can. Used only when fi.posting.recon_block.enabled is on; none ship",
                        List.of(Field.enumOf("reconType", "Sub-ledger", true, "ASSET", "INVENTORY", "OTHER"), new Field("note", "Note", Type.TEXT, false)), "reconaccount"),
                new RefKind(MODULE, FiB1.POSTING_LIMIT, "Posting limit of a manual entry: the largest debit or credit total (local currency, minor units) on an account range, for one user or for everybody. Used only when fi.posting.limits.enabled is on; none ship",
                        List.of(new Field("user", "User name (blank = everybody)", Type.TEXT, false), new Field("accountFrom", "From account (blank = all)", Type.TEXT, false), new Field("accountTo", "To account (blank = all)", Type.TEXT, false),
                                new Field("maxAmount", "Largest total in minor units", Type.NUMBER, true), new Field("note", "Note", Type.TEXT, false)), "postinglimit"),
                new RefKind(MODULE, FiB1.FIELD_STATUS, "Field status of an account (code = account): memo and partner of a line, and the reference of the entry, REQUIRED, OPTIONAL (blank) or FORBIDDEN on manual entries. Used only when fi.posting.field_status.enabled is on; none ship",
                        List.of(Field.enumOf("memo", "Line memo", false, s), Field.enumOf("partner", "Business partner", false, s), Field.enumOf("reference", "Entry reference", false, s), new Field("note", "Note", Type.TEXT, false)), "fieldstatus"),
                new RefKind(MODULE, FiB1.REVERSAL_REASON, "Reasons for reversing a document (FI-027): a name and the rule for the reversal posting date (ORIGINAL, TODAY or ANY). Used only when fi.reversal.reason_codes.enabled is on; none ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("dateRule", "Reversal posting date: the original's date, today, or any date (blank = any)", false, "ORIGINAL", "TODAY", "ANY")), "reversalreason"));
    }
}
