package com.alphaxine.alphavyne.sd.api;

import static com.alphaxine.alphavyne.sd.api.SdDocTypes.MODULE;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Wave W2 Sales: credit review cases with a limit change history (SD-045), sales commissions (SD-084), rebate agreements with accrual and settlement (SD-028), realisation tracking of export invoices (SD-067) and schedule
 * lines on orders (SD-019). Every switch defaults to off; with all of them off a document, a price and a report behave as in wave W1. Nothing here posts to the ledger.
 */
public final class SdW2 {
    private SdW2() {}

    public static final String CREDIT_CASE = "CREDIT_CASE", COMMISSION_STMT = "COMMISSION_STMT", REBATE = "REBATE_AGREEMENT", REALISATION = "EXPORT_REALISATION", SCHEDULE = "ORDER_SCHEDULE", COMMISSION_PLAN = "COMMISSION_PLAN";

    public static final String CFG_CREDIT_CASE = "sd.creditcase.enabled", CFG_CREDIT_CASE_SELF = "sd.creditcase.allow_self_approval", CFG_COMMISSION = "sd.commission.enabled", CFG_COMMISSION_CM = "sd.commission.deduct_credit_memos",
            CFG_REBATE = "sd.rebate.enabled", CFG_REBATE_MEMO = "sd.rebate.create_memo_request", CFG_REALISATION = "sd.realisation.enabled", CFG_REALISATION_DAYS = "sd.realisation.days", CFG_SCHEDULE = "sd.schedule.enabled", CFG_SCHEDULE_FULL = "sd.schedule.require_full", CFG_FX_PRICE = "sd.pricing.convert_base_price",
            CFG_DELIVERY_RULES = "sd.delivery.rules_enabled", CFG_OVER_TOLERANCE_BP = "sd.delivery.over_tolerance_bp", CFG_UNDER_TOLERANCE_BP = "sd.delivery.under_tolerance_bp", CFG_COMPLETE_ONLY = "sd.delivery.complete_only";

    public static final String P_CREDIT_HISTORY = "sd.creditcase.history", P_COMMISSION_BUILD = "sd.commission.build", P_COMMISSION_READ = "sd.commission.read", P_REBATE_READ = "sd.rebate.read_accrual", P_REALISATION_READ = "sd.realisation.report", P_SCHEDULE_READ = "sd.schedule.report";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_CREDIT_HISTORY, "View the credit review cases and limit changes of a customer"), new PermissionDef(P_COMMISSION_BUILD, "Build a commission statement for a salesperson and a period"),
                new PermissionDef(P_COMMISSION_READ, "Preview commission for a salesperson and a period"), new PermissionDef(P_REBATE_READ, "View the rebate accrued on the active rebate agreements"),
                new PermissionDef(P_REALISATION_READ, "View export invoices whose realisation is open or overdue"), new PermissionDef(P_SCHEDULE_READ, "View the schedule lines that are due and not yet delivered"));
    }

    public static List<Field> salespersonFields() { return List.of(new Field("salesperson", "Salesperson (user name; the sales commission goes to this person)", Type.TEXT, false)); }

    public static List<DocType> docTypes() {
        return List.of(
                DocType.of(MODULE, CREDIT_CASE, "Credit review case (limit change)").prefix("CR").statuses("DRAFT", "SUBMITTED", "APPROVED", "REJECTED").initial("DRAFT").editable("DRAFT").company("companyCode").date("docDate").currency(null).partner("customer", "CUSTOMER")
                        .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("customer", "Customer", Type.PARTNER, true)).field(new Field("docDate", "Review date", Type.DATE, true))
                        .field(new Field("currentLimit", "Limit now, minor units of the company currency (set by the system)", Type.MONEY, false)).field(new Field("requestedLimit", "Limit asked for, minor units of the company currency", Type.MONEY, true))
                        .field(new Field("rating", "Rating or score of the review (free text: internal grade, bureau score)", Type.TEXT, false)).field(Field.ref("riskClass", "Risk class to set with the limit (blank = unchanged)", false, SdB1.CREDIT_RISK_CLASS))
                        .field(new Field("reason", "Why the limit changes", Type.TEXTAREA, true)).field(new Field("evidence", "Evidence looked at (financial statements, references, payment history)", Type.TEXTAREA, false))
                        .field(new Field("decidedBy", "Decided by (set by the system)", Type.TEXT, false)).field(new Field("decidedOn", "Decided on (set by the system)", Type.DATE, false)).field(new Field("decisionNote", "Decision note", Type.TEXT, false))
                        .transition(new Transition("submit", "Submit for decision", List.of("DRAFT"), "SUBMITTED", "sd.creditcase.submit"))
                        .transition(new Transition("approve", "Approve and apply the limit", List.of("SUBMITTED"), "APPROVED", "sd.creditcase.approve", false, List.of(new Field("note", "Note", Type.TEXT, false))))
                        .transition(new Transition("reject", "Reject", List.of("SUBMITTED"), "REJECTED", "sd.creditcase.approve", false, List.of(new Field("note", "Reason", Type.TEXT, true)))).build(),
                DocType.of(MODULE, COMMISSION_STMT, "Commission statement").prefix("CS").statuses("DRAFT", "APPROVED", "PAID", "CANCELLED").initial("DRAFT").editable().company("companyCode").date("toDate").currency("currency").amount("commissionTotal")
                        .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("salesperson", "Salesperson", Type.TEXT, true)).field(new Field("fromDate", "Period from", Type.DATE, true)).field(new Field("toDate", "Period to", Type.DATE, true))
                        .field(new Field("currency", "Currency (only documents in this currency count)", Type.CURRENCY, true)).field(new Field("baseTotal", "Net sales counted, minor units (set by the system)", Type.MONEY, false)).field(new Field("commissionTotal", "Commission, minor units (set by the system)", Type.MONEY, false))
                        .field(new Field("skipped", "Documents left out and why (set by the system)", Type.TEXTAREA, false)).field(new Field("approvedBy", "Approved by (set by the system)", Type.TEXT, false)).field(new Field("paymentRef", "How it was paid (set when paid)", Type.TEXT, false))
                        .line(new Field("document", "Billing document", Type.TEXT, true)).line(new Field("docKind", "Kind", Type.TEXT, false)).line(new Field("docDate", "Date", Type.DATE, false)).line(new Field("customer", "Customer", Type.PARTNER, false))
                        .line(new Field("net", "Net value (a credit memo is negative)", Type.MONEY, true)).line(new Field("rateBp", "Rate in basis points", Type.NUMBER, true)).line(new Field("commission", "Commission", Type.MONEY, true))
                        .transition(new Transition("approve", "Approve", List.of("DRAFT"), "APPROVED", "sd.commission.approve")).transition(new Transition("pay", "Record the payment", List.of("APPROVED"), "PAID", "sd.commission.approve", false, List.of(new Field("paymentRef", "Payment reference (payroll run, voucher)", Type.TEXT, true))))
                        .transition(new Transition("cancel", "Cancel (the documents can be put on another statement)", List.of("DRAFT", "APPROVED"), "CANCELLED", "sd.commission.approve")).build(),
                DocType.of(MODULE, REBATE, "Rebate agreement").prefix("RB").statuses("DRAFT", "ACTIVE", "SETTLED", "CANCELLED").initial("DRAFT").editable("DRAFT").company("companyCode").date("validFrom").currency("currency").partner("customer", "CUSTOMER")
                        .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("customer", "Customer", Type.PARTNER, true)).field(new Field("validFrom", "Valid from", Type.DATE, true)).field(new Field("validTo", "Valid until", Type.DATE, true))
                        .field(new Field("currency", "Currency", Type.CURRENCY, true)).field(new Field("note", "Terms in words", Type.TEXT, false)).field(new Field("settledAmount", "Rebate settled, minor units (set by the system)", Type.MONEY, false)).field(new Field("memoRequest", "Credit memo request made from the settlement (set by the system)", Type.TEXT, false))
                        .line(new Field("fromValue", "From a net turnover of (minor units); the whole turnover earns the rate of the highest tier reached", Type.MONEY, true)).line(new Field("rateBp", "Rebate in basis points of the whole turnover", Type.NUMBER, true))
                        .transition(new Transition("activate", "Activate", List.of("DRAFT"), "ACTIVE", "sd.rebate.activate")).transition(new Transition("settle", "Settle the rebate", List.of("ACTIVE"), "SETTLED", "sd.rebate.settle", false, List.of(new Field("early", "Settle before the end date", Type.BOOL, false))))
                        .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "ACTIVE"), "CANCELLED", "sd.rebate.activate")).build(),
                DocType.of(MODULE, REALISATION, "Export realisation (foreign receipt tracking)").prefix("XR").statuses("OPEN", "REALISED", "WRITTEN_OFF").initial("OPEN").editable("OPEN").company("companyCode").date("invoiceDate").currency("currency").partner("customer", "CUSTOMER")
                        .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("customer", "Customer", Type.PARTNER, true)).field(Field.enumOf("invoiceKind", "Invoice type", true, "BILLING", "SVCINV", "PROJBILL")).field(new Field("invoice", "Invoice number", Type.TEXT, true))
                        .field(new Field("invoiceDate", "Invoice date", Type.DATE, true)).field(new Field("currency", "Invoice currency", Type.CURRENCY, true)).field(new Field("amount", "Invoice amount in minor units of the invoice currency", Type.MONEY, true))
                        .field(new Field("dueBy", "Realise by (set from the invoice date and sd.realisation.days)", Type.DATE, false)).field(new Field("realised", "Realised so far, minor units of the invoice currency (set by the system)", Type.MONEY, false)).field(new Field("receipts", "Receipts, each with the certificate number (set by the system)", Type.TEXTAREA, false))
                        .transition(new Transition("record", "Record a receipt", List.of("OPEN"), null, "sd.realisation.record", false, List.of(new Field("amount", "Amount received, minor units of the invoice currency", Type.MONEY, true), new Field("receivedOn", "Received on", Type.DATE, true), new Field("certificate", "Bank realisation certificate number", Type.TEXT, true), new Field("bank", "Bank", Type.TEXT, false))))
                        .transition(new Transition("write_off", "Close without full realisation", List.of("OPEN"), "WRITTEN_OFF", "sd.realisation.record", false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build(),
                DocType.of(MODULE, SCHEDULE, "Delivery schedule of a sales order").prefix("DS").statuses("DRAFT", "CONFIRMED", "CANCELLED").initial("DRAFT").editable("DRAFT").company("companyCode").date(null).currency(null).partner("customer", "CUSTOMER")
                        .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.doc("salesOrder", "Sales order", true, SdDocTypes.ORDER)).field(new Field("customer", "Customer (from the order)", Type.PARTNER, false))
                        .line(new Field("soLine", "Order line number", Type.NUMBER, true)).line(new Field("date", "Date the customer wants it", Type.DATE, true)).line(new Field("qty", "Quantity", Type.QTY, true)).line(new Field("confirmedQty", "Quantity we confirm for that date (blank = the same)", Type.QTY, false))
                        .transition(new Transition("confirm", "Confirm the schedule", List.of("DRAFT"), "CONFIRMED", "sd.schedule.confirm")).transition(new Transition("reopen", "Take back to draft", List.of("CONFIRMED"), "DRAFT", "sd.schedule.confirm"))
                        .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "CONFIRMED"), "CANCELLED", "sd.schedule.confirm")).build());
    }

    public static List<RefKind> refKinds() {
        return List.of(new RefKind(MODULE, COMMISSION_PLAN, "Commission plans (SD-084): the rate a salesperson earns on net sales; a plan for one customer beats the general one. None ship",
                List.of(new Field("salesperson", "Salesperson (user name)", Type.TEXT, true), new Field("rateBp", "Commission in basis points of net sales", Type.NUMBER, true), new Field("customer", "Only for this customer (blank = all)", Type.PARTNER, false),
                        new Field("validFrom", "Valid from", Type.DATE, false), new Field("validTo", "Valid until", Type.DATE, false)), "commissionplan"));
    }
}
