package com.alphaxine.alphavyne.src.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;

/**
 * Wave B2 of Sourcing (SRC-002 to SRC-059 of the B1 gap rows): switches, permissions and the document and reference kinds it adds. Every switch defaults off; with all of them off
 * the sourcing behaviour is as before (the new kinds are inert until somebody creates one).
 */
public final class SrcB2 {
    private SrcB2() {}

    public static final String CFG_SEALED = "src.b2.sealed_bids", CFG_OPEN_QUORUM = "src.b2.opening_quorum", CFG_TCO = "src.b2.tco_comparison", CFG_COST_OF_CAPITAL = "src.b2.cost_of_capital_bp",
            CFG_TEAM = "src.b2.team_scoring", CFG_BAFO = "src.b2.bafo", CFG_ATTEST = "src.b2.attestation_required", CFG_REG_REQ = "src.b2.registration_requirements",
            CFG_CONTRACT = "src.b2.contract_controls";

    public static final String QA = "RFXQA", SPLIT = "SPLITAWARD", EVAL = "BIDEVAL", ATTEST = "ATTEST", CAR = "SUPCAR", R_REG_REQ = "REG_REQUIREMENT", R_SVC = "SVC_CATALOG";
    public static final java.util.Set<String> KINDS = java.util.Set.of(QA, SPLIT, EVAL, ATTEST, CAR);

    public static final String P_OPEN = "src.rfq.open", P_BAFO = "src.rfq.bafo", P_EVALUATORS = "src.rfq.evaluators", P_AMEND = "src.contract.amend", P_SPLIT_EXEC = "src.splitaward.execute",
            P_DASHBOARD = "src.b2dashboard.read", P_COPY = "src.rfq.copy", P_B2SPEND = "src.b2spend.read", P_REGREQ = "src.b2regreq.read";

    private static Field t(String n, String l, boolean r) { return new Field(n, l, Type.TEXT, r); }
    private static Field num(String n, String l, boolean r) { return new Field(n, l, Type.NUMBER, r); }
    private static Field money(String n, String l, boolean r) { return new Field(n, l, Type.MONEY, r); }
    private static Field date(String n, String l, boolean r) { return new Field(n, l, Type.DATE, r); }
    private static List<String> s(String... v) { return List.of(v); }
    private static Transition tr(String a, String l, List<String> from, String to, String p, Field... params) { return new Transition(a, l, from, to, p, false, List.of(params)); }

    private static DocType.Builder base(String kind, String label, String prefix) { return DocType.of(SrcDocTypes.MODULE, kind, label).prefix(prefix).company(null).currency(null).date(null); }

    public static List<DocType> docTypes() {
        DocType qa = base(QA, "Event question and answer", "QA").statuses("OPEN", "ANSWERED", "CLOSED").initial("OPEN").editable("OPEN").optionalLines()
                .field(Field.doc("rfq", "Sourcing event", true, SrcDocTypes.RFQ)).field(new Field("vendor", "Asked by (vendor; blank when entered by the buyer)", Type.PARTNER, false))
                .field(new Field("question", "Question", Type.TEXTAREA, true)).field(new Field("answer", "Answer", Type.TEXTAREA, false)).field(new Field("broadcast", "Answer goes to every invited supplier", Type.BOOL, false))
                .transition(tr("answer", "Answer", s("OPEN"), "ANSWERED", "src.rfxqa.answer", new Field("answer", "Answer", Type.TEXTAREA, true), new Field("broadcast", "Send the question and answer to every invited supplier", Type.BOOL, false)))
                .transition(tr("close", "Close without answer", s("OPEN", "ANSWERED"), "CLOSED", "src.rfxqa.answer")).build();
        DocType split = base(SPLIT, "Split award", "SA").statuses("DRAFT", "EXECUTED", "CANCELLED").initial("DRAFT").editable("DRAFT")
                .field(Field.doc("rfq", "Sourcing event (closed)", true, SrcDocTypes.RFQ)).field(date("contractValidTo", "Contracts valid until", true)).field(new Field("justification", "Justification", Type.TEXTAREA, false))
                .line(num("rfqLine", "Event line number", true)).line(new Field("bid", "Bid", Type.DOC, true, List.of(), SrcDocTypes.BID)).line(num("shareBp", "Share of the quantity in basis points (10000 = all)", true))
                .transition(new Transition("execute", "Execute (one contract per supplier)", List.of("DRAFT"), "EXECUTED", P_SPLIT_EXEC, true))
                .transition(tr("cancel", "Cancel", s("DRAFT"), "CANCELLED", P_SPLIT_EXEC)).build();
        DocType eval = base(EVAL, "Evaluator scoring", "BE").statuses("DRAFT", "SUBMITTED", "WITHDRAWN").initial("DRAFT").editable("DRAFT")
                .field(Field.doc("rfq", "Sourcing event", true, SrcDocTypes.RFQ)).field(Field.enumOf("coi", "Conflict of interest declaration", true, "NONE", "CONFLICT")).field(t("coiNote", "Describe the conflict", false))
                .line(new Field("bid", "Bid", Type.DOC, true, List.of(), SrcDocTypes.BID)).line(num("score", "Score 0-100", true)).line(t("comment", "Comment", false))
                .transition(tr("submit", "Submit scores", s("DRAFT"), "SUBMITTED", "src.bideval.submit")).transition(tr("withdraw", "Withdraw", s("DRAFT", "SUBMITTED"), "WITHDRAWN", "src.bideval.submit")).build();
        DocType attest = base(ATTEST, "Attestation (NDA, conflict of interest, code of conduct)", "AT").statuses("ACTIVE", "REVOKED").initial("ACTIVE").editable().optionalLines()
                .field(Field.enumOf("attestType", "Type", true, "NDA", "COI", "CODE_OF_CONDUCT")).field(t("person", "Person (user name; blank: the one creating it)", false)).field(new Field("vendor", "Vendor (supplier-side acceptance)", Type.PARTNER, false))
                .field(Field.doc("rfq", "Sourcing event (blank: valid for all events)", false, SrcDocTypes.RFQ)).field(date("validTo", "Valid until", false)).field(t("text", "Wording accepted (version or reference)", false))
                .transition(tr("revoke", "Revoke", s("ACTIVE"), "REVOKED", "src.attest.revoke", t("reason", "Reason", true))).build();
        DocType car = base(CAR, "Supplier corrective action", "CA").statuses("OPEN", "ACTION_PLANNED", "VERIFIED", "CLOSED", "CANCELLED").initial("OPEN").editable("OPEN").optionalLines().partner("vendor", "VENDOR")
                .field(new Field("vendor", "Vendor", Type.PARTNER, true)).field(t("issue", "Issue", true)).field(Field.enumOf("severity", "Severity", true, "LOW", "MEDIUM", "HIGH")).field(t("sourceDoc", "Source (PO, goods receipt, complaint)", false))
                .field(date("dueDate", "Due date", false)).field(t("rootCause", "Root cause", false)).field(t("correctiveAction", "Corrective action", false)).field(t("verification", "Verification result", false))
                .transition(tr("plan", "Record the supplier's plan", s("OPEN"), "ACTION_PLANNED", "src.supcar.manage", t("rootCause", "Root cause", true), t("correctiveAction", "Corrective action", true), date("dueDate", "Due date", true)))
                .transition(tr("verify", "Verify the result", s("ACTION_PLANNED"), "VERIFIED", "src.supcar.verify", t("verification", "Verification result", true)))
                .transition(tr("close", "Close", s("VERIFIED"), "CLOSED", "src.supcar.manage")).transition(tr("cancel", "Cancel", s("OPEN", "ACTION_PLANNED"), "CANCELLED", "src.supcar.manage", t("reason", "Reason", true))).build();
        return List.of(qa, split, eval, attest, car);
    }

    public static List<RefKind> refKinds() {
        return List.of(new RefKind(SrcDocTypes.MODULE, R_REG_REQ, "Supplier registration requirements (by category and country)",
                        List.of(t("name", "Name", true), Field.ref("category", "Category (blank: all)", false, SrcDocTypes.CATEGORY), t("country", "Country ISO-2 (blank: all)", false),
                                t("requiredDocTypes", "Required document types (comma-separated supplier document type codes)", true), t("questionnaire", "Registration questionnaire (number of an active template; informational)", false),
                                t("taxFormNote", "Tax and bank forms to collect", false)), "regreq"),
                new RefKind(SrcDocTypes.MODULE, R_SVC, "Services catalogue for guided requests (policy per service)",
                        List.of(t("name", "Service", true), t("uom", "Unit (HR, DAY, MONTH)", true), money("indicativeRate", "Indicative rate (minor units)", false), t("contract", "Sourcing contract that prices it", false),
                                t("approver", "Approver user name (blank: normal approval chain)", false), new Field("requiresCostObject", "A cost object is required", Type.BOOL, false),
                                new Field("material", "Service material the guided request orders (needed for a guided request, SRC-059)", Type.MATERIAL, false), new Field("maxQty", "Most units one guided request may ask for (blank or 0 = no limit)", Type.NUMBER, false),
                                new Field("maxValue", "Largest estimated value of one guided request in minor units; above it the need goes to a sourcing event (blank or 0 = no limit)", Type.MONEY, false)), "svccatalog"));
    }
}
