package com.alphaxine.alphavyne.fi.api;

import static com.alphaxine.alphavyne.fi.api.FiDocTypes.MODULE;
import static com.alphaxine.alphavyne.fi.api.FiTax.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;

/** The tax structure: reference data (tax codes, tax rules), recorded provider requests and manually captured inbound tax documents. No statutory content: everything here is entered by the customer. */
final class FiTaxTypes {
    private FiTaxTypes() {}

    static List<DocType> docTypes() {
        DocType req = DocType.of(MODULE, TAXREQ, "Tax service request").prefix("TQ").statuses("RECORDED").initial("RECORDED").editable()
                .field(Field.enumOf("providerKind", "Service", true, KINDS)).field(Field.enumOf("operation", "Operation", true, "SUBMIT", "CANCEL", "STATUS_CHECK", "FILE"))
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("relatedKind", "Related document kind (free text, for example SD_BILLING)", Type.TEXT, false))
                .field(new Field("relatedNumber", "Related document number (free text; not checked)", Type.TEXT, false)).field(new Field("note", "Note", Type.TEXT, false))
                .field(Field.enumOf("delivery", "Delivery (set by the system)", false, NOT_TRANSMITTED, SENT, FAILED, NOT_CONFIGURED)).field(new Field("result", "Outcome reported by the adapter (set by the system)", Type.TEXT, false))
                .field(new Field("summary", "Neutral summary recorded with the request (internal; not a statutory payload)", Type.TEXTAREA, false))
                .transition(new Transition("retry", "Offer to the adapter again", List.of("RECORDED"), "RECORDED", P_TAXREQ_RETRY)).build();
        DocType in = DocType.of(MODULE, TAXINBOUND, "Inbound tax document (manual capture)").prefix("TI").statuses("CAPTURED", "RECONCILED", "WAIVED").initial("CAPTURED").editable("CAPTURED")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true))
                .field(Field.enumOf("documentType", "What was received", true, "EWAYBILL", "EINVOICE"))
                .field(new Field("portalReference", "E-way bill number or invoice reference number, typed exactly as received (free text; not validated against any portal)", Type.TEXT, true))
                .field(new Field("supplier", "Supplier", Type.PARTNER, true)).field(new Field("supplierDocument", "Supplier's invoice number as printed", Type.TEXT, true))
                .field(new Field("docDate", "Document date", Type.DATE, true)).field(new Field("currency", "Currency", Type.CURRENCY, true))
                .field(new Field("netAmount", "Net amount as shown (minor units)", Type.MONEY, true)).field(new Field("taxAmount", "Tax amount as shown (minor units)", Type.MONEY, true))
                .field(new Field("receiptReference", "Goods receipt or delivery reference (free text)", Type.TEXT, false)).field(new Field("validUntil", "Valid until, as shown (date)", Type.DATE, false))
                .field(new Field("note", "Note", Type.TEXT, false))
                .field(Field.enumOf("reconcileResult", "Reconciliation result (set by the system)", false, "MATCHED", "MISMATCH", "NOT_IN_BOOKS", "MANUAL_MATCH"))
                .field(new Field("matchedKind", "Booked document kind (set by the system or the manual match)", Type.TEXT, false)).field(new Field("matchedNumber", "Booked document number", Type.TEXT, false))
                .field(new Field("differences", "Differences found (set by the system)", Type.TEXTAREA, false))
                .amount("netAmount").partner("supplier", "VENDOR")
                .transition(new Transition("reconcile", "Reconcile with the books", List.of("CAPTURED", "RECONCILED"), "RECONCILED", P_TAXINBOUND_RECONCILE))
                .transition(new Transition("match", "Match manually", List.of("CAPTURED", "RECONCILED"), "RECONCILED", P_TAXINBOUND_MATCH, false,
                        List.of(new Field("matchedKind", "Booked document kind", Type.TEXT, true), new Field("matchedNumber", "Booked document number", Type.TEXT, true), new Field("note", "Why (required)", Type.TEXT, true))))
                .transition(new Transition("waive", "Waive (no reconciliation needed)", List.of("CAPTURED", "RECONCILED"), "WAIVED", P_TAXINBOUND_WAIVE, false,
                        List.of(new Field("reason", "Reason (required)", Type.TEXT, true)))).build();
        return List.of(req, in);
    }

    static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, TAX_CODE, "Tax codes (code = the value documents carry; you define them: no code, rate or jurisdiction list ships with the product)",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("direction", "Used on", true, INPUT, OUTPUT, BOTH), new Field("jurisdiction", "Jurisdiction (free text)", Type.TEXT, false),
                                new Field("note", "Note", Type.TEXT, false)), "taxcode"),
                new RefKind(MODULE, TAX_RULE, "Tax rules (code = your rule id; a rate, validity and posting key for one component of a tax code: you supply every value, none ships; empty by default)",
                        List.of(new Field("name", "Name", Type.TEXT, false), Field.ref("taxCode", "Tax code", true, TAX_CODE), new Field("component", "Component name (your own, for example the name of a tax head)", Type.TEXT, true),
                                new Field("jurisdiction", "Jurisdiction (free text)", Type.TEXT, false), new Field("rateBp", "Rate in basis points (1% = 100); 0 is an explicit zero rate", Type.NUMBER, true),
                                new Field("validFrom", "Valid from", Type.DATE, true), new Field("validTo", "Valid to (blank = open)", Type.DATE, false),
                                new Field("companyCode", "Company code (blank = all)", Type.COMPANY, false),
                                new Field("determinationKey", "Value of 'Tax code' in Account determination that selects the tax account (blank = the tax code)", Type.TEXT, false),
                                new Field("appliesTo", "GST determination (A-1303): applies only when the scope of the supply is this (for example INTRA or INTER); blank = always", Type.TEXT, false),
                                new Field("rcmLiabilityKey", "GST determination: Tax code value in Account determination for the reverse-charge liability (purchases on reverse charge)", Type.TEXT, false),
                                new Field("itcIneligibleKey", "GST determination: Tax code value for tax that is not creditable (ineligible)", Type.TEXT, false),
                                new Field("itcBlockedKey", "GST determination: Tax code value for tax whose credit is blocked", Type.TEXT, false)), "taxrule"));
    }
}
