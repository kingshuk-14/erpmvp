package com.alphaxine.alphavyne.plm.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Wave W4 Product Lifecycle (rows are named PLM-R01.. after their data line in docs/gap/PLM_GAPS.csv): BOM usage, alternatives, item categories, phantoms, item validity, operation assignment, multi-level explosion,
 * comparison, copy and mass replace, routing times and inspection link, work centre import, controlled document links, document classification, check-out, authorisation by document class, printouts.
 * Every behaviour is behind a switch that defaults to off (see {@link com.alphaxine.alphavyne.plm.internal.config.PlmW4Config}); the fields and documents added here are refused until their switch is on.
 */
public final class PlmW4 {
    private PlmW4() {}

    public static final String DOCLINK = "DOCLINK", DOC_CLASS = "DOC_CLASS";
    public static final String SCOPE_DOC_CLASS = "DOC_CLASS";

    public static final String CFG_BOM_EXT = "plm.w4.bom_ext_enabled", CFG_ALTERNATIVES = "plm.w4.alternatives_enabled", CFG_ROUTING_EXT = "plm.w4.routing_ext_enabled", CFG_DOCLINKS = "plm.w4.doclinks_enabled",
            CFG_DOC_CLASSES = "plm.w4.doc_classification_enabled", CFG_CHECKOUT = "plm.w4.checkout_enabled", CFG_DOC_SCOPE = "plm.w4.doc_class_scope", CFG_BOM_TOOLS = "plm.w4.bom_tools_enabled";

    public static final String P_REPORT = "plm.w4.report", P_PRINT = "plm.w4.print", P_BOM_COPY = "plm.w4.bomcopy", P_BOM_MASS = "plm.w4.bommass";
    public static final String P_LINK_REMOVE = "plm.doclink.remove";

    public static final List<String> BOM_FIELDS = List.of("usage", "alternative", "lotFromQty", "lotToQty");
    public static final List<String> BOM_LINE_FIELDS = List.of("itemCategory", "phantom", "itemValidFrom", "itemValidTo", "operation", "backflush", "itemNo", "document");
    public static final List<String> ROUTING_LINE_FIELDS = List.of("queueMinutes", "waitMinutes", "moveMinutes", "controlKey", "inspectionPlan");
    public static final List<String> DOC_CLASS_FIELDS = List.of("classCode", "characteristics");

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_REPORT, "Run the multi-level BOM explosion, BOM comparison, routing lead time and document search reports"), new PermissionDef(P_PRINT, "Print a BOM, routing, engineering change or controlled document"),
                new PermissionDef(P_BOM_COPY, "Copy a BOM into a new draft (another plant, version or alternative)"), new PermissionDef(P_BOM_MASS, "Replace a component in many BOMs at once (creates drafts)"));
    }

    /** PLM-R02, R03, R04, R05, R07, R08: BOM header and item additions (all optional). */
    public static DocType bom(DocType t) {
        return t.withField(Field.enumOf("usage", "Usage (blank = production; SALES and COSTING BOMs are not used by planning, like an EBOM)", false, "PRODUCTION", "SALES", "COSTING"))
                .withField(new Field("alternative", "Alternative number (blank = 01)", Type.TEXT, false)).withField(new Field("lotFromQty", "Alternative applies from this lot size", Type.QTY, false)).withField(new Field("lotToQty", "... up to this lot size (blank = open)", Type.QTY, false))
                .withLine(Field.enumOf("itemCategory", "Item category (blank = stock item)", false, "STOCK", "NON_STOCK", "DOCUMENT")).withLine(new Field("phantom", "Phantom assembly (its components are used in the parent's order)", Type.BOOL, false))
                .withLine(new Field("itemValidFrom", "Item valid from", Type.DATE, false)).withLine(new Field("itemValidTo", "Item valid to", Type.DATE, false)).withLine(new Field("operation", "Routing operation the component is used in", Type.NUMBER, false))
                .withLine(new Field("backflush", "Back-flush (issue on confirmation)", Type.BOOL, false)).withLine(new Field("itemNo", "Item number (sequence)", Type.NUMBER, false)).withLine(Field.doc("document", "Document (item category DOCUMENT)", false, PlmDocTypes.DOCUMENT));
    }

    /** PLM-R15, R17: routing times and the inspection plan link. */
    public static DocType routing(DocType t) {
        return t.withLine(new Field("queueMinutes", "Queue minutes before the operation", Type.QTY, false)).withLine(new Field("waitMinutes", "Wait minutes after the operation", Type.QTY, false)).withLine(new Field("moveMinutes", "Move minutes to the next operation", Type.QTY, false))
                .withLine(Field.enumOf("controlKey", "Control key", false, "INTERNAL", "EXTERNAL", "MILESTONE")).withLine(new Field("inspectionPlan", "Inspection plan (Quality) that applies to the operation", Type.TEXT, false));
    }

    /** PLM-R28, R29: classification and check-out of controlled documents. */
    public static DocType document(DocType t) {
        return t.withField(Field.ref("classCode", "Classification class (for the characteristics below)", false, DOC_CLASS)).withField(new Field("characteristics", "Characteristics, one NAME=value per line (checked against the class)", Type.TEXTAREA, false))
                .withTransition(new Transition("checkout", "Check out (lock for editing)", List.of("DRAFT"), "DRAFT", PlmDocTypes.P_DOC_REVISE))
                .withTransition(new Transition("checkin", "Check in (release the lock)", List.of("DRAFT"), "DRAFT", PlmDocTypes.P_DOC_REVISE, false, List.of(new Field("override", "Release a lock held by somebody else", Type.BOOL, false), new Field("note", "Note", Type.TEXT, false))));
    }

    /** PLM-R27: a link between a controlled document and the object it belongs to. */
    public static DocType docLink() {
        return DocType.of(PlmDocTypes.MODULE, DOCLINK, "Document link").prefix("DL").statuses("ACTIVE", "REMOVED").initial("ACTIVE").editable().company(null).currency(null).date(null).optionalLines()
                .field(Field.doc("document", "Controlled document", true, PlmDocTypes.DOCUMENT))
                .field(Field.enumOf("objectType", "Linked object", true, "MATERIAL", "BOM", "ROUTING", "CHANGE", "EQUIPMENT", "PROJECT", "INSPECTION_PLAN", "OTHER")).field(new Field("objectKey", "Object number", Type.TEXT, true)).field(new Field("note", "Note", Type.TEXT, false))
                .transition(new Transition("remove", "Remove the link", List.of("ACTIVE"), "REMOVED", P_LINK_REMOVE, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
    }

    public static List<DocType> docTypes() { return List.of(docLink()); }

    public static List<RefKind> refKinds() {
        return List.of(new RefKind(PlmDocTypes.MODULE, DOC_CLASS, "Document classes and their characteristics", List.of(new Field("name", "Name", Type.TEXT, true),
                new Field("characteristics", "Characteristics, one NAME:NUMBER, NAME:TEXT or NAME:LIST(a|b) per line", Type.TEXTAREA, false)), "docclass"));
    }
}
