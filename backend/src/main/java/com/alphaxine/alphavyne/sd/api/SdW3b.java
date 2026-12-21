package com.alphaxine.alphavyne.sd.api;

import static com.alphaxine.alphavyne.sd.api.SdDocTypes.MODULE;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Wave W3 Sales, second part: number ranges per document type (SD-012), the proposal of combined invoices (SD-055, no invoice is created) and the down payment request (SD-059, posts only through
 * {@link com.alphaxine.alphavyne.fi.api.EventPosting}). All switches default to off.
 */
public final class SdW3b {
    private SdW3b() {}

    public static final String DOWN_PAYMENT = "DOWN_PAYMENT";
    public static final String CFG_NUMBERS = "sd.numbers.ranges_enabled", CFG_NUMBER_KINDS = "sd.numbers.kinds", CFG_COMBINE = "sd.billing.combine_enabled", CFG_SPLIT_CRITERIA = "sd.billing.split_criteria", CFG_DOWN_PAYMENT = "sd.downpayment.enabled",
            CFG_DOWN_PAYMENT_EVENT = "sd.downpayment.event", CFG_DOWN_PAYMENT_MAX_BP = "sd.downpayment.max_bp";
    public static final String P_BILLING_GROUPS = "sd.billing.groups";

    public static List<PermissionDef> permissions() { return List.of(new PermissionDef(P_BILLING_GROUPS, "View the proposal of deliveries that could be billed together, with the split criteria")); }

    public static List<DocType> docTypes() {
        return List.of(DocType.of(MODULE, DOWN_PAYMENT, "Down payment request").prefix("DPR").statuses("DRAFT", "INVOICED", "REVERSED", "CANCELLED").initial("DRAFT").editable("DRAFT").company("companyCode").date("docDate").currency("currency").partner("customer", "CUSTOMER").amount("amount")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("customer", "Customer", Type.PARTNER, true)).field(Field.doc("order", "Sales order", true, SdDocTypes.ORDER)).field(new Field("docDate", "Date", Type.DATE, true))
                .field(new Field("currency", "Currency", Type.CURRENCY, true)).field(new Field("amount", "Down payment requested, minor units", Type.MONEY, true)).field(new Field("dueDate", "Payable by", Type.DATE, false)).field(new Field("note", "Note", Type.TEXT, false))
                .field(new Field("businessEvent", "Finance business event (blank = the one in the configuration)", Type.TEXT, false)).field(new Field("financeDocument", "Finance document (set by the system)", Type.TEXT, false)).optionalLines()
                .transition(new Transition("invoice", "Invoice the down payment", List.of("DRAFT"), "INVOICED", "sd.downpayment.invoice")).transition(new Transition("reverse", "Reverse", List.of("INVOICED"), "REVERSED", "sd.downpayment.reverse", false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", "sd.downpayment.cancel")).build());
    }
}
