package com.alphaxine.alphavyne.sd.api;

import static com.alphaxine.alphavyne.sd.api.SdDocTypes.MODULE;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Wave W3 Sales: copy control (SD-023), availability checking groups (SD-041), stock-shortage view (SD-042), packing with handling units (SD-049), batch and serial numbers on deliveries (SD-050), scheduling
 * agreements (SD-027), configuration-driven variants (SD-029), exact line values for prices per N units and graduated scales (SD-034, SD-039) and rejection of a line of a foreign-currency order (SD-020).
 * Every switch defaults to off; with all of them off a document, a price and a report behave as in wave W2.
 */
public final class SdW3 {
    private SdW3() {}

    public static final String COPY_CONTROL = "COPY_CONTROL", CHECK_GROUP = "CHECK_GROUP", PACKAGING = "PACKAGING_MATERIAL", TRACKING = "MAT_TRACKING", VARIANT_CHAR = "VARIANT_CHAR", VARIANT_RULE = "VARIANT_RULE", PACKING = "PACKING", SCHED_AGR = "SCHED_AGREEMENT";
    public static final String[] SOURCE_KINDS = {"QUOTATION", "ORDER", "SCHED_AGREEMENT"}, TARGET_KINDS = {"QUOTATION", "ORDER"}, SCOPES = {"NONE", "STOCK", "STOCK_SUPPLY", "FULL"}, PRICE_MODES = {"COPY", "REPRICE"}, QTY_MODES = {"FULL", "OPEN"};

    public static final String CFG_COPY = "sd.copycontrol.enabled", CFG_ATP_GROUPS = "sd.atp.groups_enabled", CFG_PACKING = "sd.packing.enabled", CFG_PACKING_REQUIRED = "sd.packing.require_complete", CFG_TRACKING = "sd.tracking.enabled",
            CFG_SCHED_AGR = "sd.schedagr.enabled", CFG_VARIANTS = "sd.config.enabled", CFG_VARIANT_PRICE = "sd.config.add_surcharge", CFG_EXACT_VALUE = "sd.pricing.exact_line_value", CFG_FX_REJECT = "sd.lineblocks.allow_foreign";

    public static final String P_COPY = "sd.copy.create", P_SHORTAGE = "sd.shortage.report", P_PACKING_LIST = "sd.packing.report", P_CONFIGURE = "sd.variant.configure";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_COPY, "Make a quotation or order from an earlier sales document by copy control"), new PermissionDef(P_SHORTAGE, "View the stock-shortage list: open order lines that stock does not cover, with the date supply could cover them"),
                new PermissionDef(P_PACKING_LIST, "View the packing list of a delivery (handling units, packaging, weights)"), new PermissionDef(P_CONFIGURE, "Check a variant configuration of a product and see its surcharge"));
    }

    /** Header field of quotations and orders: where the document was copied from. */
    public static List<Field> headerFields() { return List.of(new Field("copiedFrom", "Made by copy control from (set by the system: kind and number)", Type.TEXT, false)); }

    /** Line fields of quotations and orders (SD-029). */
    public static List<Field> orderLineFields() { return List.of(new Field("configuration", "Variant configuration as CHARACTERISTIC=VALUE pairs separated by semicolons (checked against the product's characteristics while sd.config.enabled is on)", Type.TEXT, false)); }

    /** Line fields of deliveries (SD-050). */
    public static List<Field> deliveryLineFields() {
        return List.of(new Field("batch", "Batch (required for a batch-managed material while sd.tracking.enabled is on)", Type.TEXT, false), new Field("serials", "Serial numbers separated by comma or space (one per unit of a serial-managed material)", Type.TEXTAREA, false));
    }

    public static List<DocType> docTypes() {
        return List.of(
                DocType.of(MODULE, PACKING, "Packing of a delivery (handling units)").prefix("PK").statuses("OPEN", "CLOSED", "CANCELLED").initial("OPEN").editable("OPEN").company("companyCode").date("docDate").currency(null)
                        .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.doc("delivery", "Delivery", true, SdDocTypes.DELIVERY)).field(new Field("docDate", "Packing date", Type.DATE, true)).field(new Field("note", "Note", Type.TEXT, false))
                        .line(new Field("huId", "Handling unit (package or pallet number)", Type.TEXT, true)).line(Field.ref("packaging", "Packaging material", false, PACKAGING)).line(new Field("dlLine", "Delivery line number", Type.NUMBER, true))
                        .line(new Field("qty", "Quantity packed in this unit", Type.QTY, true)).line(new Field("grossWeightG", "Gross weight of the unit in grams (blank = tare of the packaging plus nothing)", Type.NUMBER, false))
                        .transition(new Transition("close", "Close the packing", List.of("OPEN"), "CLOSED", "sd.packing.close")).transition(new Transition("reopen", "Reopen", List.of("CLOSED"), "OPEN", "sd.packing.close"))
                        .transition(new Transition("cancel", "Cancel", List.of("OPEN", "CLOSED"), "CANCELLED", "sd.packing.close")).build(),
                DocType.of(MODULE, SCHED_AGR, "Scheduling agreement (customer delivery schedule)").prefix("SA").statuses("DRAFT", "ACTIVE", "CLOSED", "CANCELLED").editable("DRAFT").company("companyCode").date("validFrom").currency("currency").partner("customer", "CUSTOMER").plant("plant")
                        .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("customer", "Customer", Type.PARTNER, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("storageLocation", "Shipping storage location", Type.TEXT, true))
                        .field(new Field("validFrom", "Valid from", Type.DATE, true)).field(new Field("validTo", "Valid to", Type.DATE, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true)).field(new Field("customerRef", "Customer's agreement reference", Type.TEXT, false))
                        .field(new Field("note", "Note", Type.TEXT, false))
                        .line(new Field("material", "Material", Type.MATERIAL, true)).line(new Field("uom", "Unit", Type.UOM, true)).line(new Field("date", "Delivery date the customer wants", Type.DATE, true)).line(new Field("qty", "Quantity", Type.QTY, true))
                        .line(new Field("unitPrice", "Agreed unit price (blank = priced from the conditions when the order is made)", Type.MONEY, false)).line(new Field("releasedOrder", "Sales order made from this schedule line (set by the system)", Type.TEXT, false))
                        .transition(new Transition("activate", "Activate", List.of("DRAFT"), "ACTIVE", "sd.schedagr.activate"))
                        .transition(new Transition("release", "Release the schedule lines that are due to a sales order", List.of("ACTIVE"), "ACTIVE", "sd.schedagr.release", false, List.of(new Field("asOf", "Release lines dated on or before (blank = today)", Type.DATE, false))))
                        .transition(new Transition("close", "Close (no further releases)", List.of("ACTIVE"), "CLOSED", "sd.schedagr.activate"))
                        .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "ACTIVE"), "CANCELLED", "sd.schedagr.activate", false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build());
    }

    public static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, COPY_CONTROL, "Copy control (SD-023): how a document is copied into the next one. The code is SOURCE-TARGET, for example QUOTATION-ORDER. Used while sd.copycontrol.enabled is on; a pair without a rule is refused. None ship",
                        List.of(Field.enumOf("sourceKind", "Source document", true, SOURCE_KINDS), Field.enumOf("targetKind", "Target document", true, TARGET_KINDS), new Field("headerFields", "Header fields copied, comma separated (blank = company code, customer, plant, storage location, currency, payment terms, note, sales area, order type)", Type.TEXT, false),
                                new Field("copyLines", "Copy the lines", Type.BOOL, false), new Field("lineFields", "Line fields copied, comma separated (blank = material, qty, uom, text, customer material)", Type.TEXT, false), Field.enumOf("priceMode", "COPY keeps the unit prices; REPRICE prices the new document from the conditions", false, PRICE_MODES),
                                Field.enumOf("quantityMode", "FULL copies the quantities; OPEN copies the quantity not yet delivered (order source)", false, QTY_MODES), new Field("allowedStatus", "Source statuses that may be copied, comma separated (blank = any except CANCELLED)", Type.TEXT, false),
                                new Field("maxAgeDays", "The source may be at most this many days old (0 = no limit)", Type.NUMBER, false), new Field("onceOnly", "A source may be copied into this target once only", Type.BOOL, false)), "copycontrol"),
                new RefKind(MODULE, CHECK_GROUP, "Availability checking groups (SD-041): how a material's availability is checked at order confirmation. A material names its group in its material sales data. None ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("scope", "NONE = no check; STOCK = stock only; STOCK_SUPPLY = stock and open supply; FULL = also capable to promise", true, SCOPES), new Field("includeOtherOrders", "Subtract the quantity promised to other open orders", Type.BOOL, false),
                                Field.enumOf("blockOnShortage", "INHERIT = sd.atp.block_on_shortage; YES or NO overrides it for this group", false, "INHERIT", "YES", "NO"), new Field("leadDays", "Days added to every promised date (replenishment lead time)", Type.NUMBER, false)), "checkgroup"),
                new RefKind(MODULE, PACKAGING, "Packaging materials (SD-049): a box, pallet or crate with its own weight and the heaviest load it takes. None ship", List.of(new Field("name", "Name", Type.TEXT, true), new Field("tareG", "Weight empty, grams", Type.NUMBER, true), new Field("maxGrossG", "Heaviest total weight, grams (0 = no limit)", Type.NUMBER, false)), "packaging"),
                new RefKind(MODULE, TRACKING, "Batch and serial control of a material for deliveries (SD-050): the code is the material number. None ship", List.of(new Field("batchManaged", "A batch must be named on every delivery line", Type.BOOL, false), new Field("serialManaged", "A serial number must be named for every unit delivered", Type.BOOL, false)), "mattracking"),
                new RefKind(MODULE, VARIANT_CHAR, "Product characteristics (SD-029): one row per characteristic of a configurable material, with its allowed values and the surcharge of each (minor units per unit). None ship",
                        List.of(new Field("material", "Material", Type.MATERIAL, true), new Field("characteristic", "Characteristic (for example COLOUR)", Type.TEXT, true), new Field("required", "A value must be chosen", Type.BOOL, false),
                                new Field("values", "Allowed values with surcharge, as VALUE=SURCHARGE separated by commas, for example RED=0,BLUE=5000", Type.TEXTAREA, true)), "variantchar"),
                new RefKind(MODULE, VARIANT_RULE, "Configuration rules (SD-029): a value that excludes or requires another value of the same material. None ship",
                        List.of(new Field("material", "Material", Type.MATERIAL, true), new Field("ifCharacteristic", "If this characteristic", Type.TEXT, true), new Field("ifValue", "has this value", Type.TEXT, true), Field.enumOf("effect", "EXCLUDES or REQUIRES", true, "EXCLUDES", "REQUIRES"),
                                new Field("thenCharacteristic", "then this characteristic", Type.TEXT, true), new Field("thenValue", "must not have / must have this value", Type.TEXT, true)), "variantrule"));
    }
}
