package com.alphaxine.alphavyne.fi.api;

import static com.alphaxine.alphavyne.fi.api.FiDocTypes.MODULE;
import static com.alphaxine.alphavyne.fi.api.FiA1.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;

/** Wave A1 Finance master data (reference kinds) and the master-data change request document. Validation beyond field types is in the module's RefValidators. */
final class FiA1Types {
    private FiA1Types() {}

    static List<DocType> docTypes() {
        return List.of(DocType.of(MODULE, MASTER_CHANGE, "Master data change request (four eyes)").prefix("MC").statuses("DRAFT", "APPLIED", "REJECTED").editable("DRAFT").company(null).date(null).currency(null)
                .field(Field.enumOf("kind", "What is changed", true, PAYMENT_TERM, VENDOR_FI, CUSTOMER_FI, CUSTOMER_SHIPTO, HOUSE_BANK, BANK_ACCOUNT, BANK_MATCH_RULE, ACCOUNT_ALIAS, FiW1.CO_COST_RATE))
                .field(new Field("code", "Code of the record (an existing code changes it, a new code creates it)", Type.TEXT, true))
                .field(new Field("active", "Active after the change (true or false; blank = unchanged, new records are active)", Type.TEXT, false))
                .field(new Field("fieldsText", "New values, one per row: field=value (only the fields to set; a blank value after = clears the field)", Type.TEXTAREA, true))
                .field(new Field("reason", "Reason for the change", Type.TEXT, true))
                .transition(new Transition("apply", "Approve and apply (a second person; goes through the approval chain configured for this document type, if any)", List.of("DRAFT"), "APPLIED", P_MASTER_CHANGE_APPLY, true))
                .transition(new Transition("reject", "Reject", List.of("DRAFT"), "REJECTED", P_MASTER_CHANGE_APPLY)).build());
    }

    static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, PAYMENT_TERM, "Payment terms (net days, baseline rule, instalments; discount tiers are recorded only: a cash discount is not applied by any run, approval A-1000)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("netDays", "Net days from the baseline to the due date", Type.NUMBER, true),
                                Field.enumOf("baseline", "Baseline date (blank = ITEM_DATE)", false, "ITEM_DATE", "MONTH_END"),
                                new Field("instalments", "Instalments, days:basis points separated by commas, adding up to 10000 (e.g. 30:5000,60:5000); invoices with instalments are skipped by the payment run until partial clearing exists", Type.TEXT, false),
                                new Field("discount1Days", "Discount tier 1: days (recorded only)", Type.NUMBER, false), new Field("discount1Bp", "Discount tier 1: basis points (recorded only)", Type.NUMBER, false),
                                new Field("discount2Days", "Discount tier 2: days (recorded only)", Type.NUMBER, false), new Field("discount2Bp", "Discount tier 2: basis points (recorded only)", Type.NUMBER, false),
                                new Field("description", "Description", Type.TEXT, false)), "paymentterm"),
                new RefKind(MODULE, VENDOR_FI, "Vendor Finance data (code = vendor number): payment terms",
                        List.of(Field.ref("paymentTerm", "Payment terms", false, PAYMENT_TERM), Field.enumOf("msmeClass", "MSME class (blank = not an MSME; used by the 45-day control when fi.ap.msme.enabled)", false, "MICRO", "SMALL", "MEDIUM"),
                                new Field("udyamNo", "Udyam registration number (checked only against fi.ap.msme.udyam_pattern when set)", Type.TEXT, false), new Field("note", "Note", Type.TEXT, false)), "vendorfi"),
                new RefKind(MODULE, CUSTOMER_FI, "Customer Finance data (code = customer number): payment terms, dunning procedure, reconciliation account, GSTINs",
                        List.of(Field.ref("paymentTerm", "Payment terms", false, PAYMENT_TERM), Field.ref("dunningProcedure", "Dunning procedure (used when fi.dunning.use_customer_procedure is on)", false, FiDocTypes.DUNNING_PROCEDURE),
                                new Field("reconAccount", "Reconciliation (AR) account the customer is booked to (information; must be an AR account)", Type.TEXT, false),
                                new Field("gstins", "GSTINs of the customer, comma separated (checked only against fi.customer.gstin_pattern when set)", Type.TEXT, false),
                                new Field("note", "Note", Type.TEXT, false)), "customerfi"),
                new RefKind(MODULE, CUSTOMER_SHIPTO, "Customer ship-to / bill-to addresses with their own GSTIN",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("customer", "Customer", Type.PARTNER, true), new Field("gstin", "GSTIN of this address (checked only against fi.customer.gstin_pattern when set)", Type.TEXT, false),
                                new Field("address", "Address", Type.TEXT, false)), "customershipto"),
                new RefKind(MODULE, ACCOUNT_ALIAS, "Account aliases (code = a legacy, group or country account number up to 20 characters; maps to the six-digit account)",
                        List.of(new Field("account", "Account (six digits)", Type.TEXT, true), Field.enumOf("chart", "Which numbering the alias belongs to", true, "LEGACY", "GROUP", "COUNTRY"), new Field("note", "Note", Type.TEXT, false)), "accountalias"),
                new RefKind(MODULE, HOUSE_BANK, "House banks (bank, branch and IFSC; the IFSC is checked only against fi.bank.ifsc_pattern when set)",
                        List.of(new Field("name", "Bank name", Type.TEXT, true), new Field("branch", "Branch", Type.TEXT, false), new Field("ifsc", "IFSC", Type.TEXT, false), new Field("swift", "SWIFT / BIC", Type.TEXT, false)), "housebank"),
                new RefKind(MODULE, BANK_ACCOUNT, "Bank accounts of the company at a house bank (code = account id): the general-ledger account, currency and account number",
                        List.of(new Field("name", "Name (purpose)", Type.TEXT, false), Field.ref("houseBank", "House bank", true, HOUSE_BANK), new Field("companyCode", "Company code", Type.COMPANY, true),
                                new Field("glAccount", "G/L account of this bank account (six digits, assigned to the company, not a reconciliation account)", Type.TEXT, true),
                                new Field("accountNumber", "Account number at the bank", Type.TEXT, true), new Field("currency", "Currency of the account", Type.CURRENCY, true),
                                Field.enumOf("accountType", "Account type", false, "CURRENT", "SAVINGS", "CASH_CREDIT", "DEPOSIT", "OTHER")), "bankaccount"),
                new RefKind(MODULE, BANK_MATCH_RULE, "Bank matching rules: a statement line whose text contains the phrase is parked with the reason (payroll batch, charges, transfers); nothing is ever posted",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("contains", "Phrase in the reference or description (case ignored)", Type.TEXT, true), Field.enumOf("direction", "Direction (blank = ANY)", false, "IN", "OUT", "ANY"),
                                Field.enumOf("category", "Category", true, "PAYROLL", "CHARGES", "TRANSFER", "OTHER"), new Field("reason", "Reason written on the parked line", Type.TEXT, true)), "bankmatchrule"));
    }
}
