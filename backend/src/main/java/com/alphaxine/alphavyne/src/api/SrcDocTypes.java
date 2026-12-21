package com.alphaxine.alphavyne.src.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Sourcing documents: supplier registration and qualification, sourcing events (RFI, RFP, RFQ) with weighted questionnaires, bids, e-auctions, contracts with clause library
 * and obligations, supplier profile / scorecard / risk, supplier-portal submissions, savings and category playbooks (SRC-001 to SRC-015). Configuration kinds: categories,
 * clauses, contract templates, supplier document types and country risk.
 */
@Component
public class SrcDocTypes implements DocTypeProvider {
    public static final String MODULE = "src";
    public static final String SUPPLIER_REG = "SUPPLIER_REG", RFQ = "RFQ", BID = "BID", CONTRACT = "CONTRACT", CATEGORY = "CATEGORY";
    public static final String QNAIRE = "QNAIRE", RFXRESP = "RFXRESP", AUCTION = "AUCTION", AUCBID = "AUCBID", SUPDOC = "SUPDOC", SUPPROFILE = "SUPPROFILE", PORTALACCT = "PORTALACCT", POACK = "POACK", ASN = "ASN",
            PORTALINV = "PORTALINV", SUPQUERY = "SUPQUERY", SRCALERT = "SRCALERT", SCORECARD = "SCORECARD", RISKSNAP = "RISKSNAP", OBLIGATION = "OBLIGATION", SAVING = "SAVING", PLAYBOOK = "PLAYBOOK";
    public static final String R_CLAUSE = "CLAUSE", R_CTEMPLATE = "CTEMPLATE", R_SUP_DOCTYPE = "SUP_DOCTYPE", R_COUNTRY_RISK = "COUNTRY_RISK";
    /** Kinds the system writes itself (auction bids, scorecards, risk snapshots, alerts, portal submissions): they can never be created by hand through the document API. */
    public static final java.util.Set<String> SYSTEM_KINDS = java.util.Set.of(AUCBID, SRCALERT, SCORECARD, RISKSNAP, POACK, ASN, PORTALINV);
    public static final String[] RFX_TYPES = {"RFI", "RFP", "RFQ"};
    public static final String P_REVIEW = "src.supplier_reg.review", P_APPROVE = "src.supplier_reg.approve", P_INVITE = "src.rfq.invite", P_PUBLISH = "src.rfq.publish",
            P_CLOSE = "src.rfq.close", P_AWARD = "src.rfq.award", P_CANCEL_RFQ = "src.rfq.cancel", P_SUBMIT_BID = "src.bid.submit", P_EVALUATE = "src.bid.evaluate",
            P_WITHDRAW = "src.bid.withdraw", P_ACTIVATE = "src.contract.activate", P_CANCEL_CONTRACT = "src.contract.cancel";

    static Field t(String n, String l, boolean r) { return new Field(n, l, Type.TEXT, r); }
    static Field ta(String n, String l, boolean r) { return new Field(n, l, Type.TEXTAREA, r); }
    static Field num(String n, String l, boolean r) { return new Field(n, l, Type.NUMBER, r); }
    static Field money(String n, String l, boolean r) { return new Field(n, l, Type.MONEY, r); }
    static Field date(String n, String l, boolean r) { return new Field(n, l, Type.DATE, r); }
    static Field bool(String n, String l) { return new Field(n, l, Type.BOOL, false); }
    static Field partner(String n, String l, boolean r) { return new Field(n, l, Type.PARTNER, r); }
    static List<String> s(String... v) { return List.of(v); }
    static Transition tr(String a, String l, List<String> from, String to, String p, Field... params) { return new Transition(a, l, from, to, p, false, List.of(params)); }
    static Transition tra(String a, String l, List<String> from, String to, String p, Field... params) { return new Transition(a, l, from, to, p, true, List.of(params)); }

    @Override
    public List<DocType> docTypes() {
        DocType reg = DocType.of(MODULE, SUPPLIER_REG, "Supplier registration").prefix("SR").statuses("SUBMITTED", "UNDER_REVIEW", "INFO_REQUESTED", "APPROVED", "REJECTED").initial("SUBMITTED")
                .editable("SUBMITTED", "INFO_REQUESTED").company(null).currency(null).date(null)
                .field(new Field("legalName", "Legal name", Type.TEXT, true)).field(new Field("country", "Country (ISO-2)", Type.TEXT, true))
                .field(new Field("taxId", "Tax identification number (as supplied; not validated)", Type.TEXT, false)).field(new Field("contactName", "Contact name", Type.TEXT, true))
                .field(new Field("contactEmail", "Contact e-mail", Type.TEXT, true)).field(Field.ref("category", "Category", false, CATEGORY))
                .field(new Field("documentsNote", "Documents collected (certificates, insurance, bank proof) and where they are kept", Type.TEXTAREA, false))
                .field(new Field("bankProofSeen", "Bank account proof seen", Type.BOOL, false))
                .field(Field.enumOf("complianceCheck", "Compliance check result (sanctions, conflict of interest, record entered by the reviewer)", false, "CLEAR", "FLAGGED")).field(t("complianceNote", "Compliance note", false))
                .transition(new Transition("review", "Start review", List.of("SUBMITTED"), "UNDER_REVIEW", P_REVIEW))
                .transition(tr("request_info", "Ask the supplier for more", s("UNDER_REVIEW"), "INFO_REQUESTED", P_REVIEW, t("question", "What is missing", true)))
                .transition(tr("compliance", "Record compliance check", s("UNDER_REVIEW"), "UNDER_REVIEW", P_REVIEW, Field.enumOf("result", "Result", true, "CLEAR", "FLAGGED"), t("note", "Note", false)))
                .transition(new Transition("approve", "Approve (creates the vendor)", List.of("UNDER_REVIEW"), "APPROVED", P_APPROVE, true))
                .transition(new Transition("reject", "Reject", List.of("SUBMITTED", "UNDER_REVIEW", "INFO_REQUESTED"), "REJECTED", P_APPROVE, false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .build();
        DocType rfq = DocType.of(MODULE, RFQ, "Sourcing event (RFI / RFP / RFQ)").prefix("RFQ").statuses("DRAFT", "PUBLISHED", "CLOSED", "AWARDED", "COMPLETED", "CANCELLED").editable("DRAFT").plant("plant").optionalLines()
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("plant", "Plant", Type.PLANT, false)).field(new Field("title", "Title", Type.TEXT, true))
                .field(Field.enumOf("rfxType", "Event type (blank: taken from the category, else RFQ)", false, RFX_TYPES))
                .field(new Field("currency", "Currency", Type.CURRENCY, true)).field(new Field("docDate", "Issue date", Type.DATE, true)).field(new Field("deadline", "Response deadline", Type.DATE, true))
                .field(Field.ref("category", "Category", false, CATEGORY)).field(Field.doc("questionnaire", "Questionnaire (active template; copied into the event when it is published)", false, QNAIRE))
                .field(Field.doc("parentEvent", "Follow-up of event", false, RFQ)).field(new Field("description", "Description / terms", Type.TEXTAREA, false))
                .field(bool("template", "Keep as a template (copy it to start new events)")).field(bool("sealed", "Sealed bids: bids stay hidden until they are opened by two people (needs src.b2.sealed_bids)"))
                .field(bool("twoEnvelope", "Two envelopes: technical opening and scoring first, prices opened second"))
                .line(new Field("material", "Material (blank for a service or free-text line)", Type.MATERIAL, false)).line(new Field("qty", "Quantity", Type.QTY, true)).line(new Field("uom", "Unit", Type.UOM, true))
                .line(new Field("targetDate", "Needed by", Type.DATE, false)).line(Field.enumOf("lineType", "Line type", false, "MATERIAL", "SERVICE", "FREE_TEXT")).line(t("description", "Description (service or free text)", false))
                .line(new Field("targetPrice", "Target unit price", Type.MONEY, false)).line(t("lot", "Lot or group", false))
                .transition(new Transition("invite", "Invite supplier", List.of("DRAFT"), "DRAFT", P_INVITE, false, List.of(new Field("vendor", "Vendor (business partner)", Type.PARTNER, true))))
                .transition(new Transition("publish", "Publish", List.of("DRAFT"), "PUBLISHED", P_PUBLISH))
                .transition(new Transition("close", "Close bidding", List.of("PUBLISHED"), "CLOSED", P_CLOSE))
                .transition(tr("open_bids", "Record the opening of the bids (each opener once)", s("CLOSED"), "CLOSED", SrcB2.P_OPEN, Field.enumOf("envelope", "Envelope", true, "TECHNICAL", "COMMERCIAL")))
                .transition(tr("request_bafo", "Ask for best and final offers (another round)", s("CLOSED"), "PUBLISHED", SrcB2.P_BAFO, date("newDeadline", "New response deadline", true), t("note", "Note to suppliers", false)))
                .transition(tr("add_evaluator", "Add an evaluator (before publishing)", s("DRAFT"), "DRAFT", SrcB2.P_EVALUATORS, t("user", "User name", true), num("weightBp", "Weight in basis points (blank: equal)", false)))
                .transition(new Transition("award", "Award", List.of("CLOSED"), "AWARDED", P_AWARD, true, List.of(new Field("bid", "Winning bid", Type.DOC, true, List.of(), BID),
                        new Field("contractValidTo", "Contract valid until", Type.DATE, true), new Field("justification", "Justification (needed if the winner is not ranked first or fewer bids than the category requires)", Type.TEXT, false))))
                .transition(new Transition("complete", "Complete without award (RFI / RFP shortlist)", List.of("CLOSED"), "COMPLETED", P_CLOSE))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "PUBLISHED", "CLOSED"), "CANCELLED", P_CANCEL_RFQ))
                .build();
        DocType bid = DocType.of(MODULE, BID, "Bid").prefix("BD").statuses("DRAFT", "SUBMITTED", "REJECTED", "AWARDED", "WITHDRAWN").editable("DRAFT")
                .field(Field.doc("rfq", "RFQ", true, RFQ)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("vendor", "Vendor", Type.PARTNER, true))
                .field(new Field("docDate", "Bid date", Type.DATE, true)).field(new Field("currency", "Currency", Type.CURRENCY, true)).field(new Field("validUntil", "Bid valid until", Type.DATE, true))
                .field(new Field("leadTimeDays", "Delivery lead time (days)", Type.NUMBER, true)).field(new Field("paymentTerms", "Payment terms offered", Type.TEXT, false)).field(money("freight", "Freight and handling (total, minor units)", false)).field(money("duty", "Duty and taxes not recoverable (total)", false))
                .field(money("otherCost", "Other cost (total)", false)).field(num("paymentDays", "Days to pay (for the value of payment terms)", false))
                .field(new Field("technicalScore", "Technical score (0-100, entered by the evaluator; replaced by the questionnaire result when the event has one)", Type.NUMBER, false))
                .line(new Field("rfqLine", "RFQ line number", Type.NUMBER, true)).line(new Field("unitPrice", "Unit price", Type.MONEY, true))
                .partner("vendor", "VENDOR")
                .transition(new Transition("submit", "Submit", List.of("DRAFT"), "SUBMITTED", P_SUBMIT_BID))
                .transition(new Transition("score", "Record technical score", List.of("SUBMITTED"), "SUBMITTED", P_EVALUATE, false, List.of(new Field("technicalScore", "Technical score (0-100)", Type.NUMBER, true))))
                .transition(new Transition("withdraw", "Withdraw", List.of("DRAFT", "SUBMITTED"), "WITHDRAWN", P_WITHDRAW))
                .build();
        DocType contract = DocType.of(MODULE, CONTRACT, "Contract").prefix("CT").statuses("DRAFT", "ACTIVE", "EXPIRED", "CANCELLED").editable("DRAFT")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("vendor", "Vendor", Type.PARTNER, true)).field(new Field("currency", "Currency", Type.CURRENCY, true))
                .field(new Field("docDate", "Contract date", Type.DATE, true)).field(new Field("validFrom", "Valid from", Type.DATE, true)).field(new Field("validTo", "Valid until", Type.DATE, true))
                .field(Field.doc("rfq", "RFQ it came from", false, RFQ)).field(Field.doc("parentContract", "Master agreement this one sits under", false, CONTRACT))
                .field(Field.enumOf("agreementType", "Agreement type", false, "FRAMEWORK", "CALL_OFF", "SOW", "RATE_CARD", "VALUE")).field(money("valueCap", "Value cap (minor units; blank = none)", false)).field(new Field("note", "Note", Type.TEXT, false)).field(t("paymentTerms", "Payment terms", false)).field(num("leadTimeDays", "Delivery lead time (days)", false))
                .field(Field.enumOf("kind", "Type (a scheduling agreement carries a delivery schedule that purchasing releases as orders)", false, "CONTRACT", "SCHEDULING_AGREEMENT")).field(Field.ref("category", "Category", false, CATEGORY)).field(bool("autoRenew", "Renew automatically when it ends")).field(num("renewalMonths", "Renewal term in months", false)).field(num("noticeDays", "Notice period in days", false))
                .line(new Field("material", "Material (blank for a service or rate-card line)", Type.MATERIAL, false)).line(t("description", "Description (service, role or grade)", false)).line(new Field("uom", "Unit", Type.UOM, true)).line(new Field("price", "Agreed unit price", Type.MONEY, true))
                .line(new Field("maxQty", "Maximum quantity (blank = unlimited)", Type.QTY, false))
                .partner("vendor", "VENDOR")
                .transition(new Transition("apply_template", "Apply contract template (clauses and terms)", List.of("DRAFT"), "DRAFT", "src.contract.draft", false, List.of(Field.ref("template", "Template", true, R_CTEMPLATE))))
                .transition(tr("add_clause", "Add clause from the library", s("DRAFT"), "DRAFT", "src.contract.draft", Field.ref("clause", "Clause", true, R_CLAUSE)))
                .transition(tr("redline", "Propose a change to a clause (redline)", s("DRAFT"), "DRAFT", "src.contract.negotiate", t("clause", "Clause code", true), ta("text", "Proposed wording", true), Field.enumOf("side", "Proposed by", true, "BUYER", "SUPPLIER"), t("comment", "Comment", false)))
                .transition(tr("resolve_redline", "Accept or reject a redline", s("DRAFT"), "DRAFT", "src.contract.negotiate", num("redline", "Redline number", true), Field.enumOf("decision", "Decision", true, "ACCEPT", "REJECT")))
                .transition(tr("sign", "Sign (click-to-sign record)", s("DRAFT"), "DRAFT", "src.contract.sign", Field.enumOf("party", "Party", true, "BUYER", "SUPPLIER"), t("signerName", "Name of the signer", true)))
                .transition(new Transition("activate", "Activate (sign-off)", List.of("DRAFT"), "ACTIVE", P_ACTIVATE, true))
                .transition(tr("schedule", "Add a delivery to the schedule (scheduling agreement)", s("ACTIVE"), "ACTIVE", "src.contract.schedule", new Field("material", "Material", Type.MATERIAL, true), date("deliveryDate", "Delivery date", true), new Field("qty", "Quantity", Type.QTY, true)))
                .transition(tr("cancel_schedule", "Cancel an open schedule line", s("ACTIVE"), "ACTIVE", "src.contract.schedule", num("lineNo", "Schedule line number", true)))
                .transition(tr("renew", "Renew (extend the end date)", s("ACTIVE", "EXPIRED"), "ACTIVE", "src.contract.renew", date("newValidTo", "New end date", true), t("reason", "Reason", false)))
                .transition(tr("expire", "Mark as expired", s("ACTIVE"), "EXPIRED", "src.contract.renew"))
                .transition(tr("amend", "Amend (new end date or value cap, kept as a version)", s("ACTIVE"), "ACTIVE", SrcB2.P_AMEND, t("reason", "Reason", true), date("newValidTo", "New end date", false), money("newValueCap", "New value cap", false)))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "ACTIVE", "EXPIRED"), "CANCELLED", P_CANCEL_CONTRACT))
                .build();
        for (Field f : SrcW1.rfqLineFields()) rfq = rfq.withLine(f);
        for (Field f : SrcW3.bidFields()) bid = bid.withField(f);
        for (Field f : SrcW2.rfqFields()) rfq = rfq.withField(f);
        List<DocType> out = new ArrayList<>(List.of(reg, rfq, bid, contract));
        out.addAll(SrcMoreTypes.docTypes());
        out.addAll(SrcB2.docTypes());
        out.addAll(SrcW1.docTypes());
        out.addAll(SrcW2.docTypes());
        out.addAll(SrcW3.docTypes());
        return out;
    }

    @Override
    public List<RefKind> refKinds() {
        List<RefKind> out = new ArrayList<>();
        out.add(new RefKind(MODULE, CATEGORY, "Sourcing categories (default event type, questionnaire and rules per category)",
                List.of(t("name", "Name", true), t("description", "Description", false), t("materials", "Materials in this category (comma-separated material numbers; drives spend per category)", false),
                        Field.enumOf("defaultRfxType", "Default event type", false, RFX_TYPES), t("defaultQuestionnaire", "Default questionnaire (number of an active template)", false),
                        bool("requireQualified", "Only qualified suppliers may be invited"), num("minBids", "Fewest submitted bids before an award needs a justification", false)), "category"));
        out.addAll(SrcMoreTypes.refKinds());
        out.addAll(SrcB2.refKinds());
        return out;
    }

    @Override
    public List<RefSeed> demoReferenceData() {
        List<RefSeed> out = new ArrayList<>(List.of(new RefSeed(CATEGORY, "RAW", java.util.Map.of("name", "Raw materials (demo)")), new RefSeed(CATEGORY, "SERV", java.util.Map.of("name", "Services (demo)"))));
        out.addAll(SrcMoreTypes.demoReferenceData());
        return out;
    }
}
