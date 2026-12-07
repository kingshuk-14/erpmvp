package com.alphaxine.alphavyne.sd.api;

import static com.alphaxine.alphavyne.sd.api.SdDocTypes.MODULE;
import static com.alphaxine.alphavyne.sd.api.SdExt.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.ArrayList;
import java.util.List;

/** The later sales documents and reference data, kept apart from {@link SdDocTypes}: contracts and framework agreements (SD-003), the customer portal (SD-009, CRM-007), quote costing (SD-010), export compliance (SD-011). */
final class SdExtTypes {
    private SdExtTypes() {}

    static List<DocType> docTypes() {
        List<DocType> out = new ArrayList<>();
        out.add(DocType.of(MODULE, CONTRACT, "Sales contract / framework agreement").prefix("SC").statuses("DRAFT", "ACTIVE", "CLOSED", "CANCELLED").editable("DRAFT").date("validFrom").currency("currency").partner("customer", "CUSTOMER").amount("targetValue")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("customer", "Customer", Type.PARTNER, true))
                .field(Field.enumOf("kind", "Kind: QUANTITY = target quantity per material, VALUE = one target value for the whole agreement", true, CONTRACT_KINDS))
                .field(new Field("validFrom", "Valid from", Type.DATE, true)).field(new Field("validTo", "Valid to", Type.DATE, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                .field(new Field("targetValue", "Target value in minor units (VALUE contracts; for QUANTITY contracts it is worked out from the lines)", Type.MONEY, false))
                .field(new Field("customerRef", "Customer's contract reference", Type.TEXT, false)).field(new Field("paymentTerms", "Payment terms (text)", Type.TEXT, false)).field(new Field("note", "Note", Type.TEXT, false))
                .line(new Field("material", "Material", Type.MATERIAL, true)).line(new Field("qty", "Target quantity (QUANTITY contracts)", Type.QTY, false)).line(new Field("uom", "Unit", Type.UOM, true))
                .line(new Field("unitPrice", "Agreed unit price (blank = priced from the pricing conditions at call-off)", Type.MONEY, false))
                .transition(new Transition("activate", "Activate", List.of("DRAFT"), "ACTIVE", P_CONTRACT_ACTIVATE))
                .transition(new Transition("close", "Close (no further call-offs)", List.of("ACTIVE"), "CLOSED", P_CONTRACT_CLOSE))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "ACTIVE"), "CANCELLED", P_CONTRACT_CANCEL, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build());
        out.add(DocType.of(MODULE, SUBSCRIPTION, "Recurring billing plan (subscription)").prefix("SUB").statuses("DRAFT", "ACTIVE", "SUSPENDED", "ENDED", "CANCELLED").editable("DRAFT").date("startDate").currency("currency").partner("customer", "CUSTOMER").amount("periodAmount")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("customer", "Customer", Type.PARTNER, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                .field(new Field("startDate", "First billing period starts", Type.DATE, true)).field(new Field("endDate", "Ends (blank = open-ended; a last part period is billed pro rata by days)", Type.DATE, false))
                .field(Field.enumOf("frequency", "Billing frequency (billed in advance, on the first day of each period)", true, FREQUENCIES))
                .field(new Field("escalationBp", "Price increase at each 12-month anniversary, basis points (blank = none)", Type.NUMBER, false))
                .field(new Field("reference", "Reference on the invoices", Type.TEXT, false)).field(new Field("note", "Note", Type.TEXT, false))
                .line(new Field("description", "Service or item", Type.TEXT, true)).line(new Field("qty", "Quantity per period", Type.QTY, true)).line(new Field("unitPrice", "Unit price per period", Type.MONEY, true))
                .line(new Field("taxAmount", "Tax per period as entered (not calculated: approval A-17)", Type.MONEY, false))
                .transition(new Transition("activate", "Activate", List.of("DRAFT"), "ACTIVE", P_SUB_ACTIVATE))
                .transition(new Transition("bill_due", "Bill the periods due (up to the date given, default today)", List.of("ACTIVE"), "ACTIVE", P_SUB_BILL, false, List.of(new Field("asOf", "Bill periods starting on or before", Type.DATE, false))))
                .transition(new Transition("bill_final", "Bill the remaining periods of an ended plan", List.of("ENDED"), "ENDED", P_SUB_BILL, false, List.of(new Field("asOf", "Bill periods starting on or before", Type.DATE, false))))
                .transition(new Transition("suspend", "Suspend (no billing until resumed)", List.of("ACTIVE"), "SUSPENDED", P_SUB_SUSPEND, false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("resume", "Resume", List.of("SUSPENDED"), "ACTIVE", P_SUB_SUSPEND, false, List.of(new Field("skipThrough", "Do not bill periods starting on or before this date (the suspended time)", Type.DATE, false))))
                .transition(new Transition("end", "End the plan on a date", List.of("ACTIVE", "SUSPENDED"), "ENDED", P_SUB_END, false, List.of(new Field("endDate", "Last day of service", Type.DATE, true))))
                .transition(new Transition("cancel", "Cancel (only before any invoice)", List.of("DRAFT", "ACTIVE", "SUSPENDED"), "CANCELLED", P_SUB_CANCEL, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build());
        out.add(DocType.of(MODULE, CUSTACCT, "Customer portal account").prefix("CA").statuses("PENDING", "ACTIVE", "DISABLED").initial("PENDING").editable("PENDING").company(null).date(null).currency(null).partner("customer", "CUSTOMER")
                .field(new Field("username", "Login name (lower-case letters, digits, . _ @ -)", Type.TEXT, true)).field(new Field("displayName", "Name of the person", Type.TEXT, true)).field(new Field("email", "E-mail", Type.TEXT, true))
                .field(new Field("customer", "Customer (the only customer this login can see)", Type.PARTNER, true))
                .transition(new Transition("provision", "Create the login", List.of("PENDING"), "ACTIVE", P_ACCT_MANAGE, false, List.of(new Field("initialPassword", "Initial password (hand it over outside this system; it is not stored)", Type.TEXT, true))))
                .transition(new Transition("disable", "Switch off", List.of("ACTIVE"), "DISABLED", P_ACCT_MANAGE)).transition(new Transition("enable", "Switch on", List.of("DISABLED"), "ACTIVE", P_ACCT_MANAGE)).build());
        return out;
    }

    static List<RefKind> refKinds() {
        return List.of(new RefKind(MODULE, EXPORT_RESTRICTION, "Export restrictions you maintain (a country, business partner or material that is blocked or needs review before an order is confirmed or delivered). The product ships no list and no legal rule: you load your own lists",
                List.of(Field.enumOf("subjectType", "What is screened", true, "COUNTRY", "PARTNER", "MATERIAL"), new Field("subject", "Country code, partner number or material number", Type.TEXT, true),
                        Field.enumOf("action", "BLOCK refuses the order; REVIEW holds delivery until released", true, "BLOCK", "REVIEW"), new Field("reason", "Reason or list reference (your own wording)", Type.TEXT, true),
                        new Field("validTo", "Valid to (blank = open)", Type.DATE, false)), "exportrestriction"));
    }
}
