package com.alphaxine.alphavyne.plm.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Product master documents: bills of material and routings with versions, engineering change records (PLM-002, 003, 004 basics, 005 of PP). */
@Component
public class PlmDocTypes implements DocTypeProvider {
    public static final String MODULE = "plm";
    public static final String BOM = "BOM", ROUTING = "ROUTING", CHANGE = "CHANGE", WORK_CENTRE = "WORK_CENTRE", DOCUMENT = "DOCUMENT", MBOMXFORM = "MBOMXFORM", STDPART = "STDPART", REQUIREMENT = "REQUIREMENT", TRACELINK = "TRACELINK", ASBUILT = "ASBUILT", BOMXTRACT = "BOMXTRACT", GENDESIGN = "GENDESIGN", CHANGEREQ = "CHANGEREQ", BASELINE = "BASELINE", VARFAMILY = "VARFAMILY";
    public static final String P_BX_CONFIRM = "plm.bomxtract.confirm", P_BX_DISCARD = "plm.bomxtract.discard", P_GD_GENERATE = "plm.gendesign.generate", P_GD_DECIDE = "plm.gendesign.decide", P_GD_CLOSE = "plm.gendesign.close";
    public static final String P_DOC_REVISE = "plm.document.revise", P_DOC_MARKUP = "plm.document.markup", P_DOC_RELEASE = "plm.document.release";
    public static final String P_MX_PREPARE = "plm.mbomxform.prepare", P_MX_REVIEW = "plm.mbomxform.review", P_MX_PUBLISH = "plm.mbomxform.publish", P_SP_APPROVE = "plm.stdpart.approve", P_SP_DEPRECATE = "plm.stdpart.deprecate", P_RQ_APPROVE = "plm.requirement.approve", P_TL_REMOVE = "plm.tracelink.remove", P_AB_CAPTURE = "plm.asbuilt.capture", P_AB_SEAL = "plm.asbuilt.seal";
    public static final String P_BOM_RELEASE = "plm.bom.release", P_RT_RELEASE = "plm.routing.release", P_CH_SUBMIT = "plm.change.submit", P_CH_APPROVE = "plm.change.approve", P_CH_IMPL = "plm.change.implement";
    public static final String P_CR_SUBMIT = "plm.changereq.submit", P_CR_DECIDE = "plm.changereq.decide", P_CR_CONVERT = "plm.changereq.convert", P_BL_THAW = "plm.baseline.thaw", P_VF_ACTIVATE = "plm.varfamily.activate";

    @Override
    public List<DocType> docTypes() {
        DocType bom = DocType.of(MODULE, BOM, "Bill of material").prefix("BM").statuses("DRAFT", "RELEASED", "OBSOLETE").editable("DRAFT").plant("plant").currency(null).date("validFrom")
                .field(new Field("material", "Product (material)", Type.MATERIAL, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("version", "Version", Type.TEXT, true))
                .field(new Field("validFrom", "Valid from", Type.DATE, true)).field(new Field("baseQty", "Base quantity the components are for", Type.QTY, true)).field(new Field("uom", "Unit of the product", Type.UOM, true))
                .field(new Field("note", "Note", Type.TEXT, false)).company(null)
                .field(Field.enumOf("bomType", "Kind (blank = manufacturing BOM as before; EBOM is engineering only and is not used by planning)", false, "EBOM", "MBOM")).field(Field.doc("transformation", "EBOM-to-MBOM transformation this BOM was created from", false, MBOMXFORM))
                .field(new Field("family", "Product family", Type.TEXT, false))
                .line(new Field("component", "Component (material)", Type.MATERIAL, true)).line(new Field("qty", "Quantity", Type.QTY, true)).line(new Field("uom", "Unit", Type.UOM, true))
                .line(new Field("scrapBp", "Scrap (basis points of the quantity)", Type.NUMBER, false))
                .transition(new Transition("release", "Release this version", List.of("DRAFT"), "RELEASED", P_BOM_RELEASE, false, List.of(Field.doc("change", "Approved change record (when the configuration requires one)", false, CHANGE))))
                .build();
        DocType rt = DocType.of(MODULE, ROUTING, "Routing").prefix("RT").statuses("DRAFT", "RELEASED", "OBSOLETE").editable("DRAFT").plant("plant").currency(null).date("validFrom").company(null)
                .field(new Field("material", "Product (material)", Type.MATERIAL, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("version", "Version", Type.TEXT, true))
                .field(new Field("validFrom", "Valid from", Type.DATE, true)).field(new Field("note", "Note", Type.TEXT, false))
                .line(new Field("operation", "Operation number (10, 20, ...)", Type.NUMBER, true)).line(Field.ref("workCentre", "Work centre", true, WORK_CENTRE)).line(new Field("description", "Description", Type.TEXT, true))
                .line(new Field("setupMinutes", "Setup minutes per order", Type.QTY, false)).line(new Field("runMinutes", "Run minutes per unit", Type.QTY, true))
                .transition(new Transition("release", "Release this version", List.of("DRAFT"), "RELEASED", P_RT_RELEASE)).build();
        DocType ch = DocType.of(MODULE, CHANGE, "Engineering change").prefix("EC").statuses("DRAFT", "SUBMITTED", "APPROVED", "IMPLEMENTED", "REJECTED", "CANCELLED").editable("DRAFT").plant("plant").currency(null).date(null).company(null)
                .field(new Field("title", "Title", Type.TEXT, true)).field(new Field("material", "Product (material)", Type.MATERIAL, true)).field(new Field("plant", "Plant", Type.PLANT, true))
                .field(new Field("reason", "Reason for the change", Type.TEXTAREA, true)).field(Field.doc("targetBom", "New BOM version (draft)", false, BOM)).field(Field.doc("targetRouting", "New routing version (draft)", false, ROUTING))
                .field(Field.doc("request", "Engineering change request this change answers", false, CHANGEREQ))
                .field(Field.enumOf("effectivityType", "Effectivity (blank = by date: every unit from the valid-from date)", false, "DATE", "SERIAL", "LOT"))
                .field(new Field("effectiveFrom", "Effective from serial number (serial effectivity)", Type.TEXT, false)).field(new Field("effectiveTo", "Effective up to serial number (blank = open end)", Type.TEXT, false))
                .field(new Field("effectiveLots", "Effective for these lots or batches, comma separated (lot effectivity)", Type.TEXT, false))
                .transition(new Transition("submit", "Submit for approval", List.of("DRAFT"), "SUBMITTED", P_CH_SUBMIT))
                .transition(new Transition("approve", "Approve", List.of("SUBMITTED"), "APPROVED", P_CH_APPROVE, true))
                .transition(new Transition("reject", "Reject", List.of("SUBMITTED"), "REJECTED", P_CH_APPROVE, false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("implement", "Mark implemented", List.of("APPROVED"), "IMPLEMENTED", P_CH_IMPL))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "SUBMITTED"), "CANCELLED", P_CH_SUBMIT)).build();
        DocType cr = DocType.of(MODULE, CHANGEREQ, "Engineering change request").prefix("ER").statuses("DRAFT", "SUBMITTED", "ACCEPTED", "REJECTED", "CONVERTED", "CANCELLED").editable("DRAFT").plant("plant").currency(null).date(null).company(null).optionalLines()
                .field(new Field("title", "Title", Type.TEXT, true)).field(new Field("material", "Product (material)", Type.MATERIAL, true)).field(new Field("plant", "Plant", Type.PLANT, true))
                .field(new Field("reason", "Problem or reason", Type.TEXTAREA, true)).field(Field.enumOf("priority", "Priority", false, "LOW", "MEDIUM", "HIGH", "URGENT")).field(new Field("requestedBy", "Requested by", Type.TEXT, false))
                .field(Field.doc("change", "Engineering change created from this request", false, CHANGE))
                .transition(new Transition("submit", "Submit for review", List.of("DRAFT"), "SUBMITTED", P_CR_SUBMIT))
                .transition(new Transition("accept", "Accept", List.of("SUBMITTED"), "ACCEPTED", P_CR_DECIDE))
                .transition(new Transition("reject", "Reject", List.of("SUBMITTED"), "REJECTED", P_CR_DECIDE, false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("convert", "Convert to engineering change", List.of("ACCEPTED"), "CONVERTED", P_CR_CONVERT, false, List.of(Field.doc("change", "Engineering change", true, CHANGE))))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "SUBMITTED"), "CANCELLED", P_CR_SUBMIT)).build();
        DocType bl = DocType.of(MODULE, BASELINE, "Design baseline (design freeze)").prefix("BL").statuses("FROZEN", "SUPERSEDED", "THAWED").initial("FROZEN").editable().plant("plant").currency(null).date(null).company(null).optionalLines()
                .field(new Field("title", "Title", Type.TEXT, true)).field(new Field("material", "Product (material)", Type.MATERIAL, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("note", "Note", Type.TEXT, false))
                .transition(new Transition("thaw", "Lift the freeze", List.of("FROZEN"), "THAWED", P_BL_THAW, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        DocType vf = DocType.of(MODULE, VARFAMILY, "Product family configuration").prefix("VF").statuses("DRAFT", "ACTIVE", "RETIRED").editable("DRAFT").plant("plant").currency(null).date(null).company(null)
                .field(new Field("title", "Title", Type.TEXT, true)).field(new Field("baseMaterial", "Base product (its released BOM is the starting point)", Type.MATERIAL, true)).field(new Field("plant", "Plant", Type.PLANT, true))
                .line(new Field("characteristic", "Characteristic (e.g. Voltage)", Type.TEXT, true)).line(new Field("value", "Option (e.g. 230 V)", Type.TEXT, true))
                .line(Field.enumOf("action", "Effect on the BOM", true, "NONE", "ADD", "REPLACE", "REMOVE", "EXCLUDE")).line(new Field("component", "Component added or used instead", Type.MATERIAL, false))
                .line(new Field("replaces", "Base component replaced or removed", Type.MATERIAL, false)).line(new Field("qty", "Quantity (blank = that of the replaced component)", Type.QTY, false)).line(new Field("uom", "Unit", Type.UOM, false))
                .line(new Field("otherCharacteristic", "Cannot be combined with this characteristic (EXCLUDE)", Type.TEXT, false)).line(new Field("otherValue", "... having this option (EXCLUDE)", Type.TEXT, false))
                .transition(new Transition("activate", "Activate", List.of("DRAFT"), "ACTIVE", P_VF_ACTIVATE)).transition(new Transition("retire", "Retire", List.of("ACTIVE"), "RETIRED", P_VF_ACTIVATE)).build();
        List<DocType> all = new java.util.ArrayList<>(List.of(PlmW4.bom(bom), PlmW4.routing(rt), ch, cr, bl, vf, PlmW4.document(document()), mbomxform(), stdpart(), requirement(), tracelink(), asbuilt(), bomxtract(), gendesign()));
        all.addAll(PlmW4.docTypes());
        return all;
    }

    /** PLM-010 / PLM-001: controlled document or model with revisions, markups, e-signature release; files are held in the content-addressed vault. */
    private static DocType document() {
        return DocType.of(MODULE, DOCUMENT, "Controlled document").prefix("DOC").statuses("DRAFT", "RELEASED", "OBSOLETE").editable("DRAFT").company(null).currency(null).date(null).optionalLines()
                .field(new Field("title", "Title", Type.TEXT, true)).field(Field.enumOf("docClass", "Class", true, "DRAWING", "MODEL", "SPECIFICATION", "PROCEDURE", "REPORT", "OTHER"))
                .field(new Field("material", "Product or part (material)", Type.MATERIAL, false)).field(Field.doc("change", "Engineering change this document belongs to", false, CHANGE)).field(new Field("note", "Note", Type.TEXT, false))
                .transition(new Transition("add_revision", "Add revision (upload file)", List.of("DRAFT"), "DRAFT", P_DOC_REVISE, false, List.of(new Field("fileName", "File name", Type.TEXT, true), Field.enumOf("encoding", "Encoding", true, "TEXT", "BASE64"),
                        new Field("content", "File content", Type.TEXTAREA, true), new Field("note", "What changed", Type.TEXT, false))))
                .transition(new Transition("markup", "Add markup", List.of("DRAFT"), "DRAFT", P_DOC_MARKUP, false, markupParams()))
                .transition(new Transition("markup_rel", "Add markup", List.of("RELEASED"), "RELEASED", P_DOC_MARKUP, false, markupParams()))
                .transition(new Transition("resolve_markup", "Resolve markup", List.of("DRAFT"), "DRAFT", P_DOC_MARKUP, false, resolveParams()))
                .transition(new Transition("resolve_rel", "Resolve markup", List.of("RELEASED"), "RELEASED", P_DOC_MARKUP, false, resolveParams()))
                .transition(new Transition("release", "Release and sign", List.of("DRAFT"), "RELEASED", P_DOC_RELEASE, true, List.of(new Field("signerName", "Your name as it signs", Type.TEXT, true), new Field("comment", "Comment", Type.TEXT, false))))
                .transition(new Transition("revise", "Start a new revision cycle", List.of("RELEASED"), "DRAFT", P_DOC_REVISE, false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("obsolete", "Make obsolete", List.of("RELEASED"), "OBSOLETE", P_DOC_RELEASE, false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .build();
    }

    /** PLM-002: EBOM to MBOM transformation with ordered review gates. */
    private static DocType mbomxform() {
        return DocType.of(MODULE, MBOMXFORM, "EBOM to MBOM transformation").prefix("MX").statuses("DRAFT", "IN_REVIEW", "PUBLISHED", "CANCELLED").editable("DRAFT").plant("targetPlant").company(null).currency(null).date(null).optionalLines()
                .field(Field.doc("ebom", "Engineering BOM (released)", true, BOM)).field(new Field("targetPlant", "Manufacturing plant", Type.PLANT, true)).field(new Field("mbomVersion", "Version of the manufacturing BOM", Type.TEXT, true))
                .field(new Field("validFrom", "Manufacturing BOM valid from", Type.DATE, true)).field(Field.doc("change", "Engineering change", false, CHANGE))
                .field(new Field("removalNote", "Why components of the EBOM are left out (required when any is removed)", Type.TEXT, false)).field(new Field("note", "Note", Type.TEXT, false))
                .line(new Field("component", "Component (material)", Type.MATERIAL, true)).line(new Field("qty", "Quantity", Type.QTY, true)).line(new Field("uom", "Unit", Type.UOM, true))
                .line(new Field("scrapBp", "Scrap (basis points)", Type.NUMBER, false)).line(new Field("reason", "Reason for the deviation from the EBOM", Type.TEXT, false))
                .transition(new Transition("generate", "Copy the lines from the EBOM", List.of("DRAFT"), "DRAFT", P_MX_PREPARE))
                .transition(new Transition("submit", "Submit for review", List.of("DRAFT"), "IN_REVIEW", P_MX_PREPARE))
                .transition(new Transition("approve_gate", "Approve a review gate", List.of("IN_REVIEW"), "IN_REVIEW", P_MX_REVIEW, false, List.of(new Field("gate", "Gate", Type.TEXT, true), new Field("comment", "Comment", Type.TEXT, false))))
                .transition(new Transition("reject_gate", "Reject at a review gate (back to draft)", List.of("IN_REVIEW"), "DRAFT", P_MX_REVIEW, false, List.of(new Field("gate", "Gate", Type.TEXT, true), new Field("comment", "Reason", Type.TEXT, true))))
                .transition(new Transition("publish", "Publish the manufacturing BOM", List.of("IN_REVIEW"), "PUBLISHED", P_MX_PUBLISH, false, List.of(Field.doc("mbom", "Manufacturing BOM created from this transformation", true, BOM))))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "IN_REVIEW"), "CANCELLED", P_MX_PREPARE)).build();
    }

    /** PLM-008: standard parts library. */
    private static DocType stdpart() {
        return DocType.of(MODULE, STDPART, "Standard part").prefix("SP").statuses("DRAFT", "APPROVED", "DEPRECATED", "OBSOLETE").editable("DRAFT").company(null).currency(null).date(null).optionalLines()
                .field(new Field("description", "Description", Type.TEXT, true)).field(new Field("material", "Material master record used in BOMs", Type.MATERIAL, true))
                .field(Field.enumOf("category", "Category", true, "FASTENER", "BEARING", "SEAL", "ELECTRICAL", "ELECTRONIC", "HYDRAULIC", "OTHER")).field(new Field("standard", "Standard or specification (for example ISO 4762 M6x20)", Type.TEXT, false))
                .field(new Field("families", "Product families that may use it (comma separated; blank = all)", Type.TEXT, false)).field(Field.doc("datasheet", "Data sheet (controlled document)", false, DOCUMENT)).field(new Field("note", "Note", Type.TEXT, false))
                .transition(new Transition("approve", "Approve for use", List.of("DRAFT"), "APPROVED", P_SP_APPROVE))
                .transition(new Transition("deprecate", "Deprecate", List.of("APPROVED"), "DEPRECATED", P_SP_DEPRECATE, false, List.of(new Field("reason", "Reason", Type.TEXT, true), Field.doc("replacement", "Replacement library part (approved)", false, STDPART))))
                .transition(new Transition("obsolete", "Make obsolete", List.of("DEPRECATED"), "OBSOLETE", P_SP_DEPRECATE, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
    }

    /** PLM-006: requirements, and the links that trace them to design elements and test evidence. */
    private static DocType requirement() {
        return DocType.of(MODULE, REQUIREMENT, "Requirement").prefix("RQ").statuses("DRAFT", "APPROVED", "WITHDRAWN").editable("DRAFT").company(null).currency(null).date(null).optionalLines()
                .field(new Field("title", "Title", Type.TEXT, true)).field(Field.enumOf("source", "Source", true, "CUSTOMER", "REGULATORY", "INTERNAL")).field(new Field("reference", "Reference in the customer specification or regulation", Type.TEXT, false))
                .field(new Field("text", "Requirement text", Type.TEXTAREA, true)).field(Field.enumOf("priority", "Priority", true, "MUST", "SHOULD", "COULD")).field(new Field("material", "Product (material)", Type.MATERIAL, false))
                .transition(new Transition("approve", "Approve", List.of("DRAFT"), "APPROVED", P_RQ_APPROVE))
                .transition(new Transition("withdraw", "Withdraw", List.of("DRAFT", "APPROVED"), "WITHDRAWN", P_RQ_APPROVE, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
    }

    private static DocType tracelink() {
        return DocType.of(MODULE, TRACELINK, "Traceability link").prefix("TL").statuses("ACTIVE", "REMOVED").initial("ACTIVE").editable().company(null).currency(null).date(null).optionalLines()
                .field(Field.doc("requirement", "Requirement", true, REQUIREMENT)).field(Field.enumOf("role", "Links the requirement to", true, "DESIGN", "EVIDENCE"))
                .field(Field.enumOf("module", "Module of the linked document", true, "plm", "pp", "qm", "mm", "sd", "wm")).field(new Field("docKind", "Document type (for example BOM, ROUTING, DOCUMENT, INSPLOT, PRODORDER)", Type.TEXT, true))
                .field(new Field("docNumber", "Document number", Type.TEXT, true)).field(new Field("note", "Note", Type.TEXT, false))
                .transition(new Transition("remove", "Remove the link", List.of("ACTIVE"), "REMOVED", P_TL_REMOVE, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
    }

    /** PLM-007: as-built record for a serial number or batch. */
    private static DocType asbuilt() {
        return DocType.of(MODULE, ASBUILT, "As-built record").prefix("AB").statuses("DRAFT", "SEALED", "SUPERSEDED").editable("DRAFT").plant("plant").company(null).currency(null).date("builtOn").optionalLines()
                .field(new Field("material", "Product (material)", Type.MATERIAL, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("serial", "Serial number", Type.TEXT, false)).field(new Field("batch", "Batch", Type.TEXT, false))
                .field(new Field("qty", "Quantity covered", Type.QTY, true)).field(new Field("builtOn", "Built on", Type.DATE, false)).field(new Field("productionOrder", "Production order", Type.TEXT, false))
                .field(Field.doc("bom", "As-designed BOM", false, BOM)).field(new Field("note", "Note", Type.TEXT, false))
                .line(new Field("component", "Component (material)", Type.MATERIAL, true)).line(new Field("qty", "Quantity used", Type.QTY, true)).line(new Field("uom", "Unit", Type.UOM, false))
                .line(new Field("batch", "Component batch", Type.TEXT, false)).line(new Field("serial", "Component serial number", Type.TEXT, false)).line(new Field("supplierLot", "Supplier lot", Type.TEXT, false))
                .transition(new Transition("attach", "Attach a document (inspection lot, certificate, drawing...)", List.of("DRAFT"), "DRAFT", P_AB_CAPTURE, false,
                        List.of(Field.enumOf("module", "Module", true, "plm", "pp", "qm", "mm", "sd", "wm"), new Field("kind", "Document type", Type.TEXT, true), new Field("number", "Document number", Type.TEXT, true), new Field("note", "Note", Type.TEXT, false))))
                .transition(new Transition("dispose", "Record the disposition of a deviation", List.of("DRAFT"), "DRAFT", P_AB_CAPTURE, false,
                        List.of(new Field("component", "Component", Type.MATERIAL, true), Field.enumOf("disposition", "Disposition", true, "ACCEPT_AS_IS", "REWORKED", "CONCESSION", "SCRAPPED"), new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("seal", "Seal the record", List.of("DRAFT"), "SEALED", P_AB_SEAL))
                .transition(new Transition("supersede", "Supersede with a corrected record", List.of("SEALED"), "SUPERSEDED", P_AB_SEAL, false, List.of(Field.doc("replacement", "Corrected as-built record", true, ASBUILT), new Field("reason", "Reason", Type.TEXT, true)))).build();
    }

    /** PLM-009: BOM candidates read from a 3D model's structure, reviewed by a person before a draft EBOM is created. */
    private static DocType bomxtract() {
        return DocType.of(MODULE, BOMXTRACT, "BOM extraction (from a model)").prefix("BX").statuses("DRAFT", "CONFIRMED", "DISCARDED").editable("DRAFT").plant("plant").company(null).currency(null).date(null)
                .field(Field.doc("document", "Model document", true, DOCUMENT)).field(new Field("rev", "Revision", Type.TEXT, true)).field(new Field("material", "Product the BOM is for", Type.MATERIAL, true)).field(new Field("plant", "Plant", Type.PLANT, true))
                .field(new Field("provider", "Extraction provider", Type.TEXT, false)).field(new Field("notes", "What the reader reported", Type.TEXTAREA, false))
                .line(new Field("partNumber", "Part number from the model", Type.TEXT, true)).line(new Field("name", "Name", Type.TEXT, false)).line(new Field("parent", "Parent part", Type.TEXT, false)).line(new Field("qty", "Quantity", Type.QTY, true))
                .line(new Field("level", "Level (0 = the assembly)", Type.NUMBER, false)).line(new Field("source", "Read from", Type.TEXT, false)).line(new Field("confidenceBp", "Confidence (basis points)", Type.NUMBER, false))
                .line(new Field("material", "Material it maps to (needed to create the BOM)", Type.MATERIAL, false)).line(new Field("note", "Note", Type.TEXT, false))
                .transition(new Transition("confirm", "Record the draft BOM created from this extraction", List.of("DRAFT"), "CONFIRMED", P_BX_CONFIRM, false, List.of(Field.doc("bom", "Draft BOM", true, BOM))))
                .transition(new Transition("discard", "Discard", List.of("DRAFT"), "DISCARDED", P_BX_DISCARD)).build();
    }

    /** PLM-009: generative-design brief; the provider's concepts are proposals a person accepts or rejects. */
    private static DocType gendesign() {
        return DocType.of(MODULE, GENDESIGN, "Generative-design brief").prefix("GD").statuses("OPEN", "GENERATED", "CLOSED").initial("OPEN").editable("OPEN").company(null).currency(null).date(null).optionalLines()
                .field(new Field("title", "Title", Type.TEXT, true)).field(Field.enumOf("objective", "Objective", true, "MASS_REDUCTION", "STIFFNESS", "COST", "THERMAL")).field(new Field("material", "Product or part (material)", Type.MATERIAL, false))
                .field(Field.doc("document", "Model document the brief is about", false, DOCUMENT)).field(new Field("materialNote", "Material of the part (free text)", Type.TEXT, false)).field(new Field("designSpace", "Design space (envelope, keep-out zones)", Type.TEXTAREA, true))
                .field(new Field("loadCases", "Load cases", Type.TEXTAREA, false)).field(new Field("constraints", "Constraints (process, tolerances, standards)", Type.TEXTAREA, false)).field(new Field("massTargetPct", "Target mass reduction in percent", Type.NUMBER, false))
                .transition(new Transition("generate", "Ask the provider for concepts", List.of("OPEN"), "GENERATED", P_GD_GENERATE))
                .transition(new Transition("decide", "Accept or reject a suggestion", List.of("GENERATED"), "GENERATED", P_GD_DECIDE, false, List.of(new Field("suggestion", "Suggestion number", Type.NUMBER, true), Field.enumOf("decision", "Decision", true, "ACCEPT", "REJECT"), new Field("comment", "Comment", Type.TEXT, false))))
                .transition(new Transition("close", "Close", List.of("GENERATED"), "CLOSED", P_GD_CLOSE)).build();
    }

    private static List<Field> markupParams() {
        return List.of(new Field("rev", "Revision (blank = latest)", Type.TEXT, false), Field.enumOf("kind", "Kind", true, "REDLINE", "COMMENT"), new Field("page", "Page or sheet", Type.NUMBER, false),
                new Field("region", "Region or reference (for example 'x=120,y=80' or 'dimension D4')", Type.TEXT, false), new Field("text", "Markup text", Type.TEXTAREA, true));
    }

    private static List<Field> resolveParams() {
        return List.of(new Field("markup", "Markup number", Type.NUMBER, true), Field.enumOf("decision", "Decision", true, "ACCEPT", "REJECT"), new Field("comment", "Comment", Type.TEXT, false));
    }

    @Override
    public List<RefKind> refKinds() {
        List<RefKind> all = new java.util.ArrayList<>(baseRefKinds());
        all.addAll(PlmW4.refKinds());
        return all;
    }

    private static List<RefKind> baseRefKinds() {
        return List.of(new RefKind(MODULE, WORK_CENTRE, "Work centres (the cost centre that carries the activity cost of an operation)",
                List.of(new Field("name", "Name", Type.TEXT, true), new Field("plant", "Plant", Type.PLANT, true), new Field("costCentre", "Cost centre (organisation unit code)", Type.TEXT, true), new Field("capacityHoursPerDay", "Capacity (hours per day)", Type.NUMBER, false)), "workcentre"));
    }

    @Override
    public List<RefSeed> demoReferenceData() {
        return List.of(new RefSeed(WORK_CENTRE, "WC-ASSEMBLY", Map.of("name", "Assembly line (demo)", "plant", "1010", "costCentre", "CC-ASSEMBLY", "capacityHoursPerDay", 16L)),
                new RefSeed(WORK_CENTRE, "WC-MACHINING", Map.of("name", "Machining (demo)", "plant", "1010", "costCentre", "CC-MACHINING", "capacityHoursPerDay", 16L)));
    }
}
