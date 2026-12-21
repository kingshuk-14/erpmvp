package com.alphaxine.alphavyne.sd.api;

import static com.alphaxine.alphavyne.sd.api.SdDocTypes.MODULE;
import static com.alphaxine.alphavyne.sd.api.SdRevenue.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;

/** Documents and reference data of wave A2 billing (A-1301): service invoice without delivery, credit and debit memo request, memo reasons. */
final class SdRevenueTypes {
    private SdRevenueTypes() {}

    static List<DocType> docTypes() {
        DocType svc = DocType.of(MODULE, SVCINV, "Service invoice (no delivery)").prefix("SV").statuses("DRAFT", "POSTED", "CANCELLED").editable("DRAFT").partner("customer", "CUSTOMER")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("customer", "Customer", Type.PARTNER, true)).field(new Field("docDate", "Invoice date", Type.DATE, true)).field(new Field("currency", "Currency", Type.CURRENCY, true))
                .field(Field.doc("salesOrder", "Sales order whose service lines are billed (optional)", false, SdDocTypes.ORDER)).field(new Field("project", "Project (ledger dimension and revenue contract link)", Type.TEXT, false))
                .field(new Field("revenueContract", "Revenue contract (performance obligation) this invoice belongs to; needed when the project has more than one", Type.TEXT, false))
                .field(Field.enumOf("source", "Where the invoice comes from", false, "MANUAL", "TM_RUN", "PLAN")).field(new Field("runRef", "Billing run or plan that created it", Type.TEXT, false))
                .field(new Field("periodFrom", "Service period from", Type.DATE, false)).field(new Field("periodTo", "Service period to", Type.DATE, false)).field(new Field("reference", "Reference", Type.TEXT, false))
                .line(new Field("description", "Description", Type.TEXT, true)).line(new Field("qty", "Quantity (hours for time and material)", Type.QTY, false)).line(new Field("unitPrice", "Unit price in minor units", Type.MONEY, false))
                .line(new Field("amount", "Net amount in minor units (blank = quantity times unit price)", Type.MONEY, false)).line(new Field("taxAmount", "Tax amount (entered, not calculated; A-17)", Type.MONEY, false))
                .line(new Field("soLine", "Order line number (order-related billing)", Type.NUMBER, false)).line(new Field("wbs", "WBS element", Type.TEXT, false)).line(new Field("sourceKey", "Source billed (set by a billing run; cannot be typed in)", Type.TEXT, false))
                .transition(new Transition("post", "Post to accounting", List.of("DRAFT"), "POSTED", P_SVC_POST))
                .transition(new Transition("discard", "Discard the draft (releases what it bills)", List.of("DRAFT"), "CANCELLED", P_SVC_DISCARD))
                .transition(new Transition("cancel", "Cancel (reverse)", List.of("POSTED"), "CANCELLED", P_SVC_CANCEL, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        DocType req = DocType.of(MODULE, BILLREQ, "Credit or debit memo request").prefix("MR").statuses("DRAFT", "SUBMITTED", "APPROVED", "REJECTED", "RELEASED", "CANCELLED").editable("DRAFT").partner("customer", "CUSTOMER")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("customer", "Customer", Type.PARTNER, true)).field(Field.enumOf("requestType", "Credit memo or debit memo", true, "CREDIT", "DEBIT"))
                .field(new Field("docDate", "Memo date", Type.DATE, true)).field(new Field("currency", "Currency", Type.CURRENCY, true))
                .field(Field.enumOf("refType", "Invoice corrected", true, "BILLING", "PROJBILL", "SVCINV", "NONE")).field(new Field("refNumber", "Number of the invoice corrected (blank for NONE)", Type.TEXT, false))
                .field(Field.ref("reasonCode", "Reason code (configuration; optional)", false, MEMO_REASON)).field(new Field("reason", "Reason", Type.TEXT, true))
                .field(new Field("project", "Project", Type.TEXT, false)).field(new Field("revenueContract", "Revenue contract", Type.TEXT, false)).field(new Field("note", "Note", Type.TEXT, false))
                .line(new Field("description", "Description", Type.TEXT, true)).line(new Field("amount", "Net amount in minor units", Type.MONEY, true)).line(new Field("taxAmount", "Tax amount (entered, not calculated; A-17)", Type.MONEY, false))
                .transition(new Transition("submit", "Submit for approval", List.of("DRAFT"), "SUBMITTED", P_REQ_SUBMIT))
                .transition(new Transition("approve", "Approve", List.of("SUBMITTED"), "APPROVED", P_REQ_APPROVE, true))
                .transition(new Transition("reject", "Reject", List.of("SUBMITTED"), "REJECTED", P_REQ_APPROVE, false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("release", "Release to billing (posts the memo)", List.of("APPROVED"), "RELEASED", P_REQ_RELEASE))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "SUBMITTED", "APPROVED"), "CANCELLED", P_REQ_CANCEL)).build();
        return List.of(svc, req);
    }

    static List<RefKind> refKinds() {
        return List.of(new RefKind(MODULE, MEMO_REASON, "Reasons for a credit or debit memo (price correction, quantity error, goodwill, billing error...). None ships; load your own",
                List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("appliesTo", "Applies to", true, "CREDIT", "DEBIT", "BOTH")), "memoreason"));
    }
}
