package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Gap wave 3 Finance, receivables and payroll postings: FI-089 customer advance as a special G/L item (own reconciliation account of the receivable sub-ledger, optional tax on the advance with its adjustment against the
 * invoice, application and refund) and FI-159 payroll journal by component. Accounts come from account determination; none is mapped by the migration. Both default off.
 */
public final class FiW3Ar {
    private FiW3Ar() {}

    public static final String ADVANCE = "ADVRECEIPT", PAYROLL = "PAYROLLJRN", NETTING = "NETTING";
    public static final String CFG_NETTING = "fi.netting.enabled", EV_NETTING = "PARTNER_NETTING", P_NETTING_POST = "fi.netting.post";
    public static final String CFG_ADVANCE = "fi.ar.advance.enabled", CFG_PAYROLL = "fi.payroll.posting.enabled";
    public static final String EV_ADVANCE = "CUSTOMER_ADVANCE", EV_ADVANCE_TAX_ADJUST = "CUSTOMER_ADVANCE_TAX_ADJUST", EV_ADVANCE_REFUND = "CUSTOMER_ADVANCE_REFUND", EV_PAYROLL = "PAYROLL_JOURNAL";
    public static final String P_ADV_POST = "fi.advreceipt.post", P_ADV_APPLY = "fi.advreceipt.apply", P_ADV_TAX = "fi.advreceipt.taxadjust", P_ADV_REFUND = "fi.advreceipt.refund", P_PAYROLL_POST = "fi.payrolljrn.post";
    public static final List<String> PAYROLL_COMPONENTS = List.of("EXPENSE", "EMPLOYER_COST", "NET_PAY", "STATUTORY", "EMPLOYER_PAYABLE", "OTHER_DEDUCTIONS");

    public static List<PermissionDef> permissions() { return List.of(); }

    public static List<DocType> docTypes() {
        return List.of(
                DocType.of("fi", ADVANCE, "Customer advance").prefix("AR").statuses("DRAFT", "OPEN", "CANCELLED").editable("DRAFT").optionalLines()
                        .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("customer", "Customer", Type.PARTNER, true)).partner("customer", "CUSTOMER").field(new Field("postingDate", "Date received", Type.DATE, true)).date("postingDate")
                        .field(new Field("amount", "Amount received including tax, minor units", Type.MONEY, true)).amount("amount").field(new Field("taxAmount", "Tax included in the advance, minor units (blank = none; see FI-126 for the working)", Type.MONEY, false))
                        .field(new Field("currency", "Currency", Type.CURRENCY, true)).field(new Field("bankReference", "Bank reference", Type.TEXT, false)).field(new Field("taxWorking", "Reference of the saved statutory working for the tax", Type.TEXT, false))
                        .transition(new Transition("post", "Post the advance", List.of("DRAFT"), "OPEN", P_ADV_POST, true))
                        .transition(new Transition("apply", "Apply to invoices", List.of("OPEN"), "OPEN", P_ADV_APPLY, false, List.of(new Field("documents", "Accounting documents of the open invoices, separated by commas", Type.TEXT, true))))
                        .transition(new Transition("taxadjust", "Adjust the tax against an invoice", List.of("OPEN"), "OPEN", P_ADV_TAX, true,
                                List.of(new Field("taxAmount", "Tax to set off, minor units", Type.MONEY, true), new Field("invoice", "Invoice it is set off against", Type.TEXT, true), new Field("postingDate", "Posting date", Type.DATE, true))))
                        .transition(new Transition("refund", "Refund the unapplied part", List.of("OPEN"), "OPEN", P_ADV_REFUND, true, List.of(new Field("postingDate", "Posting date", Type.DATE, true))))
                        .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", "fi." + ADVANCE.toLowerCase() + ".update")).build(),
                DocType.of("fi", NETTING, "Partner netting (receivable against payable)").prefix("NT").statuses("DRAFT", "POSTED", "CANCELLED").editable("DRAFT")
                        .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("partner", "Business partner (both customer and vendor)", Type.PARTNER, true)).partner("partner", "CUSTOMER")
                        .field(new Field("postingDate", "Posting date", Type.DATE, true)).date("postingDate").field(new Field("currency", "Currency of the items", Type.CURRENCY, true))
                        .field(new Field("receivables", "Accounting documents of the customer invoices, separated by commas", Type.TEXT, true)).field(new Field("payables", "Accounting documents of the vendor invoices, separated by commas", Type.TEXT, true))
                        .field(new Field("reference", "Reference (netting agreement)", Type.TEXT, false))
                        .transition(new Transition("post", "Post the netting and clear both sides", List.of("DRAFT"), "POSTED", P_NETTING_POST, true))
                        .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", "fi." + NETTING.toLowerCase() + ".update")).build(),
                DocType.of("fi", PAYROLL, "Payroll journal").prefix("PJ").statuses("DRAFT", "POSTED", "CANCELLED").editable("DRAFT")
                        .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("postingDate", "Posting date", Type.DATE, true)).date("postingDate")
                        .field(new Field("period", "Payroll period (YYYY-MM)", Type.TEXT, true)).field(new Field("payrollRun", "Payroll run reference", Type.TEXT, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                        .line(Field.enumOf("component", "Component", true, PAYROLL_COMPONENTS.toArray(new String[0]))).line(new Field("amount", "Amount, minor units", Type.MONEY, true))
                        .line(new Field("costCentre", "Cost centre (expense lines)", Type.TEXT, false)).line(new Field("memo", "Memo", Type.TEXT, false))
                        .transition(new Transition("post", "Post to the ledger", List.of("DRAFT"), "POSTED", P_PAYROLL_POST, true))
                        .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", "fi." + PAYROLL.toLowerCase() + ".update")).build());
    }
}
