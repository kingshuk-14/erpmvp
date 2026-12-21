package com.alphaxine.alphavyne.fi.api;

import static com.alphaxine.alphavyne.fi.api.FiDocTypes.MODULE;
import static com.alphaxine.alphavyne.fi.api.FiTds.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;

/**
 * TDS reference data and documents (WP-02). The signed rate table (TDSCODE) is reference data that ships EMPTY; this file contains no rate, threshold, section reference or nature code.
 * TDSENTRY rows are created only by the cash application (and later the payment run), never by hand: the DocEngine hook refuses a create.
 */
final class FiTdsTypes {
    private FiTdsTypes() {}

    static List<DocType> docTypes() {
        DocType entry = DocType.of(MODULE, TDSENTRY, "TDS entry").prefix("TE").statuses(S_OPEN, S_MATCHED_26AS, S_WRITTEN_OFF, S_REVERSED).initial(S_OPEN).editable()
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("party", "Party (customer for a receivable, vendor for a payable)", Type.PARTNER, true))
                .field(Field.enumOf("direction", "Direction", true, RECEIVABLE, PAYABLE)).field(new Field("tan", "TAN of the deductor", Type.TEXT, false))
                .field(new Field("tdsCode", "TDS code", Type.TEXT, true)).field(new Field("sectionRef", "Section reference of the code (opaque text, as signed)", Type.TEXT, false))
                .field(new Field("taxYear", "Tax year (1 April - 31 March, for example 2026-27)", Type.TEXT, true)).field(new Field("quarter", "Quarter of the tax year (Q1-Q4)", Type.TEXT, false))
                .field(new Field("docDate", "Date of the receipt or payment", Type.DATE, true)).field(new Field("currency", "Currency", Type.CURRENCY, true))
                .field(new Field("baseMinor", "Deduction base (minor units)", Type.MONEY, true)).field(new Field("rateBp", "Rate in basis points as of the posting", Type.NUMBER, true))
                .field(new Field("expectedMinor", "Deduction expected by the rate table (minor units)", Type.MONEY, false)).field(new Field("deductedMinor", "Deducted (minor units)", Type.MONEY, true))
                .field(new Field("sourceDoc", "Source document: the invoice (accounting document) or the payment run line", Type.TEXT, false))
                .field(new Field("receiptNumber", "Receipt or payment run that carried the deduction", Type.TEXT, false))
                .field(new Field("fiNumber", "Accounting document of the TDS posting (set by the system)", Type.TEXT, false))
                .field(new Field("challan", "Challan that deposited this deduction (payable side; set by the system)", Type.TEXT, false))
                .field(new Field("certificateRef", "Certificate reference once received (blank = not received)", Type.TEXT, false)).field(new Field("reason", "Note", Type.TEXT, false))
                .amount("deductedMinor").partner("party", null)
                .transition(new Transition("certificate", "Record the certificate received", List.of(S_OPEN, S_MATCHED_26AS), S_OPEN, P_MANAGE, false,
                        List.of(new Field("certificateRef", "Certificate reference (as printed)", Type.TEXT, true))))
                .transition(new Transition("match26as", "Confirm a Form 26AS match", List.of(S_OPEN), S_MATCHED_26AS, P_MANAGE, false,
                        List.of(new Field("row", "Imported 26AS row number (TDS26AS)", Type.TEXT, true)))).build();
        DocType wo = DocType.of(MODULE, TDSWRITEOFF, "TDS write-off").prefix("TW").statuses("DRAFT", "POSTED", "CANCELLED").editable("DRAFT")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("docDate", "Posting date", Type.DATE, true)).field(new Field("currency", "Currency", Type.CURRENCY, true))
                .field(Field.doc("tdsEntry", "TDS entry (receivable) to write off", true, TDSENTRY)).field(new Field("amountMinor", "Amount to write off (minor units, at most what is still open on the entry)", Type.MONEY, true))
                .field(new Field("reason", "Reason (required)", Type.TEXT, true)).field(new Field("approvedBy", "Approved by (user name of a person other than the one who posts)", Type.TEXT, true))
                .field(new Field("fiNumber", "Accounting document (set by the system)", Type.TEXT, false)).amount("amountMinor")
                .transition(new Transition("post", "Write off", List.of("DRAFT"), "POSTED", P_WRITEOFF))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", P_WRITEOFF)).build();
        DocType exc = DocType.of(MODULE, TDSEXC, "TDS exception").prefix("TX").statuses("OPEN", "RESOLVED").initial("OPEN").editable()
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("party", "Party", Type.PARTNER, true)).field(new Field("docDate", "Date", Type.DATE, true))
                .field(new Field("currency", "Currency", Type.CURRENCY, true)).field(Field.enumOf("direction", "Direction", true, RECEIVABLE, PAYABLE))
                .field(new Field("reasonCode", "Why Finance has to decide (set by the system)", Type.TEXT, true)).field(new Field("receiptNumber", "Receipt or payment run", Type.TEXT, false))
                .field(new Field("invoices", "Invoices (accounting documents, comma separated)", Type.TEXT, false)).field(new Field("residualMinor", "Invoice residual before the receipt (minor units)", Type.MONEY, false))
                .field(new Field("receivedMinor", "Amount applied (minor units)", Type.MONEY, false)).field(new Field("actualShortMinor", "Actual shortfall (minor units)", Type.MONEY, false))
                .field(new Field("expectedMinor", "Deduction expected by the rate table (minor units)", Type.MONEY, false)).field(new Field("differenceMinor", "Shortfall minus expected (minor units)", Type.MONEY, false))
                .field(new Field("note", "Detail (set by the system)", Type.TEXT, false)).field(new Field("resolution", "How it was resolved", Type.TEXT, false)).partner("party", null)
                .transition(new Transition("resolve", "Resolve", List.of("OPEN"), "RESOLVED", P_MANAGE, false, List.of(new Field("resolution", "What was decided and done (required)", Type.TEXT, true)))).build();
        DocType as26 = DocType.of(MODULE, TDS26AS, "Form 26AS row (imported)").prefix("TA").statuses("UNMATCHED", "MATCHED").initial("UNMATCHED").editable("UNMATCHED").date("creditDate").currency("currency")
                .field(new Field("companyCode", "Company code (the deductee)", Type.COMPANY, true)).field(new Field("deductorTan", "TAN of the deductor, as shown", Type.TEXT, true))
                .field(new Field("sectionCode", "Section code, as shown (opaque text)", Type.TEXT, true)).field(new Field("taxYear", "Tax year (for example 2026-27)", Type.TEXT, true))
                .field(new Field("creditDate", "Date of credit", Type.DATE, false)).field(new Field("currency", "Currency", Type.CURRENCY, true)).field(new Field("amountMinor", "Tax deducted as shown (minor units)", Type.MONEY, true))
                .field(new Field("reference", "Reference on the statement", Type.TEXT, false)).field(new Field("matchedEntry", "Matched TDS entry (set by the system)", Type.TEXT, false)).amount("amountMinor").build();
        DocType challan = DocType.of(MODULE, TDSCHALLAN, "TDS challan (deposit with the government)").prefix("TC").statuses("DRAFT", "DEPOSITED", "CANCELLED").editable("DRAFT").date("depositDate").currency("currency")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.ref("tdsCode", "TDS code (the section the deposit is for)", true, TDSCODE))
                .field(new Field("sectionCode", "Section reference of the code (opaque text, set by the system)", Type.TEXT, false))
                .field(new Field("taxYear", "Tax year (for example 2026-27)", Type.TEXT, true)).field(Field.enumOf("quarter", "Quarter of the tax year", true, "Q1", "Q2", "Q3", "Q4"))
                .field(new Field("challanNo", "Challan serial number (as printed by the bank)", Type.TEXT, true)).field(new Field("bsrCode", "BSR code of the bank branch (as printed, text)", Type.TEXT, true))
                .field(new Field("depositDate", "Date of deposit", Type.DATE, true)).field(new Field("currency", "Currency", Type.CURRENCY, true))
                .field(new Field("amountMinor", "Amount deposited (minor units); at most the open payable of the section and quarter, and exactly the sum of whole entries", Type.MONEY, true))
                .field(new Field("entries", "TDS entries discharged (comma separated; blank = the oldest entries that add up exactly to the amount)", Type.TEXT, false))
                .field(new Field("fiNumber", "Accounting document of the deposit (set by the system)", Type.TEXT, false)).amount("amountMinor")
                .transition(new Transition("deposit", "Record the deposit and post it", List.of("DRAFT"), "DEPOSITED", P_CHALLAN))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", P_CHALLAN)).build();
        DocType crlink = DocType.of(MODULE, TDSCREDITLINK, "Vendor credit note linked to an invoice (reduces that invoice's TDS base)").prefix("TL").statuses(S_ACTIVE, S_CANCELLED).initial(S_ACTIVE).editable()
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("party", "Vendor", Type.PARTNER, true))
                .field(new Field("creditEntry", "Accounting document of the credit note (a negative vendor item)", Type.TEXT, true)).field(new Field("invoiceEntry", "Accounting document of the invoice it cancels (a positive vendor item of the same vendor and currency)", Type.TEXT, true))
                .field(new Field("note", "Note", Type.TEXT, false)).partner("party", null)
                .transition(new Transition("cancel", "Cancel the link", List.of(S_ACTIVE), S_CANCELLED, P_MANAGE)).build();
        return List.of(entry, wo, exc, as26, challan, crlink);
    }

    static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, TDSCODE, "TDS codes (the signed rate table; code = your identifier. Nothing ships: you load the rows your chartered accountant signs, and a row without sign-off name and date is refused by the engine)",
                        List.of(new Field("name", "Nature of payment", Type.TEXT, false), new Field("itAct2025Ref", "Section reference under the Income-tax Act, 2025 (opaque text, exactly as signed)", Type.TEXT, true),
                                new Field("legacySection1961", "Section of the earlier Act (display only)", Type.TEXT, false), new Field("natureCode", "Nature code (text)", Type.TEXT, false),
                                new Field("formRef", "Certificate form label (display only)", Type.TEXT, false),
                                new Field("rateBp", "Rate in basis points (1% = 100)", Type.NUMBER, true),
                                new Field("thresholdSingleMinor", "Threshold on a single payment (minor units; 0 = none)", Type.NUMBER, true),
                                new Field("thresholdAggregateMinor", "Threshold on the annual aggregate per party and tax year (minor units; 0 = none)", Type.NUMBER, true),
                                Field.enumOf("thresholdBasis", "Threshold basis", true, BASIS_SINGLE_OR_AGGREGATE, BASIS_AGGREGATE, BASIS_ANY),
                                Field.enumOf("baseRule", "Base rule", true, BASE_EX_GST, BASE_GROSS),
                                new Field("effectiveFrom", "Effective from", Type.DATE, true), new Field("effectiveTo", "Effective to (blank = open)", Type.DATE, false),
                                new Field("companyCode", "Company code (blank = all)", Type.COMPANY, false),
                                new Field("tdsPayableAccountKey", "Value of 'Tax code' in Account determination that selects the TDS payable account (blank = this code)", Type.TEXT, false),
                                new Field("tdsReceivableAccountKey", "Value of 'Tax code' in Account determination that selects the TDS receivable account (blank = this code)", Type.TEXT, false),
                                new Field("signOffName", "Signed off by (name of the chartered accountant)", Type.TEXT, false), new Field("signOffDate", "Signed off on", Type.DATE, false),
                                new Field("doNotUse", "Do not use: while true the engine refuses the code and it cannot be assigned to a party (the signed seed marks the purchase-of-goods code this way, A-723). Clear it only on a written decision", Type.BOOL, false)), "tdscode"),
                new RefKind(MODULE, TDSPARTY, "TDS code of a party (code = your identifier; effective-dated: which code applies to a customer's receipts or a vendor's payments from when to when)",
                        List.of(new Field("companyCode", "Company code", Type.COMPANY, true), new Field("party", "Business partner", Type.PARTNER, true), Field.enumOf("direction", "Direction", true, RECEIVABLE, PAYABLE),
                                Field.ref("tdsCode", "TDS code", true, TDSCODE), new Field("validFrom", "Valid from", Type.DATE, true), new Field("validTo", "Valid to (blank = open)", Type.DATE, false),
                                new Field("tan", "TAN of the deductor (receivable: the customer's TAN)", Type.TEXT, false), new Field("pan", "PAN of the party (text, not checked)", Type.TEXT, false),
                                new Field("panAvailable", "PAN furnished by the payee (payable side; false = higher rate or refusal)", Type.BOOL, false),
                                new Field("transportExemptionDeclared", "Declaration for the transport-contractor exemption received (a flag only; the exemption is not modelled)", Type.BOOL, false)), "tdsparty"),
                new RefKind(MODULE, TDSCERT, "Lower or nil deduction certificates (code = your identifier; while valid the certificate replaces the standard rate on the covered base)",
                        List.of(new Field("companyCode", "Company code", Type.COMPANY, true), new Field("party", "Business partner", Type.PARTNER, true), Field.enumOf("direction", "Direction", true, RECEIVABLE, PAYABLE),
                                Field.ref("tdsCode", "TDS code", true, TDSCODE), new Field("certificateNumber", "Certificate number (as printed)", Type.TEXT, true),
                                new Field("validFrom", "Valid from", Type.DATE, true), new Field("validTo", "Valid to", Type.DATE, true),
                                new Field("limitMinor", "Limit on the base covered (minor units; blank = no limit)", Type.NUMBER, false),
                                new Field("rateBp", "Rate while valid in basis points (0 = no deduction)", Type.NUMBER, true)), "tdscert"));
    }
}
