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
    public static final String P_WARRANTY_DECIDE = "qm.warranty.decide", P_WARRANTY_ANALYSE = "qm.warranty.analyse", P_VISION_REVIEW = "qm.visionresult.review";
    public static final String[] CERT_TYPES = {"COC", "MTC"};
    public static final String[] ORIGINS = {"GOODS_RECEIPT", "IN_PROCESS", "PRODUCTION"};
    public static final String[] SAMPLE_TYPES = {"ALL", "FIXED", "PERCENT"};
    public static final String[] CHAR_TYPES = {"QUANTITATIVE", "QUALITATIVE"};
    public static final String[] SEVERITIES = {"MINOR", "MAJOR", "CRITICAL"};
    public static final String P_PLAN_ACTIVATE = "qm.inspplan.activate", P_LOT_RECORD = "qm.insplot.record", P_LOT_DECIDE = "qm.insplot.decide", P_NCR_WORK = "qm.ncr.work", P_NCR_CLOSE = "qm.ncr.close", P_FLOW = "qm.flow.create", P_CERT_REVOKE = "qm.cert.revoke", P_AUDIT_EXPORT = "qm.auditexport.read", P_SPC_READ = "qm.spc.read", P_CAL_READ = "qm.calibration.read", P_CAPA_READ = "qm.capa.read";

    @Override
    public List<DocType> docTypes() {
        DocType plan = DocType.of(MODULE, PLAN, "Inspection plan").prefix("IP").statuses("DRAFT", "ACTIVE", "INACTIVE").editable("DRAFT").plant("plant").company(null).date(null).currency(null)
                .field(new Field("material", "Material", Type.MATERIAL, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(Field.enumOf("origin", "Inspect at", true, ORIGINS))
                .field(Field.enumOf("sampleType", "Sample", true, SAMPLE_TYPES)).field(new Field("sampleValue", "Sample size (units for FIXED, whole percent for PERCENT)", Type.NUMBER, false)).field(new Field("standard", "Quality standard or specification reference (free text)", Type.TEXT, false)).field(Field.ref("standardRef", "Quality standard (configuration; optional)", false, STANDARD))
                .field(new Field("processStep", "Process step or operation number the plan applies to (IN_PROCESS plans)", Type.TEXT, false)).field(new Field("process", "Process or work centre description (IN_PROCESS plans)", Type.TEXT, false))
                .line(new Field("characteristic", "Characteristic", Type.TEXT, true)).line(Field.enumOf("type", "Type", true, CHAR_TYPES)).line(new Field("lower", "Lower limit", Type.QTY, false)).line(new Field("upper", "Upper limit", Type.QTY, false)).line(new Field("unit", "Unit of measure (text)", Type.TEXT, false))
                .transition(new Transition("activate", "Activate (replaces the active plan of the same material and origin)", List.of("DRAFT"), "ACTIVE", P_PLAN_ACTIVATE))
                .transition(new Transition("deactivate", "Switch off", List.of("ACTIVE"), "INACTIVE", P_PLAN_ACTIVATE)).build();
        DocType lot = DocType.of(MODULE, LOT, "Inspection lot").prefix("IL").statuses("CREATED", "IN_INSPECTION", "ACCEPTED", "REJECTED", "ACCEPTED_DEVIATION", "CANCELLED").initial("CREATED").editable().plant("plant").company(null).date(null).currency(null)
                .field(new Field("material", "Material", Type.MATERIAL, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(Field.enumOf("origin", "Origin", true, ORIGINS)).field(new Field("reference", "Source document (production order, goods receipt)", Type.TEXT, true))
                .field(new Field("qty", "Lot quantity", Type.QTY, true)).field(Field.doc("plan", "Inspection plan", true, PLAN)).field(new Field("supplier", "Supplier (goods receipts)", Type.PARTNER, false))
                .line(new Field("characteristic", "Characteristic", Type.TEXT, true)).line(Field.enumOf("type", "Type", true, CHAR_TYPES)).line(new Field("lower", "Lower limit", Type.QTY, false)).line(new Field("upper", "Upper limit", Type.QTY, false)).line(new Field("unit", "Unit", Type.TEXT, false))
                .transition(new Transition("record", "Record a result", List.of("CREATED", "IN_INSPECTION"), "IN_INSPECTION", P_LOT_RECORD, false,
                        List.of(new Field("line", "Characteristic line number", Type.NUMBER, true), new Field("value", "Measured value (quantitative)", Type.QTY, false), Field.enumOf("verdict", "Verdict (qualitative)", false, "PASS", "FAIL"), new Field("note", "Note", Type.TEXT, false), new Field("instrument", "Measuring instrument (equipment number)", Type.TEXT, false))))
                .transition(new Transition("accept", "Usage decision: accept", List.of("IN_INSPECTION"), "ACCEPTED", P_LOT_DECIDE, false, List.of(new Field("comment", "Comment", Type.TEXT, false))))
                .transition(new Transition("accept_deviation", "Usage decision: accept with deviation", List.of("IN_INSPECTION"), "ACCEPTED_DEVIATION", P_LOT_DECIDE, false, List.of(new Field("comment", "Justification of the deviation", Type.TEXT, true))))
                .transition(new Transition("reject", "Usage decision: reject", List.of("IN_INSPECTION"), "REJECTED", P_LOT_DECIDE, false, List.of(new Field("comment", "Reason", Type.TEXT, true))))
                .transition(new Transition("cancel", "Cancel", List.of("CREATED"), "CANCELLED", P_LOT_DECIDE)).build();
        DocType ncr = DocType.of(MODULE, NCR, "Non-conformance report").prefix("NC").statuses("OPEN", "ANALYSIS", "ACTION", "CLOSED").initial("OPEN").editable("OPEN").company(null).date(null).currency(null).partner("supplier", "VENDOR")
                .field(new Field("title", "Title", Type.TEXT, true)).field(new Field("material", "Material", Type.MATERIAL, false)).field(Field.doc("lot", "Inspection lot", false, LOT)).field(new Field("supplier", "Supplier (when the defect came from a vendor)", Type.PARTNER, false))
                .field(Field.enumOf("severity", "Severity", true, SEVERITIES)).field(new Field("quantity", "Quantity affected", Type.QTY, false)).field(new Field("description", "What was found", Type.TEXTAREA, true))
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
                .field(new Field("baseline", "Subgroups the control limits are computed from (0 = configured default)", Type.NUMBER, false))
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
        return List.of(plan, lot, ncr, cert, spcParam, spcSample, cal, war, vis);
    }

    @Override
    public List<RefKind> refKinds() {
        return List.of(new RefKind(MODULE, STANDARD, "Quality standards and specifications that inspection plans are mapped to (issuer, version and clause are entered by your quality authority; the product ships none)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("issuer", "Issuing body (for example ISO, BIS, customer)", Type.TEXT, false), new Field("version", "Version or edition", Type.TEXT, false), new Field("clause", "Clause or section", Type.TEXT, false), new Field("description", "What it requires", Type.TEXTAREA, false)), "qualitystandard"),
                new RefKind(MODULE, VISION_CHECKPOINT, "Vision checkpoints (a camera inspection at a production line and process step: provider, model, defect classes, confidence threshold, action on failure)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("productionLine", "Production line or work centre", Type.TEXT, false), new Field("processStep", "Process step or operation", Type.TEXT, false),
                                new Field("provider", "Provider id (blank = config qm.vision.provider)", Type.TEXT, false), new Field("model", "Model name or version at the provider", Type.TEXT, false),
                                new Field("defectClasses", "Defect classes that count (comma-separated; blank = every class the provider reports)", Type.TEXT, false), new Field("minConfidenceBp", "Confidence at or above which a defect fails the item, in basis points (blank = config qm.vision.min_confidence_bp)", Type.NUMBER, false),
                                Field.enumOf("onFail", "On a failed item", false, "RECORD_ONLY", "RAISE_NCR"),
                                new Field("holdsOperation", "Gate: the process step (operation) cannot be confirmed on a production order until a result of this checkpoint for that order and step has passed", Type.BOOL, false)), "visioncheckpoint"),
                new RefKind(MODULE, AUDITPROFILE, "Audit export profiles (the checks and document scope of an external or regulatory audit pack)",
                List.of(new Field("name", "Name", Type.TEXT, true), new Field("standardReference", "Standard or clause reference (free text, entered by the customer's quality authority)", Type.TEXT, false),
                        new Field("scope", "Documents in scope (comma-separated: qm.INSPLOT, qm.NCR, qm.CERT, qm.INSPPLAN, mm.GR)", Type.TEXT, true),
                        new Field("checkDecisionAttributed", "Check: every usage decision names who decided, when, and (reject / deviation) why", Type.BOOL, false), new Field("checkFourEyes", "Check: nobody decided on a lot whose results they recorded", Type.BOOL, false),
                        new Field("checkNcrClosure", "Check: closed non-conformance reports have root cause, action and effectiveness check", Type.BOOL, false), new Field("checkCertificateSeal", "Check: every issued certificate verifies (seal intact, lot unchanged)", Type.BOOL, false),
                        new Field("checkAuditComplete", "Check: every document in scope has its creation in the audit trail", Type.BOOL, false), new Field("retentionYears", "Retention period in years (information for the pack header)", Type.NUMBER, false)), "auditprofile"));
    }

    @Override
    public List<RefSeed> demoReferenceData() {
        return List.of(new RefSeed(AUDITPROFILE, "DEMO-GENERAL", java.util.Map.of("name", "General quality audit (demo)", "scope", "qm.INSPPLAN,qm.INSPLOT,qm.NCR,qm.CERT", "checkDecisionAttributed", true, "checkNcrClosure", true, "checkAuditComplete", true)),
                new RefSeed(AUDITPROFILE, "DEMO-STRICT", java.util.Map.of("name", "Strict pack with four-eyes and certificate seals (demo; map to your standard before use)", "scope", "qm.INSPPLAN,qm.INSPLOT,qm.NCR,qm.CERT,mm.GR", "checkDecisionAttributed", true, "checkFourEyes", true, "checkNcrClosure", true, "checkCertificateSeal", true, "checkAuditComplete", true, "retentionYears", 10L)));
    }
}
