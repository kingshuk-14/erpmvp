package com.alphaxine.alphavyne.mm.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import org.springframework.stereotype.Component;

/** Materials management documents (MM-002, 005, 006, 014): purchase requisition, purchase order, goods receipt, invoice verification, material movements, material valuation setup. */
@Component
public class MmDocTypes implements DocTypeProvider {
    public static final String MODULE = "mm";
    public static final String MATPLANT = "MATPLANT", PR = "PR", PO = "PO", GR = "GR", IV = "IV", MOVE = "MOVE", VALUATION_CLASS = "VALUATION_CLASS", RESV = "RESV", STO = "STO";
    public static final String[] PRICE_CONTROL = {"MOVING_AVERAGE", "STANDARD", "FIFO"};
    public static final String[] TRACKING = {"NONE", "BATCH", "SERIAL"};
    public static final String[] LINE_KINDS = {"GOODS", "SERVICE"};
    public static final String[] COST_OBJECTS = {"COST_CENTER", "PROJECT", "PRODUCTION_ORDER", "MAINTENANCE_ORDER"};
    public static final String[] MOVEMENTS = {"ISSUE_COST_OBJECT", "STOCK_ADJUSTMENT", "TRANSFER_SLOC", "INITIAL_STOCK"};
    public static final String P_PR_APPROVE = "mm.pr.approve", P_PR_CANCEL = "mm.pr.cancel", P_PO_RELEASE = "mm.po.release", P_PO_CANCEL = "mm.po.cancel", P_GR_POST = "mm.gr.post",
            P_GR_REVERSE = "mm.gr.reverse", P_IV_POST = "mm.iv.post", P_IV_RELEASE = "mm.iv.release", P_IV_CANCEL = "mm.iv.cancel", P_MOVE_POST = "mm.move.post", P_STO_SHIP = "mm.sto.ship", P_STO_RECEIVE = "mm.sto.receive", P_RESV_CANCEL = "mm.resv.cancel";

    @Override
    public List<DocType> docTypes() {
        DocType mp = DocType.of(MODULE, MATPLANT, "Material valuation setup").prefix("MV").statuses("ACTIVE").initial("ACTIVE").editable("ACTIVE").plant("plant").date(null).currency("currency")
                .field(new Field("material", "Material", Type.MATERIAL, true)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("plant", "Plant", Type.PLANT, true))
                .field(new Field("currency", "Valuation currency (the company currency)", Type.CURRENCY, true)).field(Field.ref("valuationClass", "Valuation class (drives account determination)", true, VALUATION_CLASS))
                .field(Field.enumOf("priceControl", "Price control (blank = the configured default)", false, PRICE_CONTROL)).field(new Field("standardPrice", "Standard price per base unit", Type.MONEY, false))
                .field(Field.enumOf("tracking", "Traceability (blank = none)", false, TRACKING)).field(new Field("shelfLifeDays", "Shelf life in days (batch: default expiry from the receipt date)", Type.NUMBER, false))
                .field(new Field("reorderPoint", "Reorder point (plant quantity incl. open orders minus reservations)", Type.QTY, false)).field(new Field("reorderQty", "Reorder quantity", Type.QTY, false)).build();
        for (Field f : MmW2.matplantFields()) mp = mp.withField(f);
        DocType pr = DocType.of(MODULE, PR, "Purchase requisition").prefix("PRQ").statuses("DRAFT", "APPROVED", "CONVERTED", "CANCELLED").editable("DRAFT").plant("plant")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("docDate", "Date", Type.DATE, true))
                .field(new Field("currency", "Currency", Type.CURRENCY, true)).field(Field.ref("purchasingGroup", "Purchasing group (wave B2)", false, MmB2Types.PURCH_GROUP)).field(new Field("requester", "Requester", Type.TEXT, false)).field(new Field("note", "Note", Type.TEXT, false))
                .line(new Field("material", "Material", Type.MATERIAL, true)).line(new Field("qty", "Quantity", Type.QTY, true)).line(new Field("uom", "Unit", Type.UOM, true))
                .line(new Field("estimatedPrice", "Estimated unit price", Type.MONEY, false)).line(new Field("requiredDate", "Needed by", Type.DATE, false))
                .transition(new Transition("approve", "Approve", List.of("DRAFT"), "APPROVED", P_PR_APPROVE, true))
                .transition(new Transition("convert", "Mark converted", List.of("APPROVED"), "CONVERTED", "mm.po.create", false, List.of(Field.doc("po", "Purchase order", true, PO))))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "APPROVED"), "CANCELLED", P_PR_CANCEL)).build();
        DocType po = DocType.of(MODULE, PO, "Purchase order").prefix("PO").statuses("DRAFT", "RELEASED", "PARTIALLY_RECEIVED", "RECEIVED", "CLOSED", "CANCELLED").editable("DRAFT").plant("plant")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("vendor", "Vendor", Type.PARTNER, true))
                .field(new Field("docDate", "Order date", Type.DATE, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                .field(new Field("paymentTerms", "Payment terms (text)", Type.TEXT, false)).field(Field.ref("purchasingGroup", "Purchasing group (wave B2)", false, MmB2Types.PURCH_GROUP))
                .field(new Field("incoterm", "Incoterm (wave B2)", Type.TEXT, false)).field(new Field("incotermPlace", "Named place of the incoterm", Type.TEXT, false)).field(new Field("shipTo", "Delivery / ordering address", Type.TEXT, false))
                .field(Field.ref("vendorContact", "Vendor contact", false, MmB2Types.VENDOR_CONTACT)).field(new Field("headerText", "Header text", Type.TEXTAREA, false)).field(new Field("termsText", "Terms and conditions text (defaults from the vendor terms when mm.b2.po_texts is on)", Type.TEXTAREA, false))
                .field(Field.doc("requisition", "Purchase requisition", false, PR)).field(new Field("note", "Note", Type.TEXT, false))
                .line(new Field("material", "Material", Type.MATERIAL, true)).line(new Field("qty", "Quantity", Type.QTY, true)).line(new Field("uom", "Unit", Type.UOM, true))
                .line(new Field("unitPrice", "Unit price", Type.MONEY, true)).line(new Field("deliveryDate", "Delivery date", Type.DATE, false)).line(new Field("contract", "Contract (sourcing)", Type.TEXT, false)).line(new Field("priceOverrideReason", "Reason for a price that differs from the purchasing price condition (needs mm.po.price_override)", Type.TEXT, false))
                .line(new Field("hsnSac", "HSN / SAC code of the line (printed on the purchase order PDF)", Type.TEXT, false)).line(new Field("lineText", "Line text (wave B2)", Type.TEXT, false))
                .line(new Field("grBasedIv", "Goods-receipt-based invoice verification: tick (default) = invoice only what was received; untick = 2-way match against the ordered quantity (services, licences; needs mm.iv.two_way_enabled)", Type.BOOL, false))
                .line(new Field("taxAmount", "Tax on the line as entered (printed on the purchase order PDF; not calculated and not posted)", Type.MONEY, false))
                .line(Field.enumOf("lineKind", "Line kind (blank = GOODS; SERVICE needs a cost object and configuration mm.service_accrual_enabled)", false, LINE_KINDS)).line(new Field("serviceType", "Service type (account determination key, SERVICE lines)", Type.TEXT, false))
                .line(Field.enumOf("costObjectType", "Cost object type (SERVICE lines)", false, COST_OBJECTS)).line(new Field("costObject", "Cost object: cost centre, project or order (SERVICE lines)", Type.TEXT, false)).line(new Field("wbs", "WBS element (project cost object)", Type.TEXT, false))
                .partner("vendor", "VENDOR")
                .transition(new Transition("release", "Release", List.of("DRAFT"), "RELEASED", P_PO_RELEASE, true))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "RELEASED"), "CANCELLED", P_PO_CANCEL)).build();
        DocType gr = DocType.of(MODULE, GR, "Goods receipt").prefix("GRN").statuses("DRAFT", "POSTED", "REVERSED").editable("DRAFT").plant("plant")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("storageLocation", "Storage location (required unless every line is a service)", Type.TEXT, false))
                .field(Field.doc("po", "Purchase order", true, PO)).field(new Field("docDate", "Posting date", Type.DATE, true)).field(new Field("deliveryNote", "Delivery note", Type.TEXT, false))
                .line(new Field("poLine", "PO line number", Type.NUMBER, true)).line(new Field("qty", "Quantity received", Type.QTY, true))
                .line(new Field("deliveryCompleted", "Delivery completed: no more is expected on this order line (wave B2)", Type.BOOL, false))
                .line(new Field("batch", "Batch (batch-managed materials)", Type.TEXT, false)).line(new Field("expiryDate", "Batch expiry (blank = receipt date plus shelf life)", Type.DATE, false))
                .line(new Field("serials", "Serial numbers, comma separated (serial-managed materials)", Type.TEXT, false))
                .transition(new Transition("post", "Post", List.of("DRAFT"), "POSTED", P_GR_POST))
                .transition(new Transition("reverse", "Reverse", List.of("POSTED"), "REVERSED", P_GR_REVERSE, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        DocType iv = DocType.of(MODULE, IV, "Vendor invoice (verification)").prefix("INV").statuses("DRAFT", "BLOCKED", "POSTED", "REJECTED", "CANCELLED").editable("DRAFT")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.doc("po", "Purchase order", true, PO)).field(new Field("vendor", "Vendor", Type.PARTNER, true))
                .field(new Field("invoiceNumber", "Vendor's invoice number", Type.TEXT, true)).field(new Field("invoiceDate", "Invoice date", Type.DATE, true)).field(new Field("docDate", "Posting date", Type.DATE, true))
                .field(new Field("currency", "Currency", Type.CURRENCY, true)).field(new Field("grossAmount", "Invoice total as printed (gross, incl. tax)", Type.MONEY, true))
                .field(new Field("reverseCharge", "Tax is payable by us on reverse charge (GST determination only; the invoice total is then the net, the tax is not on the vendor's invoice)", Type.BOOL, false))
                .line(new Field("hsn", "HSN / SAC code of the line (GST determination; blank = from the item mapping)", Type.TEXT, false)).line(new Field("poLine", "PO line number", Type.NUMBER, true)).line(new Field("qty", "Quantity invoiced", Type.QTY, true)).line(new Field("unitPrice", "Invoiced unit price", Type.MONEY, true))
                .line(new Field("taxCode", "Tax code (only when the tax engine is switched on: the tax is then calculated from the configured rules)", Type.TEXT, false))
                .line(new Field("taxAmount", "Tax amount on the line (as printed; replaced by the calculation when a tax code is given)", Type.MONEY, false))
                .amount("grossAmount").partner("vendor", "VENDOR")
                .transition(new Transition("post", "Post", List.of("DRAFT"), "POSTED", P_IV_POST))
                .transition(new Transition("park", "Block for review", List.of("DRAFT"), "BLOCKED", P_IV_POST))
                .transition(new Transition("release", "Release blocked invoice", List.of("BLOCKED"), "POSTED", P_IV_RELEASE, true))
                .transition(new Transition("reject", "Reject", List.of("BLOCKED"), "REJECTED", P_IV_RELEASE, false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("cancel", "Cancel (reverse)", List.of("POSTED"), "CANCELLED", P_IV_CANCEL, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        DocType mv = DocType.of(MODULE, MOVE, "Material movement").prefix("MM").statuses("DRAFT", "POSTED").editable("DRAFT").plant("plant")
                .field(Field.enumOf("movementType", "Movement", true, MOVEMENTS)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("plant", "Plant", Type.PLANT, true))
                .field(new Field("storageLocation", "Storage location (from)", Type.TEXT, true)).field(new Field("toStorageLocation", "To storage location (transfer)", Type.TEXT, false))
                .field(new Field("docDate", "Posting date", Type.DATE, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                .field(new Field("costObject", "Cost object (cost centre, project...) for an issue", Type.TEXT, false)).field(Field.enumOf("costObjectType", "Cost object type (a COST_CENTER issue is booked as an actual in Controlling; blank = from the reservation)", false, COST_OBJECTS)).field(new Field("wbs", "WBS element (project issues)", Type.TEXT, false)).field(new Field("reason", "Reason", Type.TEXT, false))
                .field(Field.doc("reservation", "Reservation the issue is made against", false, RESV))
                .line(new Field("material", "Material", Type.MATERIAL, true)).line(new Field("qty", "Quantity (counted quantity for an adjustment)", Type.QTY, true))
                .line(new Field("unitPrice", "Unit value (initial stock, or a gain when there is no stock)", Type.MONEY, false))
                .line(new Field("batch", "Batch (blank on an issue = earliest expiry first)", Type.TEXT, false)).line(new Field("expiryDate", "Batch expiry (initial stock)", Type.DATE, false))
                .line(new Field("serials", "Serial numbers, comma separated (blank on an issue = oldest first)", Type.TEXT, false))
                .transition(new Transition("post", "Post", List.of("DRAFT"), "POSTED", P_MOVE_POST)).build();
        DocType sto = DocType.of(MODULE, STO, "Stock transfer order").prefix("STO").statuses("DRAFT", "SHIPPED", "RECEIVED", "CANCELLED").editable("DRAFT").plant("fromPlant")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("fromPlant", "Shipping plant", Type.PLANT, true)).field(new Field("fromStorageLocation", "Shipping storage location", Type.TEXT, true))
                .field(new Field("toPlant", "Receiving plant", Type.PLANT, true)).field(new Field("toStorageLocation", "Receiving storage location", Type.TEXT, true)).field(new Field("docDate", "Date", Type.DATE, true))
                .field(new Field("reason", "Reason", Type.TEXT, false))
                .line(new Field("material", "Material", Type.MATERIAL, true)).line(new Field("qty", "Quantity", Type.QTY, true))
                .line(new Field("batch", "Batch (blank = earliest expiry first)", Type.TEXT, false)).line(new Field("serials", "Serial numbers, comma separated (blank = oldest first)", Type.TEXT, false))
                .transition(new Transition("ship", "Ship (goods go in transit)", List.of("DRAFT"), "SHIPPED", P_STO_SHIP))
                .transition(new Transition("receive", "Receive at the target", List.of("SHIPPED"), "RECEIVED", P_STO_RECEIVE))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", P_STO_SHIP)).build();
        DocType rs = DocType.of(MODULE, RESV, "Material reservation").prefix("RSV").statuses("OPEN", "PARTIALLY_ISSUED", "ISSUED", "CLOSED", "CANCELLED").initial("OPEN").editable("OPEN").plant("plant").date("requiredDate")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("storageLocation", "Storage location (optional)", Type.TEXT, false))
                .field(Field.enumOf("costObjectType", "Cost object type", true, COST_OBJECTS)).field(new Field("costObject", "Cost object (cost centre, project, order)", Type.TEXT, true)).field(new Field("wbs", "WBS element (project reservations)", Type.TEXT, false))
                .field(new Field("requiredDate", "Required date", Type.DATE, true)).field(new Field("note", "Note", Type.TEXT, false)).currency(null)
                .line(new Field("material", "Material", Type.MATERIAL, true)).line(new Field("qty", "Reserved quantity", Type.QTY, true))
                .transition(new Transition("close", "Close (release the open quantity)", List.of("PARTIALLY_ISSUED"), "CLOSED", P_RESV_CANCEL))
                .transition(new Transition("cancel", "Cancel", List.of("OPEN", "PARTIALLY_ISSUED"), "CANCELLED", P_RESV_CANCEL, false, List.of(new Field("reason", "Reason", Type.TEXT, false)))).build();
        for (Field f : MmW1.prLineFields()) pr = pr.withLine(f);
        po = po.withLine(MmW1.poLineInternalOrder());
        for (Field f : MmW2.poLineFields()) po = po.withLine(f);
        for (Field f : MmW1.poHeaderFields()) po = po.withField(f);
        po = po.withField(MmW3.poOutlineField());
        List<DocType> all = new java.util.ArrayList<>(List.of(mp, pr, po, gr, iv, mv, rs, sto));
        all.addAll(MmScheduleTypes.docTypes());
        all.addAll(MmA1Types.docTypes());
        all.addAll(MmB2Types.docTypes());
        all.addAll(MmW2.docTypes());
        all.addAll(MmW3.docTypes());
        for (int i = 0; i < all.size(); i++) {   // W4: the ERS source on vendor invoices (MM-081), the service on service entry sheet lines (MM-050)
            if (IV.equals(all.get(i).kind())) all.set(i, all.get(i).withField(MmW4.ivErsField()));
            else if (MmB2Types.SES.equals(all.get(i).kind())) all.set(i, all.get(i).withLine(MmW4.sesServiceField()));
        }
        return all;
    }

    @Override
    public List<RefKind> refKinds() {
        List<RefKind> all = new java.util.ArrayList<>(MmA1Types.refKinds());
        all.addAll(MmB2Types.refKinds());
        all.addAll(MmW1.refKinds());
        all.addAll(MmW3.refKinds());
        all.addAll(MmW4.refKinds());
        all.addAll(coreRefKinds());
        return all;
    }

    private List<RefKind> coreRefKinds() {
        return List.of(new RefKind(MODULE, VALUATION_CLASS, "Valuation classes (the material group of account determination)",
                List.of(new Field("name", "Name", Type.TEXT, true), new Field("description", "Description", Type.TEXT, false)), "valuationclass"));
    }

    @Override
    public List<RefSeed> demoReferenceData() {
        return List.of(new RefSeed(VALUATION_CLASS, "RM", java.util.Map.of("name", "Raw materials (demo)")), new RefSeed(VALUATION_CLASS, "FG", java.util.Map.of("name", "Finished goods (demo)")));
    }
}
