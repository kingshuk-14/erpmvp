package com.alphaxine.alphavyne.mm.api;

import static com.alphaxine.alphavyne.mm.api.MmDocTypes.MODULE;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Wave W3 Materials. Without an approval: number ranges per document type (MM-022), outline agreements with a value or quantity target (MM-037), reminders and escalation for documents awaiting approval (MM-097).
 * Behind a switch that stays off until the owner decides the accounts (A-2230 to A-2233): catalogue movements such as return to vendor, free receipt, scrap and transfer posting (MM-046, 047, 048, 053, 054, 068),
 * revaluation and valuation provisions (MM-066, 067, 069) and landed cost (MM-071, 078). Those post only through {@link com.alphaxine.alphavyne.fi.api.EventPosting}, which refuses when Finance has no template or no account
 * determination for the event: nothing is posted and no stock moves without it.
 */
public final class MmW3 {
    private MmW3() {}

    public static final String GRIR_LOAD = "OPEN_GRIR_LOAD", OUTLINE = "OUTLINE_AGREEMENT", CAT_MOVE = "CAT_MOVEMENT", REVALUATION = "REVALUATION", LANDED_COST = "RECEIPT_COST";
    public static final String MOVEMENT_TYPE = "MOVEMENT_TYPE", REASON_CODE = "REASON_CODE";
    public static final String[] OUTLINE_KINDS = {"VALUE", "QUANTITY"}, DIRECTIONS = {"RECEIPT", "ISSUE", "TRANSFER"}, REVAL_MODES = {"PRICE", "PROVISION"}, ALLOCATION = {"VALUE", "QUANTITY"};

    public static final String CFG_NUMBERS = "mm.numbers.ranges_enabled", CFG_NUMBER_KINDS = "mm.numbers.kinds", CFG_OUTLINE = "mm.outline.enabled", CFG_REMIND = "mm.approval.reminders_enabled", CFG_REMIND_HOURS = "mm.approval.reminder_hours",
            CFG_ESCALATE_HOURS = "mm.approval.escalate_hours", CFG_REMIND_COMPANY = "mm.approval.reminder_company", CFG_CATMOVE = "mm.catmove.enabled", CFG_REVAL = "mm.revaluation.enabled", CFG_LANDED = "mm.landedcost.enabled", CFG_GRIR_LOAD = "mm.openload.grir_enabled", CFG_GRIR_ACCOUNT = "mm.openload.grir_account", CFG_GRIR_OFFSET = "mm.openload.offset_account";
    public static final String P_OUTLINE_REPORT = "mm.outline.report", P_REMIND_RUN = "mm.approval.remind";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_OUTLINE_REPORT, "View how much of an outline agreement has been called off"), new PermissionDef(P_REMIND_RUN, "Run the reminder and escalation of documents awaiting approval now"));
    }

    /** Purchase order header: the outline agreement the order is a call-off of (MM-037). */
    public static Field poOutlineField() { return Field.doc("outlineAgreement", "Outline agreement this order is a call-off of (checked while mm.outline.enabled is on)", false, OUTLINE); }

    public static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, MOVEMENT_TYPE, "Movement types of the catalogue movement (MM-046, 047, 048, 053, 054, 068): what each movement does and which Finance event it posts. None ship; the event needs a template and account determination in Finance first",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("direction", "RECEIPT adds stock, ISSUE removes it, TRANSFER moves it between storage locations", true, DIRECTIONS),
                                new Field("businessEvent", "Finance business event posted (blank = the movement posts nothing, for example a plain transfer between storage locations)", Type.TEXT, false),
                                new Field("requireReason", "A reason code is required", Type.BOOL, false), new Field("requirePartner", "A vendor or customer is required", Type.BOOL, false), new Field("requireReference", "A reference document (order, delivery note) is required", Type.BOOL, false),
                                new Field("receiptAtZero", "A receipt is valued at zero (free receipt); otherwise the unit value of the line is used", Type.BOOL, false), new Field("approvalAbove", "A movement above this value in minor units needs a second person to post it (0 = never)", Type.MONEY, false)), "movementtype"),
                new RefKind(MODULE, REASON_CODE, "Reason codes of catalogue movements and revaluations. None ship", List.of(new Field("name", "Name", Type.TEXT, true), new Field("appliesTo", "Movement types it may be used with, comma separated (blank = all)", Type.TEXT, false)), "reasoncode"));
    }

    public static List<DocType> docTypes() {
        DocType outline = DocType.of(MODULE, OUTLINE, "Outline agreement (value or quantity contract)").prefix("OAG").statuses("DRAFT", "ACTIVE", "CLOSED", "CANCELLED").initial("DRAFT").editable("DRAFT").date("docDate")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("vendor", "Vendor", Type.PARTNER, true)).field(new Field("docDate", "Date", Type.DATE, true)).field(new Field("currency", "Currency", Type.CURRENCY, true))
                .field(Field.enumOf("agreementKind", "VALUE: orders may total up to the target value; QUANTITY: orders may total up to the quantities of the lines", true, OUTLINE_KINDS)).field(new Field("validFrom", "Valid from", Type.DATE, true)).field(new Field("validTo", "Valid to", Type.DATE, true))
                .field(new Field("targetValue", "Target value in minor units (value agreements)", Type.MONEY, false)).field(new Field("note", "Note", Type.TEXT, false)).optionalLines().partner("vendor", "VENDOR")
                .line(new Field("material", "Material", Type.MATERIAL, true)).line(new Field("targetQty", "Target quantity (quantity agreements)", Type.QTY, false)).line(new Field("agreedPrice", "Agreed unit price in minor units (blank = any price)", Type.MONEY, false))
                .transition(new Transition("activate", "Activate", List.of("DRAFT"), "ACTIVE", "mm.outline.activate")).transition(new Transition("close", "Close", List.of("ACTIVE"), "CLOSED", "mm.outline.close"))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "ACTIVE"), "CANCELLED", "mm.outline.cancel", false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        DocType move = DocType.of(MODULE, CAT_MOVE, "Catalogue movement (return to vendor, free receipt, scrap, transfer posting)").prefix("CMV").statuses("DRAFT", "POSTED", "REVERSED").initial("DRAFT").editable("DRAFT").plant("plant")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.ref("movementType", "Movement type", true, MOVEMENT_TYPE)).field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("storageLocation", "Storage location (from)", Type.TEXT, true))
                .field(new Field("toStorageLocation", "To storage location (transfer)", Type.TEXT, false)).field(new Field("docDate", "Posting date", Type.DATE, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                .field(Field.ref("reason", "Reason code", false, REASON_CODE)).field(new Field("partner", "Vendor or customer", Type.PARTNER, false)).field(new Field("reference", "Reference document", Type.TEXT, false)).field(new Field("note", "Note", Type.TEXT, false))
                .field(new Field("postedValue", "Value posted (set by the system)", Type.MONEY, false)).field(new Field("financeDocument", "Finance document (set by the system)", Type.TEXT, false))
                .line(new Field("material", "Material", Type.MATERIAL, true)).line(new Field("qty", "Quantity", Type.QTY, true)).line(new Field("unitPrice", "Unit value for a receipt, minor units (blank = the current price)", Type.MONEY, false))
                .line(new Field("lineValue", "Value moved (set by the system)", Type.MONEY, false))
                .transition(new Transition("post", "Post", List.of("DRAFT"), "POSTED", "mm.catmove.post")).transition(new Transition("reverse", "Reverse", List.of("POSTED"), "REVERSED", "mm.catmove.reverse", false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        DocType reval = DocType.of(MODULE, REVALUATION, "Revaluation and valuation provision").prefix("RVL").statuses("DRAFT", "POSTED", "CANCELLED").initial("DRAFT").editable("DRAFT").plant("plant")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.enumOf("mode", "PRICE sets a new price (stock value changes); PROVISION books a provision for obsolete or slow stock without changing the stock value", true, REVAL_MODES))
                .field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("docDate", "Posting date", Type.DATE, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true)).field(Field.ref("reason", "Reason code", false, REASON_CODE))
                .field(new Field("businessEvent", "Finance business event (blank = the one in the configuration)", Type.TEXT, false)).field(new Field("postedValue", "Net change posted (set by the system)", Type.MONEY, false)).field(new Field("financeDocument", "Finance document (set by the system)", Type.TEXT, false))
                .line(new Field("material", "Material", Type.MATERIAL, true)).line(new Field("newUnitPrice", "New price per unit, minor units (PRICE)", Type.MONEY, false)).line(new Field("provision", "Provision amount, minor units, positive = create, negative = release (PROVISION)", Type.MONEY, false))
                .line(new Field("change", "Change of value (set by the system)", Type.MONEY, false))
                .transition(new Transition("post", "Post", List.of("DRAFT"), "POSTED", "mm.revaluation.post")).transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", "mm.revaluation.cancel")).build();
        DocType landed = DocType.of(MODULE, LANDED_COST, "Landed cost (freight, duty, insurance allocated to received goods)").prefix("LCD").statuses("DRAFT", "POSTED", "CANCELLED").initial("DRAFT").editable("DRAFT").plant("plant")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(Field.doc("goodsReceipt", "Goods receipt the cost belongs to", true, MmDocTypes.GR)).field(new Field("docDate", "Posting date", Type.DATE, true))
                .field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true)).field(Field.enumOf("allocation", "Allocation of the costs over the receipt lines", true, ALLOCATION)).field(new Field("vendor", "Vendor of the service (freight forwarder, customs)", Type.PARTNER, false))
                .field(new Field("businessEvent", "Finance business event (blank = the one in the configuration)", Type.TEXT, false)).field(new Field("financeDocument", "Finance document (set by the system)", Type.TEXT, false))
                .line(new Field("costType", "Cost type (freight, duty, insurance...)", Type.TEXT, true)).line(new Field("amount", "Amount, minor units", Type.MONEY, true))
                .transition(new Transition("post", "Allocate and post", List.of("DRAFT"), "POSTED", "mm.receiptcost.post")).transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", "mm.receiptcost.cancel")).build();
        DocType load = DocType.of(MODULE, GRIR_LOAD, "Opening load of open goods receipt / invoice receipt balances (cut-over)").prefix("OGL").statuses("DRAFT", "POSTED", "CANCELLED").initial("DRAFT").editable("DRAFT").date("docDate")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("docDate", "Posting date", Type.DATE, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true)).field(new Field("note", "Note", Type.TEXT, false))
                .field(new Field("financeDocument", "Finance document (set by the system)", Type.TEXT, false))
                .line(new Field("po", "Purchase order number in the old system", Type.TEXT, true)).line(new Field("poLine", "Order line", Type.NUMBER, false)).line(new Field("vendor", "Vendor", Type.PARTNER, false)).line(new Field("value", "Received not invoiced value, minor units", Type.MONEY, true))
                .transition(new Transition("post", "Post the opening balance", List.of("DRAFT"), "POSTED", "mm.openload.post")).transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", "mm.openload.cancel")).build();
        return List.of(outline, move, reval, landed, load);
    }
}
