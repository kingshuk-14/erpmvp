package com.alphaxine.alphavyne.src.api;

import static com.alphaxine.alphavyne.src.api.SrcDocTypes.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider.RefSeed;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import java.util.Map;

/** The newer sourcing documents: questionnaires, responses, auctions, supplier documents and profile, portal submissions, scorecards, risk, obligations, savings, playbooks. */
final class SrcMoreTypes {
    private SrcMoreTypes() {}

    static DocType.Builder base(String kind, String label, String prefix) { return DocType.of(MODULE_ID, kind, label).prefix(prefix).company(null).currency(null).date(null); }

    static final String MODULE_ID = "src";

    static List<DocType> docTypes() {
        DocType qn = base(QNAIRE, "Questionnaire template", "QN").statuses("DRAFT", "ACTIVE", "RETIRED").editable("DRAFT")
                .field(t("name", "Name", true)).field(ta("description", "Purpose", false))
                .line(t("section", "Section", true)).line(t("question", "Question", true)).line(Field.enumOf("qtype", "Answer type", true, "YESNO", "NUMBER", "CHOICE", "TEXT"))
                .line(num("weight", "Weight (relative; the weights of all questions are normalised)", true)).line(bool("mandatory", "Mandatory")).line(bool("knockout", "Knock-out (a failing answer disqualifies the supplier)"))
                .line(t("scoring", "Scoring rule: YESNO = expected answer YES or NO; NUMBER = >=X or <=X; CHOICE = A=100;B=50;C=0; TEXT = scored by the evaluator", false))
                .transition(tr("activate", "Activate", s("DRAFT"), "ACTIVE", "src.qnaire.activate")).transition(tr("retire", "Retire", s("ACTIVE"), "RETIRED", "src.qnaire.activate")).build();
        DocType resp = base(RFXRESP, "Questionnaire response", "RR").statuses("DRAFT", "SUBMITTED", "SCORED").editable("DRAFT").optionalLines().company("companyCode").partner("vendor", "VENDOR")
                .field(Field.doc("rfq", "Sourcing event", true, RFQ)).field(partner("vendor", "Vendor", true)).field(new Field("companyCode", "Company code (filled from the event)", Type.COMPANY, false))
                .line(num("qNo", "Question number", true)).line(ta("answer", "Answer", false))
                .transition(tr("submit", "Submit response", s("DRAFT"), "SUBMITTED", "src.rfxresp.submit")).transition(tr("score", "Finish evaluation (computes the weighted score)", s("SUBMITTED"), "SCORED", "src.rfxresp.evaluate"))
                .transition(tr("reopen", "Return to the supplier for correction", s("SUBMITTED"), "DRAFT", "src.rfxresp.evaluate", t("reason", "Reason", true))).build();
        DocType auc = DocType.of(MODULE_ID, AUCTION, "Reverse auction (e-auction)").prefix("AU").statuses("DRAFT", "SCHEDULED", "LIVE", "CLOSED", "AWARDED", "CANCELLED").editable("DRAFT").date(null)
                .field(t("title", "Title", true)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("currency", "Currency", Type.CURRENCY, true))
                .field(new Field("material", "Material", Type.MATERIAL, true)).field(new Field("qty", "Quantity", Type.QTY, true)).field(new Field("uom", "Unit", Type.UOM, true))
                .field(t("startAt", "Start (UTC, like 2026-12-01T10:00:00Z)", true)).field(num("durationMinutes", "Round length in minutes", true)).field(money("startPrice", "Starting unit price (bids must be lower)", true))
                .field(num("minDecrementBp", "Smallest improvement over the supplier's own last bid, in basis points", false)).field(Field.enumOf("visibility", "What suppliers see during the auction", true, "RANK", "RANK_AND_BEST", "SEALED"))
                .field(money("reservePrice", "Reserve unit price (an award above it needs a justification)", false)).field(num("extendWindowMinutes", "Overtime: bids in the last minutes extend the round (blank: configuration)", false))
                .field(num("extendMinutes", "Overtime: minutes added (blank: configuration)", false)).field(num("maxExtensions", "Overtime: most extensions per round (blank: configuration)", false))
                .field(Field.doc("rfq", "Sourcing event it belongs to", false, RFQ)).field(Field.ref("category", "Category", false, CATEGORY))
                .transition(tr("invite", "Invite supplier", s("DRAFT"), "DRAFT", "src.auction.invite", partner("vendor", "Vendor (business partner)", true)))
                .transition(tr("schedule", "Schedule", s("DRAFT"), "SCHEDULED", "src.auction.manage")).transition(tr("open_now", "Open now", s("SCHEDULED"), "LIVE", "src.auction.manage"))
                .transition(tr("close_now", "Close now", s("LIVE"), "CLOSED", "src.auction.manage"))
                .transition(tr("next_round", "Start another round", s("CLOSED"), "SCHEDULED", "src.auction.manage", t("startAt", "Start (UTC, like 2026-12-01T10:00:00Z)", true), num("durationMinutes", "Round length in minutes", true), num("topN", "Suppliers that go through (the best N)", true)))
                .transition(tra("award", "Award", s("CLOSED"), "AWARDED", "src.auction.award", date("contractValidTo", "Contract valid until", true), partner("vendor", "Winner (blank: the best bid)", false), t("justification", "Justification (needed if the winner is not the best bid or the best bid is above the reserve)", false)))
                .transition(tr("cancel", "Cancel", s("DRAFT", "SCHEDULED", "LIVE", "CLOSED"), "CANCELLED", "src.auction.manage")).build();
        DocType aucbid = base(AUCBID, "Auction bid", "AB").statuses("RECORDED").initial("RECORDED").editable()
                .field(Field.doc("auction", "Auction", true, AUCTION)).field(partner("vendor", "Vendor", true)).field(num("round", "Round", true)).field(money("price", "Unit price", true)).field(t("at", "Placed at (UTC)", true)).build();
        DocType supdoc = base(SUPDOC, "Supplier document", "SDC").statuses("RECEIVED", "VERIFIED", "REJECTED", "EXPIRED").initial("RECEIVED").editable("RECEIVED")
                .field(Field.doc("registration", "Supplier registration", false, SUPPLIER_REG)).field(partner("vendor", "Vendor (for an existing supplier)", false)).field(Field.ref("docType", "Document type", true, R_SUP_DOCTYPE))
                .field(t("reference", "Where the document is kept (file reference; the file itself is not stored here)", true)).field(date("issuedOn", "Issued on", false)).field(date("validTo", "Valid until", false)).field(t("note", "Note", false))
                .transition(tr("verify", "Verify", s("RECEIVED"), "VERIFIED", "src.supdoc.verify")).transition(tr("reject", "Reject", s("RECEIVED", "VERIFIED"), "REJECTED", "src.supdoc.verify", t("reason", "Reason", true)))
                .transition(tr("expire", "Mark as expired", s("VERIFIED"), "EXPIRED", "src.supdoc.verify")).build();
        DocType prof = base(SUPPROFILE, "Supplier profile (qualification, ESG, diversity)", "SP").statuses("PENDING", "QUALIFIED", "SUSPENDED", "BLOCKED").initial("PENDING").editable("PENDING", "QUALIFIED", "SUSPENDED")
                .partner("vendor", "VENDOR").field(partner("vendor", "Vendor", true)).field(t("country", "Country (ISO-2)", false)).field(Field.ref("category", "Main category", false, CATEGORY)).field(date("qualifiedUntil", "Qualified until (requalification date)", false))
                .field(bool("minorityOwned", "Minority-owned")).field(bool("womenOwned", "Women-owned")).field(bool("smallEnterprise", "Small or micro enterprise")).field(bool("localSupplier", "Local supplier"))
                .field(num("localContentPct", "Local content in percent (0-100)", false)).field(num("carbonIntensity", "Carbon intensity: kg CO2e per 1000 currency units of spend (supplier-reported)", false))
                .field(num("esgScore", "ESG score (0-100, from your own assessment or a rating provider)", false)).field(num("financialScore", "Financial health (0-100, higher is healthier; your own assessment or a rating provider)", false))
                .field(t("financialSource", "Source and date of the financial assessment", false)).field(ta("certifications", "Sustainability certifications (names and validity)", false)).field(bool("complianceFlag", "Open compliance concern"))
                .transition(tr("qualify", "Qualify", s("PENDING", "SUSPENDED"), "QUALIFIED", "src.supprofile.qualify", date("qualifiedUntil", "Qualified until", false)))
                .transition(tr("suspend", "Suspend", s("QUALIFIED"), "SUSPENDED", "src.supprofile.qualify", t("reason", "Reason", true)))
                .transition(tr("block", "Block (no invitations or auctions)", s("PENDING", "QUALIFIED", "SUSPENDED"), "BLOCKED", "src.supprofile.qualify", t("reason", "Reason", true))).build();
        DocType acct = base(PORTALACCT, "Supplier portal account", "PA").statuses("PENDING", "ACTIVE", "DISABLED").initial("PENDING").editable("PENDING")
                .field(t("username", "Login name (lower-case letters, digits, . _ @ -)", true)).field(t("displayName", "Name of the person", true)).field(t("email", "E-mail", true)).field(partner("vendor", "Vendor (existing supplier)", false))
                .field(Field.doc("registration", "Supplier registration (applicant who is not a vendor yet)", false, SUPPLIER_REG))
                .transition(tr("provision", "Create the login", s("PENDING"), "ACTIVE", "src.portalacct.manage", t("initialPassword", "Initial password (hand it over outside this system; it is not stored)", true)))
                .transition(tr("disable", "Switch off", s("ACTIVE"), "DISABLED", "src.portalacct.manage")).transition(tr("enable", "Switch on", s("DISABLED"), "ACTIVE", "src.portalacct.manage")).build();
        DocType ack = base(POACK, "Order acknowledgement (from the supplier)", "PK").statuses("RECEIVED", "ACCEPTED", "REJECTED").initial("RECEIVED").editable()
                .field(t("po", "Purchase order", true)).field(partner("vendor", "Vendor", true)).field(Field.enumOf("response", "Supplier's answer", true, "ACKNOWLEDGED", "DECLINED", "CHANGE_PROPOSED")).field(date("promisedDate", "Promised delivery date", false)).field(t("note", "Note", false))
                .transition(tr("accept", "Accept the supplier's answer", s("RECEIVED"), "ACCEPTED", "src.poack.review")).transition(tr("reject", "Reject", s("RECEIVED"), "REJECTED", "src.poack.review", t("reason", "Reason", true))).build();
        DocType asn = base(ASN, "Advance shipping notice", "AS").statuses("SENT", "RECEIVED", "CANCELLED").initial("SENT").editable().optionalLines()
                .field(t("po", "Purchase order", true)).field(partner("vendor", "Vendor", true)).field(date("shipDate", "Shipped on", true)).field(date("expectedArrival", "Expected arrival", true)).field(t("carrier", "Carrier", false)).field(t("trackingRef", "Tracking reference", false))
                .line(num("poLine", "PO line number", true)).line(new Field("qty", "Quantity shipped", Type.QTY, true))
                .transition(tr("mark_received", "Goods arrived", s("SENT"), "RECEIVED", "src.asn.review")).transition(tr("cancel", "Cancel", s("SENT"), "CANCELLED", "src.asn.review")).build();
        DocType pinv = base(PORTALINV, "Supplier invoice submission", "PI").statuses("SUBMITTED", "ACCEPTED", "REJECTED").initial("SUBMITTED").editable().optionalLines()
                .line(new Field("poLine", "Order line number (W2: invoice with lines)", Type.NUMBER, false)).line(new Field("qty", "Quantity invoiced", Type.QTY, false)).line(new Field("unitPrice", "Unit price, minor units", Type.MONEY, false)).line(new Field("taxAmount", "Tax on the line as printed, minor units", Type.MONEY, false))
                .field(Field.enumOf("docKind", "Invoice or credit memo (W2)", false, "INVOICE", "CREDIT_MEMO")).field(t("creditFor", "Invoice number a credit memo reverses (W2)", false)).field(money("taxAmount", "Tax total as printed (W2)", false))
                .field(t("po", "Purchase order", true)).field(partner("vendor", "Vendor", true)).field(t("invoiceNumber", "Supplier's invoice number", true)).field(date("invoiceDate", "Invoice date", true)).field(money("amount", "Invoice total as printed", true))
                .field(new Field("currency", "Currency", Type.CURRENCY, true)).field(t("note", "Note", false))
                .transition(tr("accept", "Accept for processing", s("SUBMITTED"), "ACCEPTED", "src.portalinv.review", t("ivNumber", "Invoice document created in Materials Management (optional)", false)))
                .transition(tr("reject", "Reject", s("SUBMITTED"), "REJECTED", "src.portalinv.review", t("reason", "Reason", true))).build();
        DocType query = base(SUPQUERY, "Supplier query or dispute", "SQ").statuses("OPEN", "ANSWERED", "CLOSED").initial("OPEN").editable("OPEN").partner("vendor", "VENDOR")
                .field(t("subject", "Subject", true)).field(partner("vendor", "Vendor", true)).field(Field.enumOf("category", "Kind", true, "QUERY", "DISPUTE")).field(t("relatedDoc", "Related document (order, invoice...)", false)).field(ta("text", "First message", true))
                .transition(tr("reply", "Reply to the supplier", s("OPEN", "ANSWERED"), "ANSWERED", "src.supquery.reply", ta("text", "Reply", true))).transition(tr("close", "Close", s("OPEN", "ANSWERED"), "CLOSED", "src.supquery.reply")).build();
        DocType alert = base(SRCALERT, "Sourcing alert", "AL").statuses("OPEN", "ACKNOWLEDGED").initial("OPEN").editable()
                .field(Field.enumOf("type", "Type", true, "CONTRACT_EXPIRY", "OBLIGATION_OVERDUE", "RISK_TIER_CHANGE", "MAVERICK_SPEND", "DOCUMENT_EXPIRY", "QUALIFICATION_EXPIRY")).field(partner("vendor", "Vendor", false)).field(t("reference", "Reference", false)).field(t("message", "Message", true))
                .transition(tr("acknowledge", "Acknowledge", s("OPEN"), "ACKNOWLEDGED", "src.srcalert.acknowledge")).build();
        DocType score = base(SCORECARD, "Supplier scorecard", "SC").statuses("CURRENT", "SUPERSEDED").initial("CURRENT").editable()
                .field(partner("vendor", "Vendor", true)).field(date("from", "Period from", true)).field(date("to", "Period to", true)).field(num("otifBp", "On time in full (basis points)", false)).field(num("qualityBp", "Quality acceptance (basis points)", false))
                .field(num("responseBp", "Responsiveness (basis points)", false)).field(num("overall", "Overall score (0-100)", true)).field(t("tier", "Tier", true)).build();
        DocType risk = base(RISKSNAP, "Supplier risk snapshot", "RS").statuses("CURRENT", "SUPERSEDED").initial("CURRENT").editable()
                .field(partner("vendor", "Vendor", true)).field(num("score", "Risk score (0-100, higher is riskier)", true)).field(t("tier", "Risk tier", true)).build();
        DocType obl = base(OBLIGATION, "Contract obligation / milestone", "OB").statuses("OPEN", "DONE", "OVERDUE", "WAIVED").initial("OPEN").editable("OPEN")
                .field(Field.doc("contract", "Contract", true, CONTRACT)).field(Field.enumOf("kind", "Kind", true, "MILESTONE", "OBLIGATION", "DELIVERABLE", "PAYMENT_TERM")).field(t("description", "Description", true)).field(t("owner", "Owner (login or name)", true)).field(date("dueDate", "Due date", true))
                .transition(tr("complete", "Mark done", s("OPEN", "OVERDUE"), "DONE", "src.obligation.manage")).transition(tr("waive", "Waive", s("OPEN", "OVERDUE"), "WAIVED", "src.obligation.manage", t("reason", "Reason", true))).build();
        DocType sav = base(SAVING, "Savings initiative", "SV").statuses("DRAFT", "CONFIRMED", "CLOSED").editable("DRAFT").company("companyCode").currency("currency")
                .field(t("title", "Title", true)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("currency", "Currency", Type.CURRENCY, true)).field(Field.ref("category", "Category", false, CATEGORY))
                .field(new Field("material", "Material", Type.MATERIAL, true)).field(partner("vendor", "Vendor", true)).field(Field.doc("contract", "Contract", false, CONTRACT)).field(money("baselineUnitPrice", "Baseline unit price (what you paid or would pay without the deal)", true))
                .field(money("negotiatedUnitPrice", "Negotiated unit price", true)).field(new Field("annualQty", "Expected annual quantity", Type.QTY, true)).field(date("startDate", "Effective from (realised savings count orders from this date)", true))
                .transition(tr("confirm", "Confirm", s("DRAFT"), "CONFIRMED", "src.saving.confirm")).transition(tr("close", "Close", s("CONFIRMED"), "CLOSED", "src.saving.confirm")).build();
        DocType pb = base(PLAYBOOK, "Category strategy playbook", "PB").statuses("DRAFT", "PUBLISHED", "RETIRED").editable("DRAFT", "PUBLISHED")
                .field(Field.ref("category", "Category", true, CATEGORY)).field(t("title", "Title", true)).field(Field.enumOf("strategy", "Strategy", true, "CONSOLIDATE", "COMPETE", "PARTNER", "LEVERAGE", "MAINTAIN"))
                .field(ta("objectives", "Objectives", false)).field(ta("levers", "Sourcing levers", false)).field(ta("risks", "Risks and mitigations", false)).field(date("reviewDate", "Review date", false))
                .transition(tr("publish", "Publish", s("DRAFT"), "PUBLISHED", "src.playbook.publish")).transition(tr("retire", "Retire", s("DRAFT", "PUBLISHED"), "RETIRED", "src.playbook.publish")).build();
        return List.of(qn, resp, auc, aucbid, supdoc, prof, acct, ack, asn, pinv, query, alert, score, risk, obl, sav, pb);
    }

    static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE_ID, R_CLAUSE, "Contract clause library", List.of(t("name", "Title", true), ta("text", "Clause wording (placeholder text only: have your legal team set the real wording)", true), bool("mandatory", "Mandatory in every contract made from a template that lists it")), "clause"),
                new RefKind(MODULE_ID, R_CTEMPLATE, "Contract templates", List.of(t("name", "Name", true), t("clauses", "Clause codes in order (comma-separated)", true), num("termMonths", "Term in months", false), bool("autoRenew", "Renew automatically"),
                        num("renewalMonths", "Renewal term in months", false), num("noticeDays", "Notice period in days", false), t("paymentTerms", "Payment terms", false)), "ctemplate"),
                new RefKind(MODULE_ID, R_SUP_DOCTYPE, "Supplier document types (certificates, insurance, bank proof...)", List.of(t("name", "Name", true), bool("required", "Required before a supplier can be approved"), bool("validityRequired", "Needs a validity date")), "supdoctype"),
                new RefKind(MODULE_ID, R_COUNTRY_RISK, "Country risk scores (geopolitical signal of the supplier risk score)", List.of(t("name", "Country", true), num("riskScore", "Risk score 0-100 (your own assessment; higher is riskier)", true)), "countryrisk"));
    }

    static List<RefSeed> demoReferenceData() {
        return List.of(
                new RefSeed(R_SUP_DOCTYPE, "ISO_CERT", Map.of("name", "Quality certificate (demo)", "required", false, "validityRequired", true)),
                new RefSeed(R_SUP_DOCTYPE, "INSURANCE", Map.of("name", "Insurance certificate (demo)", "required", false, "validityRequired", true)),
                new RefSeed(R_SUP_DOCTYPE, "BANK_PROOF", Map.of("name", "Bank account proof (demo)", "required", false, "validityRequired", false)),
                new RefSeed(R_CLAUSE, "PAYMENT", Map.of("name", "Payment (demo wording)", "text", "Invoices are payable within the period stated in this contract. (Demo wording: replace with text approved by your legal team.)", "mandatory", true)),
                new RefSeed(R_CLAUSE, "TERMINATION", Map.of("name", "Termination (demo wording)", "text", "Either party may terminate with the notice period stated in this contract. (Demo wording: replace with text approved by your legal team.)", "mandatory", true)),
                new RefSeed(R_CLAUSE, "CONFIDENTIALITY", Map.of("name", "Confidentiality (demo wording)", "text", "Each party keeps the other's information confidential. (Demo wording: replace with text approved by your legal team.)", "mandatory", false)),
                new RefSeed(R_CTEMPLATE, "SUPPLY", Map.of("name", "Supply agreement (demo template)", "clauses", "PAYMENT,TERMINATION,CONFIDENTIALITY", "termMonths", 12L, "autoRenew", false, "renewalMonths", 12L, "noticeDays", 60L, "paymentTerms", "Net 30")),
                new RefSeed(R_COUNTRY_RISK, "IN", Map.of("name", "India (demo score, not a real assessment)", "riskScore", 30L)),
                new RefSeed(R_COUNTRY_RISK, "XX", Map.of("name", "Demo high-risk country (invented score)", "riskScore", 90L)));
    }
}
