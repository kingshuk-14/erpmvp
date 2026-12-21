package com.alphaxine.alphavyne.mm.api;

import static com.alphaxine.alphavyne.mm.api.MmDocTypes.MODULE;
import static com.alphaxine.alphavyne.mm.api.MmDocTypes.PO;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;

/** Wave A1 additions of Materials: change documents for released purchase orders (MM-031). */
public final class MmA1Types {
    private MmA1Types() {}

    public static final String POCHANGE = "POCHANGE", OUTPUT_RULE = "OUTPUT_RULE";
    public static final String[] OUTPUT_KINDS = {"PO", "POCHANGE"}, MEDIA = {"PRINT", "EMAIL"};
    public static final String P_POCHANGE_APPLY = "mm.pochange.apply", P_POCHANGE_REJECT = "mm.pochange.reject";

    public static List<DocType> docTypes() {
        DocType c = DocType.of(MODULE, POCHANGE, "Purchase order change (after release)").prefix("POC").statuses("DRAFT", "APPLIED", "REJECTED").initial("DRAFT").editable("DRAFT").company(null).date(null).currency(null)
                .field(Field.doc("po", "Purchase order (released or partly received)", true, PO)).field(new Field("reason", "Reason for the change", Type.TEXT, true)).field(new Field("vendorNote", "Note to the vendor (printed on the change notice)", Type.TEXT, false))
                .field(new Field("oldTotal", "Order total before (set by the system)", Type.MONEY, false)).field(new Field("newTotal", "Order total after (set by the system)", Type.MONEY, false)).field(new Field("valueDelta", "Change in order value (set by the system)", Type.MONEY, false))
                .line(new Field("lineNo", "PO line number", Type.NUMBER, true)).line(new Field("qty", "New quantity (blank = unchanged)", Type.QTY, false)).line(new Field("unitPrice", "New unit price (blank = unchanged)", Type.MONEY, false)).line(new Field("deliveryDate", "New delivery date (blank = unchanged)", Type.DATE, false))
                .transition(new Transition("apply", "Apply to the order (re-approval when the value changes by more than the configured limit)", List.of("DRAFT"), "APPLIED", P_POCHANGE_APPLY))
                .transition(new Transition("reject", "Reject", List.of("DRAFT"), "REJECTED", P_POCHANGE_REJECT, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        return List.of(c);
    }

    public static List<RefKind> refKinds() {
        return List.of(new RefKind(MODULE, OUTPUT_RULE, "Output determination for purchase documents: which medium a purchase order or change notice gets, for all vendors or one vendor, above an optional value; used only when mm.output.rules_required is on",
                List.of(Field.enumOf("docKind", "Document", true, OUTPUT_KINDS), Field.enumOf("medium", "Medium", true, MEDIA), new Field("vendor", "Vendor (blank = every vendor)", Type.PARTNER, false), new Field("minAmount", "Applies from this document value (minor units, blank = any)", Type.MONEY, false),
                        new Field("sequence", "Order of precedence among equal rules (lower first)", Type.NUMBER, false), new Field("title", "Title printed on the document (blank = the document's name)", Type.TEXT, false)), "outputrule"));
    }
}
