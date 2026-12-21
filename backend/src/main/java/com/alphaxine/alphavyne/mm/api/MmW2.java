package com.alphaxine.alphavyne.mm.api;

import static com.alphaxine.alphavyne.mm.api.MmDocTypes.MODULE;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import java.util.List;

/**
 * Wave W2 Materials: the physical inventory count document (MM-056). A count freezes the book quantity of each line when counting starts, takes the counted (and a recount) quantity, shows the difference in quantity and value, needs a second
 * person to approve a difference above a tolerance, and posts the differences as one stock adjustment movement. The switch defaults to off. Nothing here posts by itself: the adjustment is the existing material movement.
 */
public final class MmW2 {
    private MmW2() {}

    public static final String PHYSCOUNT = "PHYSCOUNT", BATCH_MASTER = "BATCH_MASTER", PO_SCHEDULE = "PO_SCHEDULE";
    public static final String[] MRP_TYPES = {"NONE", "REORDER_POINT", "MRP"}, LOT_SIZES = {"LOT_FOR_LOT", "FIXED", "REORDER_QTY"}, PROCUREMENT = {"BUY", "MAKE", "BOTH"}, ABC = {"A", "B", "C"};
    public static final String CFG_MASS_CHANGE = "mm.masschange.enabled", CFG_BATCH_MASTER = "mm.batchmaster.enabled", CFG_BATCH_RULE = "mm.batch.determination", CFG_DUP_VENDOR = "mm.vendor.duplicate_check", CFG_ONETIME_MAX = "mm.vendor.onetime_max_value", CFG_PO_TAX_DEFAULT = "mm.po.default_tax_code", CFG_PO_SCHEDULE = "mm.poschedule.enabled", CFG_PLAN_PR = "mm.plan.create_requisitions";
    public static final String P_MASS_CHANGE = "mm.matplant.masschange", P_BATCH_DETERMINE = "mm.batch.determine", P_SCHEDULE_REPORT = "mm.poschedule.report", P_PLAN_PR = "mm.plan.requisitions";
    public static final String CFG_COUNT = "mm.count.enabled", CFG_COUNT_TOLERANCE_BP = "mm.count.tolerance_bp", CFG_COUNT_SELF = "mm.count.allow_self_approval", CFG_UOM_CONVERT = "mm.uom.convert_orders", CFG_TAXID_VALIDATE = "mm.vendor_tax.validate", CFG_GSTIN_PATTERN = "mm.vendor_tax.gstin_pattern", CFG_MSME = "mm.msme.enabled", CFG_MSME_DAYS = "mm.msme.days", CFG_PS_SES_BOOK = "mm.ps_ses.booking_enabled";
    public static final String P_MSME_REPORT = "mm.msme.report";

    public static List<com.alphaxine.alphavyne.platform.security.PermissionDef> permissions() {
        return List.of(new com.alphaxine.alphavyne.platform.security.PermissionDef(P_MSME_REPORT, "View open invoices of micro and small suppliers that are older than the configured number of days"),
                new com.alphaxine.alphavyne.platform.security.PermissionDef(P_MASS_CHANGE, "Change one plant-data field of many materials at once (with a preview)"),
                new com.alphaxine.alphavyne.platform.security.PermissionDef(P_BATCH_DETERMINE, "Ask which batches to use for a material (batch determination)"),
                new com.alphaxine.alphavyne.platform.security.PermissionDef(P_SCHEDULE_REPORT, "View purchase order schedule lines that are overdue (expediting list)"),
                new com.alphaxine.alphavyne.platform.security.PermissionDef(P_PLAN_PR, "Create draft purchase requisitions from the planned requirements of production planning"));
    }

    /** Plant data of a material (MM-008): safety stock, stock limits, planning and procurement settings. Stored and validated; the reorder job and reports read them. */
    public static List<Field> matplantFields() {
        return List.of(new Field("safetyStock", "Safety stock", Type.QTY, false), new Field("minStock", "Minimum stock", Type.QTY, false), new Field("maxStock", "Maximum stock", Type.QTY, false),
                Field.enumOf("mrpType", "Planning type", false, MRP_TYPES), Field.enumOf("lotSizeProcedure", "Lot-size procedure", false, LOT_SIZES), Field.enumOf("procurementType", "Procurement type (buy, make or both)", false, PROCUREMENT),
                new Field("plannedDeliveryDays", "Planned delivery time in days", Type.NUMBER, false), Field.enumOf("abcIndicator", "ABC indicator", false, ABC), new Field("mrpController", "Planner (user name)", Type.TEXT, false), new Field("binLocation", "Default bin or shelf (text)", Type.TEXT, false));
    }

    /** Derived line fields of a purchase order line: the quantity in the material's base unit (MM-004). Set by the system. */
    public static List<Field> poLineFields() {
        return List.of(new Field("taxCode", "Tax code of the line (blank = the vendor's default when mm.po.default_tax_code is on; no tax is calculated here)", Type.TEXT, false), new Field("baseQty", "Quantity in the base unit of the material (set by the system when mm.uom.convert_orders is on)", Type.QTY, false), new Field("baseUom", "Base unit (set by the system)", Type.UOM, false));
    }

    public static List<DocType> docTypes() {
        List<DocType> out = new java.util.ArrayList<>(extra());
        out.addAll(count());
        return out;
    }

    private static List<DocType> count() {
        return List.of(DocType.of(MODULE, PHYSCOUNT, "Physical inventory count").prefix("PIC").statuses("DRAFT", "COUNTING", "COUNTED", "APPROVED", "POSTED", "CANCELLED").initial("DRAFT").editable("DRAFT", "COUNTING").plant("plant")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("storageLocation", "Storage location", Type.TEXT, true))
                .field(new Field("docDate", "Posting date of the difference", Type.DATE, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true)).field(new Field("note", "Note", Type.TEXT, false))
                .field(new Field("countedBy", "Counting finished by (set by the system)", Type.TEXT, false)).field(new Field("approvedBy", "Approved by (set by the system)", Type.TEXT, false)).field(new Field("movement", "Stock adjustment posted (set by the system)", Type.TEXT, false))
                .line(new Field("material", "Material", Type.MATERIAL, true)).line(new Field("bookQty", "Book quantity when counting started (set by the system)", Type.QTY, false))
                .line(new Field("countedQty", "Counted quantity", Type.QTY, false)).line(new Field("recountQty", "Recount quantity (replaces the first count)", Type.QTY, false))
                .line(new Field("unitPrice", "Unit value for a gain when the material has no stock (minor units)", Type.MONEY, false))
                .line(new Field("diffQty", "Difference in quantity (set by the system)", Type.QTY, false)).line(new Field("diffValue", "Difference in value at the current price (set by the system)", Type.MONEY, false))
                .transition(new Transition("start", "Start counting (freeze the book quantity)", List.of("DRAFT"), "COUNTING", "mm.count.start"))
                .transition(new Transition("finish", "Finish counting", List.of("COUNTING"), "COUNTED", "mm.count.finish"))
                .transition(new Transition("recount", "Ask for a recount", List.of("COUNTED"), "COUNTING", "mm.count.approve", false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("approve", "Approve the differences", List.of("COUNTED"), "APPROVED", "mm.count.approve"))
                .transition(new Transition("post", "Post the differences", List.of("APPROVED"), "POSTED", "mm.count.post"))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "COUNTING", "COUNTED", "APPROVED"), "CANCELLED", "mm.count.cancel", false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build());
    }

    private static List<DocType> extra() {
        DocType batch = DocType.of(MODULE, BATCH_MASTER, "Batch master").prefix("BM").statuses("UNRESTRICTED", "RESTRICTED", "BLOCKED").initial("UNRESTRICTED").editable("UNRESTRICTED", "RESTRICTED").company(null).currency(null).date(null).plant("plant").optionalLines()
                .field(new Field("material", "Material", Type.MATERIAL, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("batch", "Batch number", Type.TEXT, true)).field(new Field("vendorBatch", "Vendor's batch number", Type.TEXT, false))
                .field(new Field("manufacturedOn", "Manufactured on", Type.DATE, false)).field(new Field("expiryDate", "Expiry date", Type.DATE, false)).field(new Field("characteristics", "Characteristics (free text: grade, potency, licence version)", Type.TEXTAREA, false))
                .transition(new Transition("restrict", "Restrict (usable only on request)", List.of("UNRESTRICTED"), "RESTRICTED", "mm.batchmaster.status", false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("block", "Block", List.of("UNRESTRICTED", "RESTRICTED"), "BLOCKED", "mm.batchmaster.block", false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("release", "Release (unrestricted)", List.of("RESTRICTED", "BLOCKED"), "UNRESTRICTED", "mm.batchmaster.release")).build();
        DocType sched = DocType.of(MODULE, PO_SCHEDULE, "Order schedule lines (several dates and quantities per order line)").prefix("PSL").statuses("DRAFT", "CONFIRMED", "CANCELLED").initial("DRAFT").editable("DRAFT").company("companyCode").date("docDate").currency(null)
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.doc("po", "Purchase order", true, MmDocTypes.PO)).field(new Field("docDate", "Date", Type.DATE, true))
                .line(new Field("poLine", "Order line number", Type.NUMBER, true)).line(new Field("dueDate", "Delivery date", Type.DATE, true)).line(new Field("qty", "Quantity", Type.QTY, true)).line(new Field("received", "Received against this schedule line (set by the system)", Type.QTY, false))
                .transition(new Transition("confirm", "Confirm the schedule", List.of("DRAFT"), "CONFIRMED", "mm.poschedule.confirm")).transition(new Transition("cancel", "Cancel", List.of("DRAFT", "CONFIRMED"), "CANCELLED", "mm.poschedule.cancel")).build();
        return List.of(batch, sched);
    }
}
