package com.alphaxine.alphavyne.sd.api;

import static com.alphaxine.alphavyne.sd.api.SdDocTypes.MODULE;
import static com.alphaxine.alphavyne.sd.api.SdDocTypes.ORDER;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Wave A1 additions of Sales: partner functions (SD-005), order change after confirmation (SD-016), approval by value and discount (SD-030), output determination (SD-071) and opening-data import (SD-083).
 */
public final class SdA1Types {
    private SdA1Types() {}

    public static final String SOCHANGE = "SOCHANGE", PARTNER_FUNCTIONS = "PARTNER_FUNCTIONS", OUTPUT_RULE = "OUTPUT_RULE";
    public static final String[] OUTPUT_KINDS = {"QUOTATION", "ORDER", "DELIVERY", "BILLING", "CREDIT_MEMO"}, MEDIA = {"PRINT", "EMAIL"};
    public static final String P_SOCHANGE_APPLY = "sd.sochange.apply", P_SOCHANGE_REJECT = "sd.sochange.reject", P_OUTPUT_PRINT = "sd.output.print", P_OUTPUT_SEND = "sd.output.send", P_OUTPUT_READ = "sd.output.read", P_APPROVAL_READ = "sd.approval.read",
            P_IMPORT_CONDITION = "sd.condition.import", P_IMPORT_CREDIT = "sd.creditprofile.import", P_IMPORT_CONTRACT = "sd.contract.import";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_OUTPUT_PRINT, "Download the PDF of a sales document that output determination allows to print"), new PermissionDef(P_OUTPUT_SEND, "Send a sales document by e-mail where output determination allows it"),
                new PermissionDef(P_OUTPUT_READ, "See which output (print, e-mail) applies to a sales document"), new PermissionDef(P_APPROVAL_READ, "See why a quotation or order needs approval"),
                new PermissionDef(P_IMPORT_CONDITION, "Import pricing conditions (data migration)"), new PermissionDef(P_IMPORT_CREDIT, "Import customer credit profiles (data migration)"), new PermissionDef(P_IMPORT_CONTRACT, "Import sales contracts (data migration)"));
    }

    public static List<Field> partnerFields() {
        return List.of(new Field("shipTo", "Ship-to party (blank = the sold-to customer)", Type.PARTNER, false), new Field("billTo", "Bill-to party (blank = the sold-to customer)", Type.PARTNER, false),
                new Field("payer", "Payer (blank = the sold-to customer; the receivable is booked on the payer when sd.partners.bill_to_payer is on)", Type.PARTNER, false), new Field("salesEmployee", "Sales employee (user name)", Type.TEXT, false));
    }

    public static List<DocType> docTypes() {
        DocType c = DocType.of(MODULE, SOCHANGE, "Sales order change (after confirmation)").prefix("SOC").statuses("DRAFT", "APPLIED", "REJECTED").initial("DRAFT").editable("DRAFT").company(null).date(null).currency(null)
                .field(Field.doc("order", "Sales order (open or partly delivered)", true, ORDER)).field(new Field("reason", "Reason for the change", Type.TEXT, true))
                .field(new Field("oldTotal", "Order value before (set by the system)", Type.MONEY, false)).field(new Field("newTotal", "Order value after (set by the system)", Type.MONEY, false)).field(new Field("valueDelta", "Change in order value (set by the system)", Type.MONEY, false))
                .line(new Field("lineNo", "Order line number (not used for a new line)", Type.NUMBER, false)).line(new Field("newLine", "Add a new line to the order (needs material, quantity and unit; switched on by sd.order.amend_add_lines)", Type.BOOL, false)).line(new Field("qty", "New quantity (blank = unchanged); the quantity of a new line", Type.QTY, false))
                .line(new Field("material", "New line: material", Type.MATERIAL, false)).line(new Field("uom", "New line: unit", Type.UOM, false)).line(new Field("unitPrice", "New unit price (blank = unchanged)", Type.MONEY, false))
                .line(new Field("rejectReason", "Reject the open quantity of this line: reason (the delivered quantity stays)", Type.TEXT, false))
                .transition(new Transition("apply", "Apply to the order (re-approval when the value changes by more than the configured limit)", List.of("DRAFT"), "APPLIED", P_SOCHANGE_APPLY))
                .transition(new Transition("reject", "Reject", List.of("DRAFT"), "REJECTED", P_SOCHANGE_REJECT, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        return List.of(c);
    }

    public static List<RefKind> refKinds() {
        return List.of(new RefKind(MODULE, PARTNER_FUNCTIONS, "Partner determination: default ship-to, bill-to, payer and sales employee per sold-to customer (code = customer number); used only when sd.partners.determination is on",
                        List.of(new Field("name", "Name (for reference)", Type.TEXT, false), new Field("shipTo", "Ship-to party", Type.PARTNER, false), new Field("billTo", "Bill-to party", Type.PARTNER, false), new Field("payer", "Payer", Type.PARTNER, false), new Field("salesEmployee", "Sales employee (user name)", Type.TEXT, false)), "partnerfunctions"),
                new RefKind(MODULE, OUTPUT_RULE, "Output determination: which medium a sales document kind gets, for all customers or one customer, above an optional value; with sd.output.enabled on a document is printed or sent only if a rule allows it",
                        List.of(Field.enumOf("docKind", "Document", true, OUTPUT_KINDS), Field.enumOf("medium", "Medium", true, MEDIA), new Field("customer", "Customer (blank = every customer)", Type.PARTNER, false), new Field("minAmount", "Applies from this document value (minor units, blank = any)", Type.MONEY, false),
                                new Field("sequence", "Order of precedence among equal rules (lower first)", Type.NUMBER, false), new Field("title", "Title printed on the document (blank = the document's name)", Type.TEXT, false)), "outputrule"));
    }
}
