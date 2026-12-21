package com.alphaxine.alphavyne.pp.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Production planning documents: MRP runs, planned orders, production orders with component issue, confirmation, receipt, completion and settlement (PP-001..005 basics). */
@Component
public class PpDocTypes implements DocTypeProvider {
    public static final String MODULE = "pp";
    public static final String MRPRUN = "MRPRUN", PLANORDER = "PLANORDER", PRODORDER = "PRODORDER", MRP_PARAM = "MRP_PARAM", WORKINSTR = "WORKINSTR", ALERT = "ALERT", DOWNTIME = "DOWNTIME", MPS = "MPS", SHOP_HOLIDAY = "SHOP_HOLIDAY", PP_RESOURCE = "PP_RESOURCE", WC_RESOURCE = "WC_RESOURCE", MRPDATA = "PP_MRPDATA", WC_CAPACITY = "PP_WC_CAPACITY", PRODVERSION = "PP_PRODVERSION";
    public static final String[] MRP_TYPES = {"PD", "ND"}, LOT_KEYS = {"LFL", "FIXED"};
    public static final String P_STOCKREQ_READ = "pp.stockreq.read", P_REPORT_READ = "pp.report.read";
    public static final String[] MODES = {"MTS", "MTO", "ETO", "CTO"};
    public static final String P_MRP_RUN = "pp.mrp.run", P_PLAN_CONVERT = "pp.planorder.convert", P_PRD_RELEASE = "pp.prodorder.release", P_PRD_ISSUE = "pp.prodorder.issue", P_PRD_CONFIRM = "pp.prodorder.confirm",
            P_PRD_RECEIVE = "pp.prodorder.receive", P_PRD_COMPLETE = "pp.prodorder.complete", P_PRD_SETTLE = "pp.prodorder.settle", P_PRD_CANCEL = "pp.prodorder.cancel", P_PRD_ENGINEER = "pp.prodorder.engineer", P_PRD_DEFECT = "pp.prodorder.defect", P_PRD_STEP = "pp.prodorder.step", P_PRD_REVERSE = "pp.prodorder.reverse", P_PRD_CLOSE = "pp.prodorder.close", P_ALERT_SCAN = "pp.alert.scan", P_MPS_RELEASE = "pp.mps.release";

    @Override
    public List<DocType> docTypes() {
        DocType run = DocType.of(MODULE, MRPRUN, "MRP run").prefix("MR").statuses("COMPLETED").initial("COMPLETED").editable().plant("plant").date("runDate").currency(null)
                .field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("runDate", "Run date", Type.DATE, true)).build();
        DocType plan = DocType.of(MODULE, PLANORDER, "Planned order").prefix("PL").statuses("OPEN", "FIRMED", "CONVERTED", "CANCELLED").initial("OPEN").editable("OPEN").plant("plant").date("dueDate").currency(null)
                .field(new Field("material", "Product", Type.MATERIAL, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("storageLocation", "Storage location", Type.TEXT, true))
                .field(new Field("qty", "Quantity", Type.QTY, true)).field(new Field("dueDate", "Needed by", Type.DATE, true)).field(new Field("startDate", "Start by (from the lead time)", Type.DATE, false)).field(new Field("run", "Created by MRP run", Type.TEXT, false))
                .field(Field.enumOf("mode", "Production strategy", false, MODES)).field(new Field("salesOrder", "Pegged sales order (MTO, ETO, CTO)", Type.TEXT, false))
                .transition(new Transition("firm", "Firm (later MRP runs keep it)", List.of("OPEN"), "FIRMED", P_PLAN_CONVERT))
                .transition(new Transition("unfirm", "Release the firming (a later run may replace it)", List.of("FIRMED"), "OPEN", P_PLAN_CONVERT))
                .transition(new Transition("convert", "Convert to production order", List.of("OPEN", "FIRMED"), "CONVERTED", P_PLAN_CONVERT, false, List.of(Field.doc("order", "Production order", true, PRODORDER))))
                .transition(new Transition("cancel", "Cancel", List.of("OPEN", "FIRMED"), "CANCELLED", P_PLAN_CONVERT)).build();
        DocType ord = DocType.of(MODULE, PRODORDER, "Production order").prefix("PRD").statuses("CREATED", "RELEASED", "IN_PROGRESS", "TECO", "SETTLED", "CLOSED", "CANCELLED").initial("CREATED").editable("CREATED").plant("plant").date("docDate").currency("currency").optionalLines()
                .field(new Field("material", "Product", Type.MATERIAL, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("storageLocation", "Storage location (components out, product in)", Type.TEXT, true))
                .field(new Field("qty", "Quantity to produce", Type.QTY, true)).field(new Field("docDate", "Order date", Type.DATE, true)).field(new Field("dueDate", "Finish by", Type.DATE, false)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                .field(new Field("note", "Note", Type.TEXT, false))
                .field(Field.enumOf("mode", "Production strategy (blank = make to stock)", false, MODES)).field(new Field("salesOrder", "Sales order the order is made for (MTO, ETO, CTO)", Type.TEXT, false))
                .field(Field.enumOf("orderType", "Order type (blank = standard)", false, "STANDARD", "REWORK")).field(new Field("parentOrder", "Rework of production order", Type.TEXT, false)).field(new Field("reworkFromOp", "Rework from operation", Type.NUMBER, false))
                .line(new Field("component", "Component (blank lines are copied from the released BOM)", Type.MATERIAL, true)).line(new Field("qty", "Planned quantity", Type.QTY, true)).line(new Field("uom", "Unit", Type.UOM, false))
                .line(new Field("replaces", "Configure-to-order: BOM component this line replaces", Type.MATERIAL, false)).line(new Field("backflush", "Backflush at receipt (blank = yes; only with pp.backflush.enabled)", Type.BOOL, false))
                .transition(new Transition("eng_release", "Release the engineering (engineer-to-order)", List.of("CREATED"), "CREATED", P_PRD_ENGINEER))
                .transition(new Transition("release", "Release for production", List.of("CREATED"), "RELEASED", P_PRD_RELEASE))
                .transition(new Transition("issue", "Issue components", List.of("RELEASED", "IN_PROGRESS"), "IN_PROGRESS", P_PRD_ISSUE, false,
                        List.of(new Field("component", "Component (blank = everything still open)", Type.MATERIAL, false), new Field("qty", "Quantity (blank = remaining planned)", Type.QTY, false))))
                .transition(new Transition("confirm", "Confirm an operation", List.of("RELEASED", "IN_PROGRESS"), "IN_PROGRESS", P_PRD_CONFIRM, false,
                        List.of(new Field("operation", "Operation number", Type.NUMBER, true), new Field("minutes", "Minutes worked (setup and run)", Type.QTY, true), new Field("qty", "Quantity produced in this confirmation, good and scrap (for OEE performance and yield)", Type.QTY, false),
                                new Field("scrap", "Of which scrap (lost in this operation; a defect report is still needed to shrink the good quantity and plan a replacement)", Type.QTY, false), new Field("scrapReason", "Scrap reason", Type.TEXT, false), new Field("note", "Note", Type.TEXT, false))))
                .transition(new Transition("record_step", "Record a work-instruction step", List.of("RELEASED", "IN_PROGRESS"), "IN_PROGRESS", P_PRD_STEP, false,
                        List.of(new Field("operation", "Operation number", Type.NUMBER, true), new Field("step", "Step number", Type.NUMBER, true), new Field("value", "Measured value or remark", Type.TEXT, false), new Field("done", "Step done", Type.BOOL, false))))
                .transition(new Transition("op_start", "Start an operation (shop-floor clock)", List.of("RELEASED", "IN_PROGRESS"), "IN_PROGRESS", P_PRD_CONFIRM, false, List.of(new Field("operation", "Operation number", Type.NUMBER, true))))
                .transition(new Transition("op_stop", "Stop the clock and confirm the operation", List.of("RELEASED", "IN_PROGRESS"), "IN_PROGRESS", P_PRD_CONFIRM, false,
                        List.of(new Field("operation", "Operation number", Type.NUMBER, true), new Field("minutes", "Minutes (blank = measured by the clock)", Type.QTY, false), new Field("qty", "Quantity produced, good and scrap", Type.QTY, false), new Field("scrap", "Of which scrap", Type.QTY, false), new Field("scrapReason", "Scrap reason", Type.TEXT, false))))
                .transition(new Transition("op_clear_clock", "Clear a running clock without confirming", List.of("RELEASED", "IN_PROGRESS"), "IN_PROGRESS", P_PRD_CONFIRM, false, List.of(new Field("operation", "Operation number", Type.NUMBER, true))))
                .transition(new Transition("reverse_confirm", "Reverse a confirmation", List.of("RELEASED", "IN_PROGRESS"), "IN_PROGRESS", P_PRD_REVERSE, false,
                        List.of(new Field("operation", "Operation number", Type.NUMBER, true), new Field("entry", "Confirmation number in the operation log (blank = the latest not reversed)", Type.NUMBER, false), new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("reverse_issue", "Reverse a component issue", List.of("RELEASED", "IN_PROGRESS"), "IN_PROGRESS", P_PRD_REVERSE, false,
                        List.of(new Field("issue", "Issue number (GI1, GI2 ...; blank = the latest not reversed)", Type.TEXT, false), new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("receive", "Receive finished goods", List.of("RELEASED", "IN_PROGRESS"), "IN_PROGRESS", P_PRD_RECEIVE, false, List.of(new Field("qty", "Quantity received", Type.QTY, true), new Field("deliveryComplete", "Delivery complete: nothing more will be received (pp.receipt.delivery_complete_enabled)", Type.BOOL, false))))
                .transition(new Transition("complete", "Complete technically", List.of("IN_PROGRESS"), "TECO", P_PRD_COMPLETE))
                .transition(new Transition("settle", "Settle (variances to the ledger and Controlling)", List.of("TECO"), "SETTLED", P_PRD_SETTLE))
                .transition(new Transition("close", "Close (nothing can be booked afterwards)", List.of("SETTLED"), "CLOSED", P_PRD_CLOSE))
                .transition(new Transition("cancel", "Cancel (nothing issued or received yet)", List.of("CREATED", "RELEASED", "IN_PROGRESS"), "CANCELLED", P_PRD_CANCEL)).build();
        DocType wi = DocType.of(MODULE, WORKINSTR, "Work instruction").prefix("WI").company(null).statuses("DRAFT", "RELEASED", "RETIRED").initial("DRAFT").editable("DRAFT").plant("plant").date("validFrom").currency(null)
                .field(new Field("material", "Product", Type.MATERIAL, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("title", "Title", Type.TEXT, true)).field(new Field("validFrom", "Valid from", Type.DATE, false))
                .field(new Field("document", "PLM document (drawing, SOP) shown with the steps", Type.TEXT, false))
                .line(new Field("operation", "Operation number", Type.NUMBER, true)).line(new Field("step", "Step number", Type.NUMBER, true)).line(new Field("text", "Instruction", Type.TEXT, true))
                .line(Field.enumOf("type", "Type", true, "ACTION", "CHECK", "MEASURE")).line(new Field("required", "Required to confirm the operation", Type.BOOL, false))
                .line(new Field("min", "Lower limit (measure)", Type.NUMBER, false)).line(new Field("max", "Upper limit (measure)", Type.NUMBER, false)).line(new Field("document", "PLM document for this step", Type.TEXT, false))
                .transition(new Transition("release", "Release", List.of("DRAFT"), "RELEASED", P_PRD_RELEASE)).transition(new Transition("retire", "Retire", List.of("RELEASED"), "RETIRED", P_PRD_RELEASE)).build();
        DocType alert = DocType.of(MODULE, ALERT, "Shop-floor alert").prefix("AL").company(null).optionalLines().statuses("OPEN", "ACKNOWLEDGED", "CLOSED").initial("OPEN").editable().plant("plant").date("raisedOn").currency(null)
                .field(new Field("plant", "Plant", Type.PLANT, true)).field(Field.enumOf("rule", "Rule", true, "OVERLOAD", "LATE", "STALLED", "SHORTAGE", "REWORK_OPEN")).field(new Field("subject", "Work centre or order", Type.TEXT, true))
                .field(Field.enumOf("severity", "Severity", true, "INFO", "WARNING", "CRITICAL")).field(new Field("message", "Message", Type.TEXT, true)).field(new Field("raisedOn", "Raised on", Type.DATE, false)).field(new Field("escalated", "Escalated (not acknowledged in time)", Type.BOOL, false))
                .transition(new Transition("acknowledge", "Acknowledge", List.of("OPEN"), "ACKNOWLEDGED", P_ALERT_SCAN)).transition(new Transition("close", "Close", List.of("OPEN", "ACKNOWLEDGED"), "CLOSED", P_ALERT_SCAN)).build();
        DocType down = DocType.of(MODULE, DOWNTIME, "Downtime").prefix("DT").company(null).optionalLines().statuses("RECORDED").initial("RECORDED").editable("RECORDED").plant("plant").date("date").currency(null)
                .field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("workCentre", "Work centre", Type.TEXT, true)).field(new Field("date", "Date", Type.DATE, true)).field(new Field("minutes", "Minutes down", Type.QTY, true))
                .field(Field.enumOf("reason", "Reason", true, "BREAKDOWN", "CHANGEOVER", "NO_MATERIAL", "NO_OPERATOR", "QUALITY_HOLD", "MAINTENANCE", "OTHER")).field(new Field("planned", "Planned downtime (excluded from availability loss)", Type.BOOL, false)).field(new Field("note", "Note", Type.TEXT, false)).build();
        DocType mps = DocType.of(MODULE, MPS, "Master production schedule").prefix("MP").company(null).statuses("DRAFT", "RELEASED", "CLOSED").initial("DRAFT").editable("DRAFT").plant("plant").date("validFrom").currency(null)
                .field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("title", "Title", Type.TEXT, true)).field(new Field("validFrom", "Valid from", Type.DATE, false))
                .line(new Field("material", "Product (independent demand)", Type.MATERIAL, true)).line(new Field("date", "Needed on", Type.DATE, true)).line(new Field("qty", "Quantity", Type.QTY, true)).line(new Field("note", "Note", Type.TEXT, false))
                .transition(new Transition("release", "Release (MRP plans against it)", List.of("DRAFT"), "RELEASED", P_MPS_RELEASE))
                .transition(new Transition("close", "Close", List.of("DRAFT", "RELEASED"), "CLOSED", P_MPS_RELEASE)).build();
        return List.of(run, plan, ord, wi, alert, down, mps);
    }

    @Override
    public List<RefKind> refKinds() {
        return List.of(new RefKind(MODULE, MRPDATA, "MRP data of a product in one plant (MRP type, controller, lot-sizing, safety stock, lead times, strategy); a filled field overrides the product-level MRP parameters (pp.mrp.plant_data_enabled)",
                List.of(new Field("material", "Product", Type.MATERIAL, true), new Field("plant", "Plant", Type.PLANT, true), Field.enumOf("mrpType", "MRP type: PD = planned by MRP, ND = excluded from planning (blank = PD)", false, MRP_TYPES), new Field("controller", "MRP controller (planner group, free text)", Type.TEXT, false),
                        Field.enumOf("lotKey", "Lot-sizing: LFL = lot for lot (blank), FIXED = multiples of the fixed lot size", false, LOT_KEYS), new Field("fixedLot", "Fixed lot size (lot-sizing FIXED)", Type.QTY, false), new Field("minLot", "Minimum lot size", Type.QTY, false),
                        new Field("maxLot", "Maximum lot size (a larger proposal is split into several planned orders; purchase proposals are not split)", Type.QTY, false), new Field("roundingValue", "Rounding value (proposals are rounded up to a multiple of this)", Type.QTY, false),
                        new Field("safetyStock", "Safety stock for this plant (blank = the product-level value)", Type.QTY, false), new Field("inhouseDays", "In-house production time in working days (made products)", Type.NUMBER, false),
                        new Field("plannedDeliveryDays", "Planned delivery time in working days (bought products)", Type.NUMBER, false), new Field("grProcessingDays", "Goods receipt processing time in working days (bought products)", Type.NUMBER, false),
                        Field.enumOf("mode", "Production strategy for this plant (blank = the product-level value)", false, MODES)), "mrpdata"),
                new RefKind(MODULE, WC_CAPACITY, "Capacity profile of a work centre: parallel machines, shifts, efficiency and utilisation, queue and move time (pp.capacity.profile_enabled)",
                        List.of(new Field("workCentre", "Work centre (code in Product Lifecycle)", Type.TEXT, true), new Field("plant", "Plant", Type.PLANT, true), Field.enumOf("category", "Capacity category", false, "MACHINE", "LABOUR"), new Field("machines", "Parallel machines or workers (blank = 1)", Type.NUMBER, false),
                                new Field("shiftsPerDay", "Shifts per working day", Type.NUMBER, false), new Field("minutesPerShift", "Working minutes per shift", Type.NUMBER, false), new Field("efficiencyBp", "Efficiency in basis points (blank = 10000)", Type.NUMBER, false),
                                new Field("utilisationBp", "Utilisation in basis points (blank = 10000)", Type.NUMBER, false), new Field("queueDays", "Queue time after an operation here in working days (blank = the plant-wide pp.sched.queue_days)", Type.NUMBER, false), new Field("moveDays", "Move time to the next operation in working days", Type.NUMBER, false)), "wccapacity"),
                new RefKind(MODULE, PRODVERSION, "Production version: which bill of material and routing (by number) make a product in a plant for a lot-size range and validity (pp.prodversion.enabled)",
                        List.of(new Field("material", "Product", Type.MATERIAL, true), new Field("plant", "Plant", Type.PLANT, true), new Field("bom", "Bill of material number (blank = the one valid on the order date)", Type.TEXT, false), new Field("routing", "Routing number (blank = the one valid on the order date)", Type.TEXT, false),
                                new Field("lotFrom", "Lot size from (inclusive; blank = no lower bound)", Type.QTY, false), new Field("lotTo", "Lot size to (inclusive; blank = no upper bound)", Type.QTY, false), new Field("validFrom", "Valid from", Type.DATE, false), new Field("validTo", "Valid to", Type.DATE, false)), "prodversion"),
                new RefKind(MODULE, MRP_PARAM, "MRP parameters of a product (code = material number): safety stock and lot-size multiple",
                List.of(new Field("name", "Note", Type.TEXT, false), Field.enumOf("mode", "Production strategy: MTS (default), MTO, ETO or CTO", false, MODES), new Field("safetyStock", "Safety stock", Type.QTY, false), new Field("lotSize", "Lot size multiple (proposals are rounded up to a multiple of this)", Type.QTY, false),
                        new Field("leadTimeDays", "Lead time in working days (in-house production time, or procurement time for a bought product)", Type.NUMBER, false)), "mrpparam"),
                new RefKind(MODULE, SHOP_HOLIDAY, "Plant holidays (code = plant-date, e.g. 1010-2026-12-25): days no work centre of the plant works",
                        List.of(new Field("plant", "Plant (blank = every plant)", Type.PLANT, false), new Field("date", "Date", Type.DATE, true), new Field("name", "Name", Type.TEXT, false)), "shopholiday"),
                new RefKind(MODULE, PP_RESOURCE, "Labour pools and tools that limit scheduling (code = resource)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("plant", "Plant", Type.PLANT, true), Field.enumOf("type", "Type", true, "LABOUR", "TOOL"), new Field("hoursPerDay", "Hours available per working day (labour hours, or tool hours)", Type.NUMBER, true)), "ppresource"),
                new RefKind(MODULE, WC_RESOURCE, "Resource an operation at a work centre needs (code = work centre-resource): the share of the operation minutes that also occupies the labour pool or tool",
                        List.of(new Field("workCentre", "Work centre", Type.TEXT, true), new Field("resource", "Labour pool or tool", Type.TEXT, true), new Field("ratioPct", "Share of operation minutes needing it (percent, 100 = all)", Type.NUMBER, false)), "wcresource"));
    }
}
