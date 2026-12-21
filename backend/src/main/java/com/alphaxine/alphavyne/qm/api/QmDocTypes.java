package com.alphaxine.alphavyne.qm.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import org.springframework.stereotype.Component;

/** Quality documents: inspection plans, inspection lots with results and usage decision, non-conformance reports with corrective action (QM-001..003). */
@Component
public class QmDocTypes implements DocTypeProvider {
    public static final String MODULE = "qm";
    public static final String PLAN = "INSPPLAN", LOT = "INSPLOT", NCR = "NCR", CERT = "CERT", SPCPARAM = "SPCPARAM", SPCSAMPLE = "SPCSAMPLE", AUDITPROFILE = "AUDITPROFILE", CALREC = "CALREC", WARRANTY = "WARRANTY", STANDARD = "QM_STANDARD", VISIONRESULT = "VISIONRESULT", VISION_CHECKPOINT = "VISION_CHECKPOINT";
    /** Wave 9b: sample-size table (configuration document), dynamic modification rule set, skipped-receipt log, supplier claim, SPC rule set (reference data). */
    public static final String SAMPLETABLE = "SAMPLETABLE", DYNMOD = "DYNMOD", SKIPLOT = "SKIPLOT", SUPCLAIM = "SUPCLAIM", SPC_RULESET = "SPC_RULESET";
    public static final String P_SUPCLAIM_SUBMIT = "qm.supclaim.submit", P_SUPCLAIM_SETTLE = "qm.supclaim.settle", P_DASHBOARD_READ = "qm.dashboard.read", P_WORKLIST_READ = "qm.worklist.read", P_CERT_READ = "qm.cert.read";
    /** Gap wave 4 (PPQM): defects recorded against a lot, notification items, master characteristics, methods, catalog codes and product families. */
    public static final String DEFECT = "DEFECT", NCRITEM = "NCRITEM", MASTERCHAR = "QM_MASTERCHAR", METHOD = "QM_METHOD", CATALOG = "QM_CATALOG", FAMILY = "QM_FAMILY", FAMILY_ITEM = "QM_FAMILY_ITEM";
    public static final String[] CATALOG_TYPES = {"DEFECT", "CAUSE", "LOCATION", "USAGE_DECISION", "TASK", "ACTIVITY"};
    public static final String[] NOTIF_TYPES = {"INTERNAL", "VENDOR", "CUSTOMER", "EIGHT_D"};
    public static final String[] ITEM_TYPES = {"DEFECT", "CAUSE", "TASK", "ACTIVITY"};
    public static final String P_DEFECT_CANCEL = "qm.defect.cancel", P_NCRITEM_WORK = "qm.ncritem.work", P_ANALYSIS_READ = "qm.analysis.read", P_AUTO_DECIDE = "qm.insplot.autodecide";
    public static final String[] LEVELS = {"NORMAL", "TIGHTENED", "REDUCED", "SKIP"};
    public static final String[] CLAIM_TYPES = {"RETURN_TO_VENDOR", "CREDIT_NOTE", "REPLACEMENT", "REWORK_AT_SUPPLIER"};
    public static final String P_WARRANTY_DECIDE = "qm.warranty.decide", P_WARRANTY_ANALYSE = "qm.warranty.analyse", P_VISION_REVIEW = "qm.visionresult.review";
    public static final String[] CERT_TYPES = {"COC", "MTC"};
    public static final String[] ORIGINS = {"GOODS_RECEIPT", "IN_PROCESS", "PRODUCTION"};
    public static final String[] SAMPLE_TYPES = {"ALL", "FIXED", "PERCENT", "TABLE"};
    public static final String[] CHAR_TYPES = {"QUANTITATIVE", "QUALITATIVE"};
    public static final String[] SEVERITIES = {"MINOR", "MAJOR", "CRITICAL"};
    public static final String P_PLAN_ACTIVATE = "qm.inspplan.activate", P_LOT_RECORD = "qm.insplot.record", P_LOT_DECIDE = "qm.insplot.decide", P_NCR_WORK = "qm.ncr.work", P_NCR_CLOSE = "qm.ncr.close", P_FLOW = "qm.flow.create", P_CERT_REVOKE = "qm.cert.revoke", P_AUDIT_EXPORT = "qm.auditexport.read", P_SPC_READ = "qm.spc.read", P_CAL_READ = "qm.calibration.read", P_CAPA_READ = "qm.capa.read";

    @Override
    public List<DocType> docTypes() {
        DocType plan = DocType.of(MODULE, PLAN, "Inspection plan").prefix("IP").statuses("DRAFT", "ACTIVE", "INACTIVE").editable("DRAFT").plant("plant").company(null).date(null).currency(null)
                .field(new Field("material", "Material", Type.MATERIAL, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(Field.enumOf("origin", "Inspect at", true, ORIGINS))
                .field(Field.enumOf("sampleType", "Sample", true, SAMPLE_TYPES)).field(new Field("sampleValue", "Sample size (units for FIXED, whole percent for PERCENT)", Type.NUMBER, false)).field(Field.doc("sampleTable", "Sample-size table (sample type TABLE; an active table of your own, the product ships none)", false, SAMPLETABLE)).field(new Field("standard", "Quality standard or specification reference (free text)", Type.TEXT, false)).field(Field.ref("standardRef", "Quality standard (configuration; optional)", false, STANDARD))
                .field(new Field("processStep", "Process step or operation number the plan applies to (IN_PROCESS plans)", Type.TEXT, false)).field(new Field("process", "Process or work centre description (IN_PROCESS plans)", Type.TEXT, false))
                .field(Field.ref("family", "Product family: the plan also serves every other material assigned to the family (qm.plan.group_enabled; this plan's material must belong to it)", false, FAMILY))
                .line(new Field("characteristic", "Characteristic", Type.TEXT, true)).line(Field.enumOf("type", "Type", true, CHAR_TYPES)).line(new Field("lower", "Lower limit", Type.QTY, false)).line(new Field("upper", "Upper limit", Type.QTY, false)).line(new Field("unit", "Unit of measure (text)", Type.TEXT, false))
                .line(Field.ref("master", "Master characteristic: name, type, limits, unit and method are taken from it (qm.mastchar.enabled)", false, MASTERCHAR)).line(new Field("operation", "Inspection operation number (qm.mastchar.enabled)", Type.NUMBER, false)).line(new Field("workCentre", "Work centre or inspection point of the operation (free text)", Type.TEXT, false))
                .line(Field.ref("method", "Inspection method (qm.mastchar.enabled)", false, METHOD))
                .transition(new Transition("activate", "Activate (replaces the active plan of the same material and origin)", List.of("DRAFT"), "ACTIVE", P_PLAN_ACTIVATE))
                .transition(new Transition("deactivate", "Switch off", List.of("ACTIVE"), "INACTIVE", P_PLAN_ACTIVATE)).build();
        DocType lot = DocType.of(MODULE, LOT, "Inspection lot").prefix("IL").statuses("CREATED", "IN_INSPECTION", "ACCEPTED", "REJECTED", "ACCEPTED_DEVIATION", "CANCELLED").initial("CREATED").editable().plant("plant").company(null).date(null).currency(null)
                .field(new Field("material", "Material", Type.MATERIAL, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(Field.enumOf("origin", "Origin", true, ORIGINS)).field(new Field("reference", "Source document (production order, goods receipt)", Type.TEXT, true))
                .field(new Field("qty", "Lot quantity", Type.QTY, true)).field(Field.doc("plan", "Inspection plan", true, PLAN)).field(new Field("supplier", "Supplier (goods receipts)", Type.PARTNER, false))
                .field(new Field("batch", "Batch the lot covers (qm.lot.batch_enabled)", Type.TEXT, false)).field(new Field("serial", "Serial number or range the lot covers (qm.lot.batch_enabled)", Type.TEXT, false))
                .line(new Field("characteristic", "Characteristic", Type.TEXT, true)).line(Field.enumOf("type", "Type", true, CHAR_TYPES)).line(new Field("lower", "Lower limit", Type.QTY, false)).line(new Field("upper", "Upper limit", Type.QTY, false)).line(new Field("unit", "Unit", Type.TEXT, false))
                .transition(new Transition("record", "Record a result", List.of("CREATED", "IN_INSPECTION"), "IN_INSPECTION", P_LOT_RECORD, false,
                        List.of(new Field("line", "Characteristic line number", Type.NUMBER, true), new Field("value", "Measured value (quantitative)", Type.QTY, false), Field.enumOf("verdict", "Verdict (qualitative)", false, "PASS", "FAIL"), new Field("note", "Note", Type.TEXT, false), new Field("instrument", "Measuring instrument (equipment number)", Type.TEXT, false), new Field("defectiveUnits", "Defective units found in the sample for this characteristic (plans with a sample-size table)", Type.NUMBER, false))))
                .transition(new Transition("accept", "Usage decision: accept", List.of("IN_INSPECTION"), "ACCEPTED", P_LOT_DECIDE, false, List.of(new Field("comment", "Comment", Type.TEXT, false), new Field("code", "Usage decision code (catalog, qm.decision.codes_enabled)", Type.TEXT, false), Field.enumOf("followUp", "Follow-up action", false, "NONE", "NCR"))))
                .transition(new Transition("accept_deviation", "Usage decision: accept with deviation", List.of("IN_INSPECTION"), "ACCEPTED_DEVIATION", P_LOT_DECIDE, false, List.of(new Field("comment", "Justification of the deviation", Type.TEXT, true), new Field("code", "Usage decision code (catalog, qm.decision.codes_enabled)", Type.TEXT, false), Field.enumOf("followUp", "Follow-up action", false, "NONE", "NCR"))))
                .transition(new Transition("reject", "Usage decision: reject", List.of("IN_INSPECTION"), "REJECTED", P_LOT_DECIDE, false, List.of(new Field("comment", "Reason", Type.TEXT, true), new Field("code", "Usage decision code (catalog, qm.decision.codes_enabled)", Type.TEXT, false), Field.enumOf("followUp", "Follow-up action", false, "NONE", "NCR"))))
                .transition(new Transition("record_unit", "Record the result of one sample unit (qm.results.units_enabled)", List.of("CREATED", "IN_INSPECTION"), "IN_INSPECTION", P_LOT_RECORD, false,
                        List.of(new Field("line", "Characteristic line number", Type.NUMBER, true), new Field("unit", "Sample unit number (1 to the sample size)", Type.NUMBER, true), new Field("value", "Measured value (quantitative)", Type.QTY, false), Field.enumOf("verdict", "Verdict (qualitative)", false, "PASS", "FAIL"), new Field("note", "Note", Type.TEXT, false))))
                .transition(new Transition("cancel", "Cancel", List.of("CREATED"), "CANCELLED", P_LOT_DECIDE)).build();
        DocType ncr = DocType.of(MODULE, NCR, "Non-conformance report").prefix("NC").statuses("OPEN", "ANALYSIS", "ACTION", "CLOSED").initial("OPEN").editable("OPEN").company(null).date(null).currency(null).partner("supplier", "VENDOR")
                .field(new Field("title", "Title", Type.TEXT, true)).field(new Field("material", "Material", Type.MATERIAL, false)).field(Field.doc("lot", "Inspection lot", false, LOT)).field(new Field("supplier", "Supplier (when the defect came from a vendor)", Type.PARTNER, false))
                .field(Field.enumOf("severity", "Severity", true, SEVERITIES)).field(new Field("quantity", "Quantity affected", Type.QTY, false)).field(new Field("description", "What was found", Type.TEXTAREA, true))
                .field(Field.enumOf("notifType", "Notification type (blank = vendor when a supplier is named, else internal; qm.ncr.types_enabled)", false, NOTIF_TYPES)).field(new Field("customer", "Customer (customer complaints; qm.ncr.types_enabled)", Type.PARTNER, false))
                .transition(new Transition("analyse", "Record root cause", List.of("OPEN"), "ANALYSIS", P_NCR_WORK, false, List.of(new Field("rootCause", "Root cause", Type.TEXT, true))))
                .transition(new Transition("plan_action", "Plan corrective / preventive action", List.of("ANALYSIS"), "ACTION", P_NCR_WORK, false,
                        List.of(new Field("action", "Corrective and preventive action", Type.TEXT, true), new Field("owner", "Owner", Type.TEXT, true), new Field("dueDate", "Due date", Type.DATE, false))))
                .transition(new Transition("close", "Close with effectiveness check", List.of("ACTION"), "CLOSED", P_NCR_CLOSE, false, List.of(new Field("effectiveness", "Effectiveness check", Type.TEXT, true)))).build();
        DocType cert = DocType.of(MODULE, CERT, "Certificate (CoC / MTC)").prefix("CE").statuses("ISSUED", "REVOKED").initial("ISSUED").editable().plant(null).company(null).date(null).currency(null).optionalLines()
                .field(Field.enumOf("certType", "Certificate type (CoC = certificate of conformance, MTC = material test certificate with measured values)", true, CERT_TYPES)).field(Field.doc("lot", "Accepted inspection lot", true, LOT))
                .field(new Field("recipient", "Issued to (customer name or reference)", Type.TEXT, false)).field(new Field("remarks", "Remarks", Type.TEXT, false))
                .transition(new Transition("revoke", "Revoke the certificate", List.of("ISSUED"), "REVOKED", P_CERT_REVOKE, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        DocType spcParam = DocType.of(MODULE, SPCPARAM, "SPC process parameter").prefix("SP").statuses("ACTIVE", "INACTIVE").initial("ACTIVE").editable("ACTIVE").plant(null).company(null).date(null).currency(null).optionalLines()
                .field(new Field("name", "Parameter (what is measured)", Type.TEXT, true)).field(new Field("material", "Material or product (optional)", Type.MATERIAL, false)).field(new Field("unit", "Unit of measure (text)", Type.TEXT, false))
                .field(new Field("subgroupSize", "Readings per subgroup (2 to 10)", Type.NUMBER, true)).field(new Field("lsl", "Lower specification limit", Type.QTY, false)).field(new Field("usl", "Upper specification limit", Type.QTY, false)).field(new Field("target", "Target", Type.QTY, false))
                .field(new Field("baseline", "Subgroups the control limits are computed from (0 = configured default)", Type.NUMBER, false)).field(Field.ref("ruleset", "SPC rule set (blank = the setting qm.spc.ruleset, then qm.spc.rules)", false, SPC_RULESET))
                .transition(new Transition("deactivate", "Switch off", List.of("ACTIVE"), "INACTIVE", P_PLAN_ACTIVATE)).transition(new Transition("activate", "Switch on", List.of("INACTIVE"), "ACTIVE", P_PLAN_ACTIVATE)).build();
        DocType spcSample = DocType.of(MODULE, SPCSAMPLE, "SPC subgroup (readings)").prefix("SS").statuses("RECORDED").initial("RECORDED").editable().plant(null).company(null).currency(null).date(null)
                .field(Field.doc("parameter", "Process parameter", true, SPCPARAM)).field(new Field("takenOn", "Taken on", Type.DATE, false)).field(new Field("note", "Note (shift, machine, lot)", Type.TEXT, false))
                .line(new Field("value", "Reading", Type.QTY, true)).build();
        DocType cal = DocType.of(MODULE, CALREC, "Calibration record").prefix("CA").statuses("RECORDED").initial("RECORDED").editable().plant(null).company(null).currency(null).date(null)
                .field(new Field("equipment", "Instrument (equipment number in the asset register; it must be flagged as requiring calibration)", Type.TEXT, true)).field(new Field("performedOn", "Calibrated on", Type.DATE, true))
                .field(new Field("performedBy", "Calibrated by (person or laboratory)", Type.TEXT, true)).field(new Field("referenceStandard", "Reference standard used (identification)", Type.TEXT, false))
                .field(new Field("externalCertificate", "External calibration certificate number", Type.TEXT, false)).field(new Field("nextDueDate", "Next calibration due (blank = the instrument's interval from the calibration date)", Type.DATE, false))
                .line(new Field("characteristic", "Calibration point", Type.TEXT, true)).line(new Field("nominal", "Nominal value", Type.QTY, true)).line(new Field("tolerance", "Permitted deviation (plus or minus)", Type.QTY, true))
                .line(new Field("asFound", "As found", Type.QTY, true)).line(new Field("asLeft", "As left (after adjustment; blank when not adjusted)", Type.QTY, false)).build();
        DocType war = DocType.of(MODULE, WARRANTY, "Warranty / defect-liability claim").prefix("WC").statuses("OPEN", "ACCEPTED", "RESOLVED", "REJECTED").initial("OPEN").editable("OPEN").plant(null).company(null).date("claimedOn").currency(null).partner("customer", "CUSTOMER")
                .field(new Field("customer", "Customer", Type.PARTNER, false)).field(new Field("material", "Material delivered", Type.MATERIAL, true)).field(new Field("serial", "Serial or batch number", Type.TEXT, false))
                .field(new Field("deliveryRef", "Delivery or billing document the unit was sold on", Type.TEXT, false)).field(new Field("deliveredOn", "Delivered on (start of the warranty)", Type.DATE, true))
                .field(new Field("warrantyMonths", "Warranty or defect-liability period in months (blank = config qm.warranty.default_months)", Type.NUMBER, false)).field(new Field("claimedOn", "Claimed on", Type.DATE, true))
                .field(new Field("description", "Defect as reported (free text; grouped by the NLP provider)", Type.TEXTAREA, true)).field(new Field("failureMode", "Failure mode (optional, free text)", Type.TEXT, false))
                .field(Field.enumOf("severity", "Severity", false, SEVERITIES)).field(new Field("repairCost", "Cost of the remedy (minor units)", Type.MONEY, false)).field(new Field("currency", "Currency of the cost", Type.CURRENCY, false))
                .transition(new Transition("accept", "Accept the claim", List.of("OPEN"), "ACCEPTED", P_WARRANTY_DECIDE, false, List.of(Field.enumOf("goodwill", "Out-of-warranty claim accepted as goodwill", false, "YES", "NO"), new Field("rootCause", "Root cause (if known)", Type.TEXT, false))))
                .transition(new Transition("reject", "Reject the claim", List.of("OPEN"), "REJECTED", P_WARRANTY_DECIDE, false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("resolve", "Resolve (remedy done)", List.of("ACCEPTED"), "RESOLVED", P_WARRANTY_DECIDE, false, List.of(new Field("resolution", "Remedy (repair, replacement, credit)", Type.TEXT, true), new Field("rootCause", "Root cause", Type.TEXT, false), new Field("repairCost", "Cost of the remedy (minor units)", Type.MONEY, false)))).build();
        DocType vis = DocType.of(MODULE, VISIONRESULT, "Vision inspection result").prefix("VI").statuses("RECORDED", "REVIEWED").initial("RECORDED").editable().plant(null).company(null).date(null).currency(null)
                .field(Field.ref("checkpoint", "Vision checkpoint (configuration)", true, VISION_CHECKPOINT)).field(new Field("imageRef", "Image reference (storage key or URL; the image itself is not stored here)", Type.TEXT, true))
                .field(new Field("productionOrder", "Production order (optional)", Type.TEXT, false)).field(new Field("operation", "Process step or operation (optional)", Type.TEXT, false)).field(new Field("material", "Material (optional)", Type.MATERIAL, false))
                .transition(new Transition("review", "Human review of the result", List.of("RECORDED"), "REVIEWED", P_VISION_REVIEW, false, List.of(Field.enumOf("decision", "Decision", true, "CONFIRM_PASS", "CONFIRM_FAIL"), new Field("note", "Note", Type.TEXT, false)))).build();
        DocType table = DocType.of(MODULE, SAMPLETABLE, "Sample-size table").prefix("ST").statuses("DRAFT", "ACTIVE", "INACTIVE").editable("DRAFT").plant(null).company(null).date(null).currency(null)
                .field(new Field("name", "Name", Type.TEXT, true)).field(new Field("source", "Where the values come from (the standard, edition and inspection level your quality authority chose; the product ships none)", Type.TEXT, false))
                .line(new Field("lotFrom", "Lot size from (units, inclusive)", Type.NUMBER, true)).line(new Field("lotTo", "Lot size to (units, inclusive)", Type.NUMBER, true)).line(new Field("sampleSize", "Sample size (units)", Type.NUMBER, true))
                .line(new Field("acceptNumber", "Acceptance number (defective units allowed)", Type.NUMBER, true)).line(new Field("rejectNumber", "Rejection number (defective units that force rejection)", Type.NUMBER, true))
                .transition(new Transition("activate", "Activate (plans can then use it)", List.of("DRAFT"), "ACTIVE", P_PLAN_ACTIVATE)).transition(new Transition("deactivate", "Switch off", List.of("ACTIVE"), "INACTIVE", P_PLAN_ACTIVATE)).build();
        DocType dyn = DocType.of(MODULE, DYNMOD, "Dynamic modification rule set").prefix("DM").statuses("DRAFT", "ACTIVE", "INACTIVE").editable("DRAFT").plant(null).company(null).date(null).currency(null).partner("supplier", "VENDOR")
                .field(new Field("name", "Name", Type.TEXT, true)).field(new Field("supplier", "Supplier (blank = every supplier)", Type.PARTNER, false)).field(new Field("material", "Material (blank = every material)", Type.MATERIAL, false))
                .field(new Field("minLots", "Decided lots a supplier needs in the window before its score counts (fewer lots: normal inspection)", Type.NUMBER, true))
                .line(new Field("scoreFromBp", "Quality score from (basis points, inclusive)", Type.NUMBER, true)).line(new Field("scoreToBp", "Quality score to (basis points, inclusive)", Type.NUMBER, true)).line(Field.enumOf("level", "Inspection level", true, LEVELS))
                .line(new Field("sampleFactorBp", "Sample size factor in basis points (TIGHTENED above 10000, REDUCED below)", Type.NUMBER, false)).line(new Field("skipEvery", "SKIP: still inspect every Nth receipt (at least 2)", Type.NUMBER, false))
                .transition(new Transition("activate", "Activate", List.of("DRAFT"), "ACTIVE", P_PLAN_ACTIVATE)).transition(new Transition("deactivate", "Switch off", List.of("ACTIVE"), "INACTIVE", P_PLAN_ACTIVATE)).build();
        DocType skip = DocType.of(MODULE, SKIPLOT, "Skipped receipt (no inspection lot)").prefix("SK").statuses("RECORDED").initial("RECORDED").editable().plant("plant").company(null).date(null).currency(null).optionalLines()
                .field(new Field("material", "Material", Type.MATERIAL, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("supplier", "Supplier", Type.PARTNER, false)).field(new Field("reference", "Goods receipt", Type.TEXT, true))
                .field(Field.doc("rule", "Rule set that allowed the skip", true, DYNMOD)).field(new Field("scoreBp", "Supplier quality score at the time (basis points)", Type.NUMBER, false)).build();
        DocType claim = DocType.of(MODULE, SUPCLAIM, "Supplier claim").prefix("SC").statuses("DRAFT", "SUBMITTED", "SETTLED", "DECLINED", "CANCELLED").editable("DRAFT").plant(null).company(null).date(null).amount("claimAmount").currency("currency").partner("supplier", "VENDOR").optionalLines()
                .field(Field.doc("ncr", "Non-conformance report", true, NCR)).field(new Field("supplier", "Supplier", Type.PARTNER, false)).field(Field.enumOf("claimType", "What is claimed", true, CLAIM_TYPES))
                .field(new Field("quantity", "Quantity concerned", Type.QTY, false)).field(new Field("claimAmount", "Amount claimed (minor units)", Type.MONEY, false)).field(new Field("currency", "Currency", Type.CURRENCY, false)).field(new Field("reason", "Reason and what the supplier is asked to do", Type.TEXTAREA, true))
                .transition(new Transition("submit", "Record as submitted to the supplier (nothing is sent from here)", List.of("DRAFT"), "SUBMITTED", P_SUPCLAIM_SUBMIT, false, List.of(new Field("supplierReference", "Supplier's reference (RMA, claim number)", Type.TEXT, false))))
                .transition(new Transition("settle", "Settled", List.of("SUBMITTED"), "SETTLED", P_SUPCLAIM_SETTLE, false, List.of(new Field("settlementRef", "Credit note, replacement or return reference", Type.TEXT, true), new Field("settledAmount", "Amount settled (minor units)", Type.MONEY, false), new Field("settlementNote", "Note", Type.TEXT, false))))
                .transition(new Transition("declined", "Declined by the supplier", List.of("SUBMITTED"), "DECLINED", P_SUPCLAIM_SETTLE, false, List.of(new Field("reason", "Supplier's reason", Type.TEXT, true))))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "SUBMITTED"), "CANCELLED", P_SUPCLAIM_SUBMIT, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        DocType defect = DocType.of(MODULE, DEFECT, "Defect (against an inspection lot)").prefix("DF").statuses("RECORDED", "CANCELLED").initial("RECORDED").editable("RECORDED").plant(null).company(null).date("recordedOn").currency(null).optionalLines()
                .field(Field.doc("lot", "Inspection lot", true, LOT)).field(new Field("lineNo", "Characteristic line it was found on (optional)", Type.NUMBER, false)).field(new Field("defectCode", "Defect code (catalog of type DEFECT)", Type.TEXT, true))
                .field(new Field("location", "Location code (catalog of type LOCATION; optional)", Type.TEXT, false)).field(new Field("cause", "Cause code (catalog of type CAUSE; optional)", Type.TEXT, false))
                .field(Field.enumOf("defectClass", "Class (blank = the class of the defect code)", false, SEVERITIES)).field(new Field("qty", "Number of units or occurrences (blank = 1)", Type.QTY, false)).field(new Field("note", "Note", Type.TEXT, false)).field(new Field("recordedOn", "Recorded on", Type.DATE, false))
                .transition(new Transition("cancel", "Cancel the defect record", List.of("RECORDED"), "CANCELLED", P_DEFECT_CANCEL, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        DocType item = DocType.of(MODULE, NCRITEM, "Notification item (defect, cause, task, activity)").prefix("NI").statuses("OPEN", "DONE", "CANCELLED").initial("OPEN").editable("OPEN").plant(null).company(null).date("dueDate").currency(null).optionalLines()
                .field(Field.doc("ncr", "Non-conformance report", true, NCR)).field(Field.enumOf("itemType", "Item type", true, ITEM_TYPES)).field(new Field("code", "Catalog code (matching the item type; optional)", Type.TEXT, false)).field(new Field("text", "Description", Type.TEXT, true))
                .field(new Field("owner", "Owner (tasks and activities)", Type.TEXT, false)).field(new Field("dueDate", "Due date (tasks and activities)", Type.DATE, false)).field(new Field("source", "Source record (a defect number when created from lot defects)", Type.TEXT, false))
                .transition(new Transition("complete", "Mark done", List.of("OPEN"), "DONE", P_NCRITEM_WORK, false, List.of(new Field("result", "Result", Type.TEXT, false))))
                .transition(new Transition("cancel", "Cancel the item", List.of("OPEN"), "CANCELLED", P_NCRITEM_WORK, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        return List.of(plan, lot, ncr, cert, spcParam, spcSample, cal, war, vis, table, dyn, skip, claim, defect, item);
    }

    @Override
    public List<RefKind> refKinds() {
        return List.of(new RefKind(MODULE, MASTERCHAR, "Master inspection characteristics (a reusable characteristic with type, limits, unit and method; plan lines that name one take their content from it, qm.mastchar.enabled)",
                        List.of(new Field("name", "Characteristic name", Type.TEXT, true), Field.enumOf("type", "Type", true, CHAR_TYPES), new Field("lower", "Lower limit", Type.QTY, false), new Field("upper", "Upper limit", Type.QTY, false), new Field("unit", "Unit of measure (text)", Type.TEXT, false),
                                new Field("decimals", "Decimals shown for results (0 to 6)", Type.NUMBER, false), Field.ref("method", "Inspection method", false, METHOD), new Field("revision", "Revision (raise it when the limits change; plans keep the revision they copied)", Type.NUMBER, false)), "mastchar"),
                new RefKind(MODULE, METHOD, "Inspection methods (how a characteristic is checked: instruction text and instrument type)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("instruction", "Instruction shown to the inspector", Type.TEXTAREA, false), new Field("equipmentType", "Instrument or tool type (free text)", Type.TEXT, false)), "qmmethod"),
                new RefKind(MODULE, CATALOG, "Quality catalog codes: defect, cause, location, usage decision, task and activity codes (a defect code carries its class, a usage decision code its outcome)",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("catalogType", "Catalog type", true, CATALOG_TYPES), Field.enumOf("defectClass", "Defect class (defect codes)", false, SEVERITIES),
                                Field.enumOf("outcome", "Outcome (usage decision codes)", false, "ACCEPT", "ACCEPT_DEVIATION", "REJECT"), new Field("group", "Code group (free text, for reports)", Type.TEXT, false)), "qmcatalog"),
                new RefKind(MODULE, FAMILY, "Product families for inspection planning (one plan serves every material of the family; qm.plan.group_enabled)",
                        List.of(new Field("name", "Name", Type.TEXT, true)), "qmfamily"),
                new RefKind(MODULE, FAMILY_ITEM, "Materials assigned to a product family (a material belongs to one family)",
                        List.of(Field.ref("family", "Product family", true, FAMILY), new Field("material", "Material", Type.MATERIAL, true)), "qmfamilyitem"),
                new RefKind(MODULE, STANDARD, "Quality standards and specifications that inspection plans are mapped to (issuer, version and clause are entered by your quality authority; the product ships none)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("issuer", "Issuing body (for example ISO, BIS, customer)", Type.TEXT, false), new Field("version", "Version or edition", Type.TEXT, false), new Field("clause", "Clause or section", Type.TEXT, false), new Field("description", "What it requires", Type.TEXTAREA, false)), "qualitystandard"),
                new RefKind(MODULE, VISION_CHECKPOINT, "Vision checkpoints (a camera inspection at a production line and process step: provider, model, defect classes, confidence threshold, action on failure)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("productionLine", "Production line or work centre", Type.TEXT, false), new Field("processStep", "Process step or operation", Type.TEXT, false),
                                new Field("provider", "Provider id (blank = config qm.vision.provider)", Type.TEXT, false), new Field("model", "Model name or version at the provider", Type.TEXT, false),
                                new Field("defectClasses", "Defect classes that count (comma-separated; blank = every class the provider reports)", Type.TEXT, false), new Field("minConfidenceBp", "Confidence at or above which a defect fails the item, in basis points (blank = config qm.vision.min_confidence_bp)", Type.NUMBER, false),
                                Field.enumOf("onFail", "On a failed item", false, "RECORD_ONLY", "RAISE_NCR"),
                                new Field("holdsOperation", "Gate: the process step (operation) cannot be confirmed on a production order until a result of this checkpoint for that order and step has passed", Type.BOOL, false)), "visioncheckpoint"),
                new RefKind(MODULE, SPC_RULESET, "SPC rule sets (which control-chart signals run and their run lengths; a parameter or the setting qm.spc.ruleset names one; the product decides no standard, the demo presets are examples)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("rules", "Rules that run (comma-separated numbers 1 to 6: 1 beyond 3 sigma, 2 run on one side, 3 trend, 4 alternating, 5 two of three beyond 2 sigma, 6 four of five beyond 1 sigma)", Type.TEXT, true),
                                new Field("runLength", "Rule 2: points in a row on one side of the centre line (blank = 9)", Type.NUMBER, false), new Field("trendLength", "Rule 3: points in a row rising or falling (blank = 6)", Type.NUMBER, false), new Field("alternatingLength", "Rule 4: points in a row alternating (blank = 14)", Type.NUMBER, false),
                                new Field("note", "Source or note", Type.TEXT, false)), "spcruleset"),
                new RefKind(MODULE, AUDITPROFILE, "Audit export profiles (the checks and document scope of an external or regulatory audit pack)",
                List.of(new Field("name", "Name", Type.TEXT, true), new Field("standardReference", "Standard or clause reference (free text, entered by the customer's quality authority)", Type.TEXT, false),
                        new Field("scope", "Documents in scope (comma-separated: qm.INSPLOT, qm.NCR, qm.CERT, qm.INSPPLAN, mm.GR)", Type.TEXT, true),
                        new Field("checkDecisionAttributed", "Check: every usage decision names who decided, when, and (reject / deviation) why", Type.BOOL, false), new Field("checkFourEyes", "Check: nobody decided on a lot whose results they recorded", Type.BOOL, false),
                        new Field("checkNcrClosure", "Check: closed non-conformance reports have root cause, action and effectiveness check", Type.BOOL, false), new Field("checkCertificateSeal", "Check: every issued certificate verifies (seal intact, lot unchanged)", Type.BOOL, false),
                        new Field("checkAuditComplete", "Check: every document in scope has its creation in the audit trail", Type.BOOL, false), new Field("retentionYears", "Retention period in years (information for the pack header)", Type.NUMBER, false)), "auditprofile"));
    }

    @Override
    public List<RefSeed> demoReferenceData() {
        return List.of(new RefSeed(SPC_RULESET, "DEMO-NELSON-STYLE", java.util.Map.of("name", "Six Nelson-style rules (demo preset, not a customer standard)", "rules", "1,2,3,4,5,6", "runLength", 9L, "trendLength", 6L, "alternatingLength", 14L)),
                new RefSeed(SPC_RULESET, "DEMO-WE-STYLE", java.util.Map.of("name", "Western Electric-style rules (demo preset, not a customer standard): beyond 3 sigma, 2 of 3 beyond 2 sigma, 4 of 5 beyond 1 sigma, 8 in a row on one side", "rules", "1,2,5,6", "runLength", 8L)),
                new RefSeed(AUDITPROFILE, "DEMO-GENERAL", java.util.Map.of("name", "General quality audit (demo)", "scope", "qm.INSPPLAN,qm.INSPLOT,qm.NCR,qm.CERT", "checkDecisionAttributed", true, "checkNcrClosure", true, "checkAuditComplete", true)),
                new RefSeed(AUDITPROFILE, "DEMO-STRICT", java.util.Map.of("name", "Strict pack with four-eyes and certificate seals (demo; map to your standard before use)", "scope", "qm.INSPPLAN,qm.INSPLOT,qm.NCR,qm.CERT,mm.GR", "checkDecisionAttributed", true, "checkFourEyes", true, "checkNcrClosure", true, "checkCertificateSeal", true, "checkAuditComplete", true, "retentionYears", 10L)));
    }
}
