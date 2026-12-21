package com.alphaxine.alphavyne.fi.api;

import static com.alphaxine.alphavyne.fi.api.FiA2Pay.*;
import static com.alphaxine.alphavyne.fi.api.FiDocTypes.MODULE;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;

/** Wave A2 payables documents and reference kinds (A-1302). Business rules beyond field typing are in the hooks and validators of the module. */
final class FiA2PayTypes {
    private FiA2PayTypes() {}

    private static DocType.Builder lines(DocType.Builder b) {
        return b.line(Field.ref("category", "Expense category (the account comes from account determination)", true, AP_EXPENSE_CATEGORY)).line(new Field("description", "Description", Type.TEXT, false))
                .line(new Field("net", "Net amount", Type.MONEY, true)).line(new Field("tax", "Input tax shown on the invoice (minor units; typed, the tax engine is not used here)", Type.MONEY, false))
                .line(new Field("costCentre", "Cost centre (ledger dimension)", Type.TEXT, false)).line(new Field("project", "Project (ledger dimension)", Type.TEXT, false)).line(new Field("wbs", "WBS element of the project", Type.TEXT, false));
    }

    static List<DocType> docTypes() {
        DocType inv = lines(DocType.of(MODULE, NONPO_INVOICE, "Vendor invoice without purchase order").prefix("NP").statuses("DRAFT", "POSTED", "REJECTED", "REVERSED", "CANCELLED").editable("DRAFT"))
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("vendor", "Vendor", Type.PARTNER, true)).field(new Field("docDate", "Invoice and posting date", Type.DATE, true))
                .field(new Field("currency", "Currency", Type.CURRENCY, true)).field(new Field("exchangeRate", "Exchange rate to the company currency (foreign currency only; keyed, never invented)", Type.TEXT, false))
                .field(new Field("vendorInvoiceNo", "Vendor's invoice number", Type.TEXT, true)).field(new Field("narration", "Narration", Type.TEXT, false))
                .field(new Field("fiNumber", "Accounting document (set by the system)", Type.TEXT, false)).partner("vendor", "VENDOR")
                .transition(new Transition("post", "Approve and post", List.of("DRAFT"), "POSTED", P_NONPO_POST, true))
                .transition(new Transition("reject", "Reject", List.of("DRAFT"), "REJECTED", P_NONPO_POST))
                .transition(new Transition("reverse", "Reverse", List.of("POSTED"), "REVERSED", P_NONPO_POST, false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", "fi.nonpo_invoice.update")).build();
        DocType memo = lines(DocType.of(MODULE, VENDOR_MEMO, "Vendor credit or debit memo").prefix("VM").statuses("DRAFT", "POSTED", "REVERSED", "CANCELLED").editable("DRAFT"))
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("vendor", "Vendor", Type.PARTNER, true)).field(Field.enumOf("memoType", "Credit memo (vendor owes us) or debit memo (vendor charges more)", true, "CREDIT", "DEBIT"))
                .field(new Field("docDate", "Memo and posting date", Type.DATE, true)).field(new Field("currency", "Currency", Type.CURRENCY, true)).field(new Field("exchangeRate", "Exchange rate (foreign currency only)", Type.TEXT, false))
                .field(new Field("vendorRef", "Vendor's credit or debit note number", Type.TEXT, true)).field(new Field("againstInvoice", "Accounting document of the invoice it corrects (optional; a credit memo is linked for TDS when TDS payable is on)", Type.TEXT, false))
                .field(new Field("reason", "Reason", Type.TEXT, true)).field(new Field("fiNumber", "Accounting document (set by the system)", Type.TEXT, false)).partner("vendor", "VENDOR")
                .transition(new Transition("post", "Approve and post", List.of("DRAFT"), "POSTED", P_MEMO_POST, true))
                .transition(new Transition("reverse", "Reverse", List.of("POSTED"), "REVERSED", P_MEMO_POST, false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", "fi.vendor_memo.update")).build();
        DocType bank = DocType.of(MODULE, VENDOR_BANK_CHANGE, "Vendor bank detail change request (four eyes)").prefix("VB").statuses("DRAFT", "APPLIED", "REJECTED").editable("DRAFT").company(null).date(null).currency(null)
                .field(new Field("vendor", "Vendor", Type.PARTNER, true)).field(new Field("bankCode", "Code of the bank record (existing code changes it, new code adds it; 1-20 of A-Z 0-9 _ -)", Type.TEXT, true))
                .field(new Field("accountName", "Account holder name", Type.TEXT, true)).field(new Field("accountNumber", "Account number", Type.TEXT, true)).field(new Field("ifsc", "IFSC", Type.TEXT, false))
                .field(new Field("bankName", "Bank name", Type.TEXT, false)).field(new Field("branch", "Branch", Type.TEXT, false)).field(new Field("swift", "SWIFT / BIC or IBAN (foreign vendors)", Type.TEXT, false))
                .field(new Field("currency", "Account currency", Type.CURRENCY, false)).field(new Field("isDefault", "Use as the vendor's payment account", Type.BOOL, false))
                .field(new Field("deactivate", "Switch this bank record off", Type.BOOL, false)).field(new Field("reason", "Reason and how the change was verified with the vendor", Type.TEXT, true))
                .transition(new Transition("apply", "Approve and apply (a second person)", List.of("DRAFT"), "APPLIED", P_BANKCHANGE_APPLY))
                .transition(new Transition("reject", "Reject", List.of("DRAFT"), "REJECTED", P_BANKCHANGE_APPLY)).build();
        DocType pay = DocType.of(MODULE, VENDOR_PAY, "Manual vendor payment, payment on account or advance").prefix("VP").statuses("DRAFT", "POSTED", "REVERSED", "CANCELLED").editable("DRAFT")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("vendor", "Vendor", Type.PARTNER, true))
                .field(Field.enumOf("payKind", "PAYMENT settles the listed documents; ON_ACCOUNT and ADVANCE leave an open debit item on the vendor", true, "PAYMENT", "ON_ACCOUNT", "ADVANCE"))
                .field(new Field("docDate", "Payment date", Type.DATE, true)).field(new Field("currency", "Currency", Type.CURRENCY, true)).field(new Field("exchangeRate", "Exchange rate (foreign currency only; blank = the master-data rate of the date)", Type.TEXT, false))
                .field(new Field("amount", "Amount paid (before withholding)", Type.MONEY, true)).field(new Field("reference", "Bank reference or advance purpose", Type.TEXT, false))
                .field(new Field("fiNumber", "Accounting document (set by the system)", Type.TEXT, false)).amount("amount").partner("vendor", "VENDOR").optionalLines()
                .line(new Field("document", "Accounting document number of the invoice or credit memo to settle", Type.TEXT, true))
                .transition(new Transition("post", "Approve and post", List.of("DRAFT"), "POSTED", P_PAY_POST, true))
                .transition(new Transition("apply", "Apply the open advance or payment on account to invoices", List.of("POSTED"), "POSTED", P_PAY_POST, false, List.of(new Field("documents", "Accounting document numbers of the invoices, comma separated", Type.TEXT, true))))
                .transition(new Transition("reverse", "Reverse", List.of("POSTED"), "REVERSED", P_PAY_POST, false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", "fi.vendor_pay.update")).build();
        DocType claim = DocType.of(MODULE, EXPENSE_CLAIM, "Employee expense claim").prefix("EC").statuses("DRAFT", "SUBMITTED", "APPROVED", "POSTED", "PAID", "REJECTED", "CANCELLED").editable("DRAFT")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("employee", "Employee number (HR)", Type.TEXT, true)).field(new Field("docDate", "Claim date", Type.DATE, true))
                .field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true)).field(new Field("purpose", "Purpose of the expenses", Type.TEXT, true))
                .field(new Field("fiNumber", "Accounting document of the booking (set by the system)", Type.TEXT, false)).field(new Field("payFiNumber", "Accounting document of the reimbursement (set by the system)", Type.TEXT, false))
                .line(new Field("expenseDate", "Date of the expense", Type.DATE, true)).line(Field.ref("category", "Expense category", true, CLAIM_CATEGORY)).line(new Field("description", "Description", Type.TEXT, false))
                .line(new Field("amount", "Amount", Type.MONEY, true)).line(new Field("receiptRef", "Receipt reference", Type.TEXT, false))
                .line(new Field("costCentre", "Cost centre (ledger dimension)", Type.TEXT, false)).line(new Field("project", "Project (ledger dimension)", Type.TEXT, false)).line(new Field("wbs", "WBS element of the project", Type.TEXT, false))
                .line(new Field("rebillable", "To be re-billed to the client of the project (PS-026; read by the project's re-billable expense report, nothing is billed by this flag)", Type.BOOL, false))
                .transition(new Transition("submit", "Submit", List.of("DRAFT"), "SUBMITTED", P_CLAIM_SUBMIT))
                .transition(new Transition("approve", "Approve", List.of("SUBMITTED"), "APPROVED", P_CLAIM_APPROVE, true))
                .transition(new Transition("reject", "Reject", List.of("SUBMITTED"), "REJECTED", P_CLAIM_APPROVE, false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("post", "Book the claim", List.of("APPROVED"), "POSTED", P_CLAIM_POST))
                .transition(new Transition("pay", "Pay the reimbursement", List.of("POSTED"), "PAID", P_CLAIM_PAY, true, List.of(new Field("paymentReference", "Payment reference (bank transfer, voucher)", Type.TEXT, true), new Field("payDate", "Payment date", Type.DATE, false))))
                .transition(new Transition("cancel", "Cancel (an unposted claim) or reverse the booking (a posted, unpaid claim)", List.of("DRAFT", "SUBMITTED", "APPROVED", "POSTED"), "CANCELLED", P_CLAIM_POST)).build();
        return List.of(inv, memo, bank, pay, claim);
    }

    static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, VENDOR_BANK, "Vendor bank accounts (code of your choice; changes need a second person while fi.ap.vendorbank.four_eyes is on; a change holds payment for fi.ap.vendorbank.hold_days)",
                        List.of(new Field("vendor", "Vendor", Type.PARTNER, true), new Field("accountName", "Account holder name", Type.TEXT, true), new Field("accountNumber", "Account number", Type.TEXT, true),
                                new Field("ifsc", "IFSC (checked only against fi.bank.ifsc_pattern when set)", Type.TEXT, false), new Field("bankName", "Bank name", Type.TEXT, false), new Field("branch", "Branch", Type.TEXT, false),
                                new Field("swift", "SWIFT / BIC or IBAN", Type.TEXT, false), new Field("currency", "Account currency", Type.CURRENCY, false), new Field("isDefault", "Payment account of the vendor", Type.BOOL, false),
                                new Field("verifiedBy", "Verified by (set by the system when a second person applies the change)", Type.TEXT, false), new Field("verifiedAt", "Verified on (set by the system)", Type.TEXT, false), new Field("changedBy", "Changed by (set by the system)", Type.TEXT, false),
                                new Field("changedAt", "Changed on (set by the system)", Type.TEXT, false), new Field("heldUntil", "Payment held until (set by the system)", Type.TEXT, false), new Field("changeRequest", "Change request (set by the system)", Type.TEXT, false)), "vendorbank"),
                new RefKind(MODULE, AP_EXPENSE_CATEGORY, "Expense categories of non-PO vendor invoices and memos (rent, SaaS, professional fees); the G/L account is set per category in account determination (key EXPENSE, material group = the code)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("description", "Description", Type.TEXT, false)), "apexpensecat"),
                new RefKind(MODULE, CLAIM_CATEGORY, "Expense claim categories (travel, meals): per-line limit and receipt threshold in minor units (blank = none); the account is set in account determination (event EXPENSE_CLAIM_BOOK, key EXPENSE, material group = the code)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("maxAmount", "Largest amount per claim line (minor units)", Type.NUMBER, false), new Field("receiptAbove", "Receipt reference required above this line amount (minor units)", Type.NUMBER, false)), "claimcat"));
    }
}
