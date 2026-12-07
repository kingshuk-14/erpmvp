package com.alphaxine.alphavyne.mm.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import org.springframework.stereotype.Component;

/** Material classification (MM-001) and e-catalogue / punch-out (MM-010): classes and characteristics are configuration; classifications, catalogues and punch-out sessions are documents. */
@Component
public class MmMaterialsDocTypes implements DocTypeProvider {
    public static final String MODULE = "mm";
    public static final String MATCLASSIFY = "MATCLASSIFY", CATALOG = "CATALOG", PUNCHOUT = "PUNCHOUT", SUBCON = "SUBCON", IMPSHIP = "IMPSHIP", LANDEDCOST = "LANDEDCOST", TRADE_CHECK = "TRADE_CHECK", TRADE_DOC = "TRADE_DOC", EXTRISK = "EXTRISK", MATCLASS = "MATCLASS", MATCHAR = "MATCHAR", PUNCHOUT_VENDOR = "PUNCHOUT_VENDOR";
    public static final String[] KINDS_OF_ITEM = {"RAW_MATERIAL", "COMPONENT", "FINISHED", "MRO", "SERVICE", "OTHER"};
    public static final String[] DATA_TYPES = {"TEXT", "NUMBER", "LIST"};
    public static final String P_CATALOG_ACTIVATE = "mm.catalog.activate", P_PUNCHOUT_RETURN = "mm.punchout.return", P_CLASS_READ = "mm.matclassify.read", P_CART = "mm.pr.create", P_VENDOR_READ = "mm.vendoreval.read", P_VENDOR_SOURCE = "mm.vendoreval.source", P_TRADE_CLEAR = "mm.impship.clear", P_TRADE_DOC = "mm.impship.document", P_LANDED_POST = "mm.landedcost.post", P_FORECAST = "mm.forecast.read", P_SUPRISK = "mm.supplierrisk.read", P_SUBCON_RELEASE = "mm.subcon.release", P_SUBCON_ISSUE = "mm.subcon.issue", P_SUBCON_RECEIVE = "mm.subcon.receive", P_SUBCON_CLOSE = "mm.subcon.close";

    @Override
    public List<DocType> docTypes() {
        DocType cls = DocType.of(MODULE, MATCLASSIFY, "Material classification").prefix("MCL").statuses("ACTIVE").initial("ACTIVE").editable("ACTIVE").plant(null).company(null).date(null).currency(null).optionalLines()
                .field(new Field("material", "Material", Type.MATERIAL, true)).field(Field.ref("class", "Class (any classification scheme; see Admin Console, Material classes)", true, MATCLASS)).field(new Field("note", "Note", Type.TEXT, false))
                .line(new Field("characteristic", "Characteristic (code)", Type.TEXT, true)).line(new Field("value", "Value", Type.TEXT, true)).build();
        DocType cat = DocType.of(MODULE, CATALOG, "E-catalogue").prefix("CAT").statuses("DRAFT", "ACTIVE", "RETIRED").editable("DRAFT").plant(null).company(null).date("validFrom").currency("currency").partner("vendor", "VENDOR")
                .field(new Field("vendor", "Vendor", Type.PARTNER, true)).field(new Field("name", "Catalogue name", Type.TEXT, true)).field(new Field("currency", "Currency of the prices", Type.CURRENCY, true))
                .field(new Field("validFrom", "Valid from", Type.DATE, true)).field(new Field("validTo", "Valid to (blank = open ended)", Type.DATE, false)).field(new Field("source", "Source (IMPORT or MANUAL)", Type.TEXT, false))
                .line(new Field("sku", "Vendor article number", Type.TEXT, true)).line(new Field("description", "Description", Type.TEXT, true)).line(new Field("uom", "Unit", Type.UOM, true))
                .line(new Field("unitPrice", "Unit price (minor units)", Type.MONEY, true)).line(new Field("material", "Material (needed to order the item)", Type.MATERIAL, false))
                .line(new Field("leadTimeDays", "Lead time in days", Type.NUMBER, false)).line(new Field("classCode", "Class", Type.TEXT, false))
                .transition(new Transition("activate", "Activate", List.of("DRAFT"), "ACTIVE", P_CATALOG_ACTIVATE))
                .transition(new Transition("retire", "Retire", List.of("ACTIVE"), "RETIRED", P_CATALOG_ACTIVATE)).build();
        DocType po = DocType.of(MODULE, PUNCHOUT, "Punch-out session").prefix("PUN").statuses("STARTED", "RETURNED", "CANCELLED").initial("STARTED").editable().plant("plant").date(null).currency(null).partner("vendor", "VENDOR").optionalLines()
                .field(new Field("vendor", "Vendor", Type.PARTNER, true)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("plant", "Plant", Type.PLANT, true))
                .field(Field.ref("setup", "Punch-out setup (Admin Console)", true, PUNCHOUT_VENDOR)).field(Field.doc("requisition", "Purchase requisition created from the cart", false, MmDocTypes.PR))
                .transition(new Transition("return", "Cart returned", List.of("STARTED"), "RETURNED", P_PUNCHOUT_RETURN, false, List.of(new Field("payload", "Returned cart", Type.TEXTAREA, true), Field.doc("requisition", "Purchase requisition", false, MmDocTypes.PR))))
                .transition(new Transition("cancel", "Cancel", List.of("STARTED"), "CANCELLED", P_PUNCHOUT_RETURN)).build();
        DocType sub = DocType.of(MODULE, SUBCON, "Subcontracting order").prefix("SCO").statuses("DRAFT", "RELEASED", "PARTIALLY_RECEIVED", "RECEIVED", "CLOSED", "CANCELLED").editable("DRAFT").plant("plant").date("docDate").currency("currency").partner("vendor", "VENDOR")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("vendor", "Job-worker (vendor)", Type.PARTNER, true))
                .field(new Field("docDate", "Order date", Type.DATE, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                .field(new Field("material", "Finished sub-assembly", Type.MATERIAL, true)).field(new Field("qty", "Quantity ordered", Type.QTY, true)).field(new Field("uom", "Unit", Type.UOM, true))
                .field(new Field("servicePrice", "Service charge per unit (minor units)", Type.MONEY, true)).field(new Field("deliveryDate", "Delivery date", Type.DATE, false)).field(Field.doc("po", "Purchase order carrying the service charge", false, MmDocTypes.PO))
                .field(new Field("note", "Note", Type.TEXT, false))
                .line(new Field("material", "Component provided to the job-worker", Type.MATERIAL, true)).line(new Field("qtyPerUnit", "Quantity per unit of the sub-assembly", Type.QTY, true))
                .transition(new Transition("release", "Release (creates the service purchase order)", List.of("DRAFT"), "RELEASED", P_SUBCON_RELEASE, false, List.of(Field.doc("po", "Purchase order", true, MmDocTypes.PO))))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", P_SUBCON_RELEASE)).build();
        DocType ship = DocType.of(MODULE, IMPSHIP, "Import / export shipment file").prefix("TRD").statuses("OPEN", "CLEARED", "CANCELLED").initial("OPEN").editable("OPEN").plant(null).date("docDate").currency("currency").partner("vendor", "VENDOR")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.enumOf("direction", "Direction", true, "IMPORT", "EXPORT")).field(new Field("vendor", "Vendor (import) or customer (export)", Type.PARTNER, false))
                .field(Field.doc("po", "Purchase order (import)", false, MmDocTypes.PO)).field(new Field("docDate", "File date", Type.DATE, true)).field(new Field("currency", "Currency of the values", Type.CURRENCY, true))
                .field(new Field("reference", "Transport document (bill of lading, airway bill)", Type.TEXT, false)).field(new Field("customsReference", "Customs reference as issued by the authority (recorded, not validated)", Type.TEXT, false))
                .field(new Field("incoterm", "Incoterm", Type.TEXT, false)).field(new Field("countryOfOrigin", "Country of origin (ISO)", Type.TEXT, false)).field(new Field("note", "Note", Type.TEXT, false))
                .line(new Field("material", "Material", Type.MATERIAL, true)).line(new Field("qty", "Quantity", Type.QTY, true)).line(new Field("uom", "Unit", Type.UOM, true)).line(new Field("goodsValue", "Goods value (minor units)", Type.MONEY, true))
                .line(new Field("localContentBp", "Local content of the item in basis points (entered, from the supplier's declaration)", Type.NUMBER, false))
                .transition(new Transition("document", "Record a document", List.of("OPEN"), "OPEN", P_TRADE_DOC, false, List.of(Field.ref("type", "Document type", true, TRADE_DOC), new Field("reference", "Reference", Type.TEXT, true), new Field("date", "Date", Type.DATE, false))))
                .transition(new Transition("clear", "Mark cleared (runs the configured checks)", List.of("OPEN"), "CLEARED", P_TRADE_CLEAR))
                .transition(new Transition("cancel", "Cancel", List.of("OPEN"), "CANCELLED", P_TRADE_CLEAR)).build();
        DocType lc = DocType.of(MODULE, LANDEDCOST, "Landed cost allocation").prefix("LCA").statuses("DRAFT", "POSTED", "CANCELLED").editable("DRAFT").plant(null).company(null).date("docDate").currency("currency")
                .field(Field.doc("shipment", "Shipment file", true, IMPSHIP)).field(new Field("docDate", "Date", Type.DATE, true)).field(new Field("currency", "Currency (that of the shipment)", Type.CURRENCY, true))
                .field(Field.enumOf("basis", "Allocate over the shipment lines by", true, "VALUE", "QUANTITY")).field(new Field("note", "Note", Type.TEXT, false))
                .line(new Field("costType", "Cost type (freight, insurance, duty as assessed, handling...)", Type.TEXT, true)).line(new Field("amount", "Amount (minor units)", Type.MONEY, true)).line(new Field("vendor", "Charged by (vendor, optional)", Type.PARTNER, false))
                .line(new Field("reference", "Invoice or reference", Type.TEXT, false))
                .transition(new Transition("post", "Allocate", List.of("DRAFT"), "POSTED", P_LANDED_POST)).transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", P_LANDED_POST)).build();
        return List.of(cls, cat, po, sub, ship, lc);
    }

    @Override
    public List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, MATCLASS, "Material classes (a classification scheme is a set of classes with a common scheme code; classes can nest)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("scheme", "Scheme code (e.g. your own, UNSPSC, eCl@ss)", Type.TEXT, true), new Field("parent", "Parent class code (blank = top level)", Type.TEXT, false),
                                Field.enumOf("kindOfItem", "Kind of item", false, KINDS_OF_ITEM)), "matclass"),
                new RefKind(MODULE, MATCHAR, "Characteristics of a class (inherited by its subclasses)",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.ref("class", "Class", true, MATCLASS), Field.enumOf("dataType", "Data type", true, DATA_TYPES), new Field("unit", "Unit", Type.TEXT, false),
                                new Field("allowedValues", "Allowed values for a LIST, comma-separated", Type.TEXT, false), new Field("required", "Required on every material of the class", Type.BOOL, false)), "matchar"),
                new RefKind(MODULE, TRADE_DOC, "Trade document types (what a shipment file can hold: commercial invoice, packing list, certificate of origin...)",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("direction", "Direction (blank = both)", false, "IMPORT", "EXPORT")), "tradedoc"),
                new RefKind(MODULE, TRADE_CHECK, "Compliance checks on a shipment file, evaluated when it is marked cleared (configuration only: the product ships no customs or regulatory rule; thresholds come from the customer's compliance owner)",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("kind", "Kind", true, "REQUIRED_DOCUMENT", "MIN_LOCAL_CONTENT_BP", "MAX_SHIPMENT_VALUE", "ALLOWED_ORIGINS", "BLOCKED_ORIGINS"),
                                Field.enumOf("direction", "Applies to (blank = both)", false, "IMPORT", "EXPORT"), new Field("parameter", "Document type code, comma-separated country list or threshold, by kind", Type.TEXT, true),
                                Field.enumOf("severity", "On failure", true, "BLOCK", "WARN")), "tradecheck"),
                new RefKind(MODULE, EXTRISK, "External supplier risk signals entered by the risk team (stands in for an external feed; code = vendor number)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("score", "Risk score 0-100 (higher is riskier)", Type.NUMBER, true), new Field("source", "Source of the assessment", Type.TEXT, true), new Field("asOf", "As of", Type.DATE, false)), "extrisk"),
                new RefKind(MODULE, PUNCHOUT_VENDOR, "Punch-out setups (vendor, provider and endpoint; no credentials are stored here)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("vendor", "Vendor", Type.PARTNER, true), new Field("provider", "Provider id (blank = config mm.punchout.provider)", Type.TEXT, false),
                                new Field("endpoint", "Supplier punch-out URL", Type.TEXT, false), new Field("buyerIdentity", "Our identity at the supplier (not a secret)", Type.TEXT, false)), "punchoutsetup"));
    }

    @Override
    public List<RefSeed> demoReferenceData() {
        return List.of(new RefSeed(MATCLASS, "ITEM_MRO", java.util.Map.of("name", "MRO items (demo)", "scheme", "DEMO", "kindOfItem", "MRO")),
                new RefSeed(MATCLASS, "ITEM_SERVICE", java.util.Map.of("name", "Services (demo)", "scheme", "DEMO", "kindOfItem", "SERVICE")),
                new RefSeed(MATCHAR, "DEMO_THREAD", java.util.Map.of("name", "Thread size (demo)", "class", "ITEM_MRO", "dataType", "LIST", "allowedValues", "M6,M8,M10")),
                new RefSeed(MATCHAR, "DEMO_LENGTH_MM", java.util.Map.of("name", "Length (demo)", "class", "ITEM_MRO", "dataType", "NUMBER", "unit", "mm")));
    }
}
