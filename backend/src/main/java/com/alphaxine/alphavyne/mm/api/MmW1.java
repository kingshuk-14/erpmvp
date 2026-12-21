package com.alphaxine.alphavyne.mm.api;

import static com.alphaxine.alphavyne.mm.api.MmDocTypes.MODULE;

import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Wave W1 Materials: cost-object fields on requisition and order lines (the commitment of Controlling and Projects), order types with a validity and a value limit (MM-023, MM-038), vendor tax data (MM-012), material types
 * and alternative units (MM-002, MM-004), the printed order texts (A-1520), the expiry and release reminder job (MM-100), the open requisition importer (MM-099). Every switch defaults to off; with all of them off a requisition, an order, an
 * invoice and a PDF are those of wave B2.
 */
@Component
public final class MmW1 implements PermissionProvider {
    public static final String PO_TYPE = "PO_TYPE", VENDOR_TAX = "VENDOR_TAX", MATERIAL_TYPE = "MATERIAL_TYPE", UOM_ALT = "UOM_ALT";
    public static final String[] ORDER_KINDS = {"STANDARD", "LIMIT", "BLANKET"};
    public static final String CFG_LINE_COST_OBJECTS = "mm.w1.line_cost_objects", CFG_PO_TYPES = "mm.w1.po_types", CFG_PDF_TEXTS = "mm.w1.po_pdf_texts", CFG_OVERDUE_COMPANY = "mm.w1.overdue_company",
            CFG_EXPIRY_COMPANY = "mm.w1.expiry_company", CFG_EXPIRY_DAYS = "mm.w1.expiry_days", CFG_REMINDER_DAYS = "mm.w1.release_reminder_days";
    public static final String P_IMPORT_PR = "mm.pr.import";

    @Override public List<PermissionDef> permissions() { return List.of(new PermissionDef(P_IMPORT_PR, "Import open purchase requisitions as drafts (data migration)")); }

    /** Cost-object fields of a requisition line (the order line already has costObjectType, costObject and wbs). */
    public static List<Field> prLineFields() {
        return List.of(Field.enumOf("costObjectType", "Cost object type (needs mm.w1.line_cost_objects)", false, MmDocTypes.COST_OBJECTS), new Field("costObject", "Cost object: cost centre, project or order (needs mm.w1.line_cost_objects)", Type.TEXT, false),
                new Field("wbs", "WBS element (project cost object)", Type.TEXT, false), new Field("internalOrder", "Internal order the line is charged to (needs mm.w1.line_cost_objects)", Type.TEXT, false));
    }

    public static Field poLineInternalOrder() { return new Field("internalOrder", "Internal order the line is charged to (needs mm.w1.line_cost_objects)", Type.TEXT, false); }

    public static List<Field> poHeaderFields() {
        return List.of(Field.ref("poType", "Order type (needs mm.w1.po_types): STANDARD, or LIMIT / BLANKET with a validity and a value limit", false, PO_TYPE), new Field("validFrom", "Valid from (LIMIT and BLANKET orders)", Type.DATE, false),
                new Field("validTo", "Valid to (LIMIT and BLANKET orders)", Type.DATE, false), new Field("valueLimit", "Value limit in minor units: the order total and the invoices against it stay within it (LIMIT and BLANKET orders)", Type.MONEY, false));
    }

    public static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, PO_TYPE, "Purchase order types (MM-023, MM-038): STANDARD, LIMIT (an order for a value limit and a validity period, invoiced without receipt) or BLANKET. Used while mm.w1.po_types is on. None ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("orderKind", "Kind", true, ORDER_KINDS), new Field("maxValidityDays", "Longest validity in days (blank or 0 = no rule)", Type.NUMBER, false)), "potype"),
                new RefKind(MODULE, VENDOR_TAX, "Vendor tax and statutory data (MM-012): the code is the vendor number. The registration numbers are kept as entered and printed; nothing is validated or calculated from them (the tax rules are the platform's). None ship",
                        List.of(new Field("panText", "PAN as entered", Type.TEXT, false), new Field("gstinText", "GSTIN as entered", Type.TEXT, false), new Field("msmeRegistered", "Registered as a micro, small or medium enterprise", Type.BOOL, false),
                                new Field("msmeCategory", "Category as entered (text)", Type.TEXT, false), new Field("udyamText", "Registration number as entered", Type.TEXT, false), new Field("withholdingNote", "Tax deduction at source note (text)", Type.TEXT, false),
                                new Field("oneTime", "One-time vendor (W2): orders to it are limited by mm.vendor.onetime_max_value", Type.BOOL, false), new Field("defaultTaxCode", "Tax code a purchase order line takes when it has none (W2, needs mm.po.default_tax_code)", Type.TEXT, false)), "vendortax"),
                new RefKind(MODULE, MATERIAL_TYPE, "Material types (MM-002): stock-managed goods, services, licences and so on, as configuration. Stored and listed; the stock and account rules still follow the valuation class. None ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("stockManaged", "Kept in stock", Type.BOOL, false), new Field("serviceType", "Is a service", Type.BOOL, false)), "materialtype"),
                new RefKind(MODULE, UOM_ALT, "Alternative units of measure (MM-004): a material's other unit and how many base units it holds (numerator / denominator). Stored and available to the order screens; stock and prices stay in the base unit. None ship",
                        List.of(new Field("material", "Material", Type.MATERIAL, true), new Field("altUom", "Alternative unit", Type.UOM, true), new Field("numerator", "Base units: numerator", Type.NUMBER, true), new Field("denominator", "Base units: denominator", Type.NUMBER, true)), "uomalt"));
    }
}
