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
 * Wave W1 Sales: sales areas and customer sales data (SD-001, SD-003, SD-010), sales document types (SD-017), texts (SD-021), incompletion control (SD-022), authorisation by sales area and document type with maker/approver
 * separation (SD-081), inquiries (SD-013), customer hierarchy (SD-006), customer-material and material sales data (SD-007, SD-008), item-level rejection and blocks (SD-020), price lists, material pricing groups, price units,
 * graduated scales, condition exclusion and a header discount (SD-034, SD-035, SD-037, SD-039), the sales margin report (SD-079) and the background jobs (SD-082). Every switch defaults to off: with all of them off a
 * document, a price and a report behave exactly as in wave B2.
 */
public final class SdW1 {
    private SdW1() {}

    public static final String SALES_ORG = "SALES_ORG", DIST_CHANNEL = "DIST_CHANNEL", DIVISION = "DIVISION", SALES_OFFICE = "SALES_OFFICE", SALES_AREA = "SALES_AREA", CUSTOMER_SALES = "CUSTOMER_SALES", SALES_DOC_TYPE = "SALES_DOC_TYPE",
            SD_TEXT = "SD_TEXT", INCOMPLETION = "SD_INCOMPLETION", SD_AUTH = "SD_AUTH", CUSTMAT = "CUSTMAT", MATSALES = "MATSALES", INQUIRY = "INQUIRY";
    public static final String[] DOC_KINDS = {"QUOTATION", "ORDER"}, ACTIVITIES = {"CREATE", "CONFIRM", "CANCEL", "ANY"}, STAGES = {"SAVE", "SEND_OR_CONFIRM"}, SCALE_TYPES = {"FROM", "GRADUATED"}, TEXT_KINDS = {"HEADER", "TERMS", "LINE"};

    public static final String CFG_SALES_AREA = "sd.salesarea.enabled", CFG_SALES_AREA_REQUIRED = "sd.salesarea.required", CFG_DOC_TYPES = "sd.doctypes.enabled", CFG_DOC_TYPE_DEFAULT = "sd.doctypes.default", CFG_DOC_TYPE_REQUIRED = "sd.doctypes.required",
            CFG_CUSTOMER_DEFAULTS = "sd.customer.defaults_enabled", CFG_TEXTS = "sd.texts.enabled", CFG_INCOMPLETION = "sd.incompletion.enabled", CFG_AUTH = "sd.auth.enabled", CFG_SOD = "sd.auth.sod_confirm", CFG_SOD_MIN = "sd.auth.sod_min_value",
            CFG_CUSTMAT = "sd.custmat.enabled", CFG_MIN_QTY = "sd.matsales.enforce_min_qty", CFG_HIERARCHY = "sd.credit.hierarchy_rollup", CFG_LINE_BLOCKS = "sd.lineblocks.enabled",
            CFG_PRICE_LISTS = "sd.pricing.price_lists_enabled", CFG_MAT_GROUPS = "sd.pricing.material_groups_enabled", CFG_PRICE_UNITS = "sd.pricing.price_units_enabled", CFG_GRADUATED = "sd.pricing.graduated_enabled",
            CFG_EXCLUSION = "sd.pricing.exclusion_enabled", CFG_HEADER_DISCOUNT = "sd.pricing.header_discount_enabled", CFG_EXPIRY_JOB = "sd.jobs.quotation_expiry_company", CFG_BILLING_JOB = "sd.jobs.billing_due_company", CFG_CREDIT_JOB = "sd.jobs.credit_review_company",
            CFG_EXPIRY_GRACE = "sd.quotation.expiry_grace_days";

    public static final String P_AUTH_ALL = "sd.auth.all", P_INCOMPLETE_READ = "sd.incomplete.read", P_MARGIN_READ = "sd.margin.read", P_SALES_AREA_REPORT = "sd.salesarea.report",
            P_INQ_QUOTE = "sd.inquiry.quote", P_INQ_CLOSE = "sd.inquiry.close", P_HIERARCHY_READ = "sd.hierarchy.read";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_AUTH_ALL, "Create, confirm and cancel sales documents in every sales area and document type although authorisation by sales area is on (sales administrators)"),
                new PermissionDef(P_INCOMPLETE_READ, "View the sales documents that are incomplete, and what is missing"), new PermissionDef(P_MARGIN_READ, "View the sales margin analysis by customer, material, sales area or month"),
                new PermissionDef(P_SALES_AREA_REPORT, "View sales and backlog by sales area"), new PermissionDef(P_HIERARCHY_READ, "View the customer hierarchy with the credit exposure rolled up"));
    }

    /** Header fields of quotations and orders. */
    public static List<Field> headerFields() {
        return List.of(Field.ref("salesArea", "Sales area (SD-010)", false, SALES_AREA), Field.ref("orderType", "Sales document type (SD-017)", false, SALES_DOC_TYPE), new Field("incoterm", "Incoterm or delivery terms (from the customer's sales data when blank)", Type.TEXT, false),
                new Field("headerText", "Header text printed on the document (SD-021)", Type.TEXTAREA, false), new Field("termsText", "Terms printed on the document (blank = the customer's standard text)", Type.TEXTAREA, false),
                new Field("headerDiscountBp", "Header discount in basis points on every line (needs sd.order.manual_condition and sd.pricing.header_discount_enabled)", Type.NUMBER, false),
                new Field("incompleteFields", "Fields still missing (set by the system while sd.incompletion.enabled is on)", Type.TEXT, false));
    }

    public static List<Field> lineFields() {
        return List.of(new Field("text", "Line text printed under the line (SD-021)", Type.TEXT, false), Field.ref("rejectionReason", "Rejection reason: the line is not delivered or billed (SD-020, needs sd.lineblocks.enabled)", false, SdB2.REASON),
                Field.ref("lineBillingBlock", "Billing block reason of this line (SD-020, needs sd.lineblocks.enabled)", false, SdB2.REASON), Field.ref("lineDeliveryBlock", "Delivery block reason of this line (SD-020, needs sd.lineblocks.enabled)", false, SdB2.REASON),
                new Field("customerMaterial", "Customer's part number or service code (filled from the customer-material record while sd.custmat.enabled is on)", Type.TEXT, false));
    }

    /** Extra fields of a pricing condition. */
    public static List<Field> conditionFields() {
        return List.of(new Field("priceList", "Price list (blank = all; the customer's price list is set in its sales data; needs sd.pricing.price_lists_enabled)", Type.TEXT, false),
                new Field("materialGroup", "Material pricing group (blank = all; the material's group is set in its sales data; needs sd.pricing.material_groups_enabled)", Type.TEXT, false),
                new Field("priceUnit", "Price per this many units (1 = per unit; 100 or 1000; needs sd.pricing.price_units_enabled)", Type.NUMBER, false),
                Field.enumOf("scaleType", "FROM = the scale price applies to the whole quantity; GRADUATED = each interval is priced at its own price (needs sd.pricing.graduated_enabled)", false, SCALE_TYPES),
                new Field("toQty", "GRADUATED: the interval ends at this quantity (blank = open)", Type.QTY, false),
                new Field("excludes", "Condition types this condition excludes, comma separated, for example DISCOUNT_PCT (needs sd.pricing.exclusion_enabled)", Type.TEXT, false));
    }

    public static final String P_LINE_BLOCK = "sd.order.line_block";

    /** Sets or releases the rejection or a block of one order line after confirmation. */
    public static List<Transition> orderTransitions() {
        List<String> live = List.of("OPEN", "PARTIALLY_DELIVERED", "DELIVERED");
        return List.of(new Transition("line_block", "Set or release a rejection or block of one line (blank reason = release)", live, null, P_LINE_BLOCK, false,
                List.of(new Field("line", "Order line number", Type.NUMBER, true), Field.enumOf("what", "What", true, "REJECTION", "BILLING_BLOCK", "DELIVERY_BLOCK"), Field.ref("reasonCode", "Reason code (blank = release)", false, SdB2.REASON))));
    }

    public static List<DocType> docTypes() {
        return List.of(DocType.of(MODULE, INQUIRY, "Inquiry (pre-sales request)").prefix("IQ").statuses("OPEN", "QUOTED", "LOST", "CANCELLED").initial("OPEN").editable("OPEN").company(null).date("docDate").currency(null).partner("customer", "CUSTOMER")
                .field(new Field("customer", "Customer", Type.PARTNER, true)).field(new Field("docDate", "Inquiry date", Type.DATE, true)).field(new Field("subject", "What the customer asks for", Type.TEXT, true)).field(new Field("description", "Description", Type.TEXTAREA, false))
                .field(new Field("validUntil", "Customer needs an answer by", Type.DATE, false)).field(new Field("owner", "Owner (user name)", Type.TEXT, false)).field(new Field("opportunity", "CRM opportunity", Type.TEXT, false)).field(Field.doc("quotation", "Quotation made from it (set by the system)", false, SdDocTypes.QUOTATION))
                .line(new Field("material", "Material or service", Type.MATERIAL, false)).line(new Field("description", "Description", Type.TEXT, false)).line(new Field("qty", "Quantity", Type.QTY, true)).line(new Field("uom", "Unit", Type.UOM, false))
                .optionalLines()
                .transition(new Transition("lose", "Mark lost", List.of("OPEN"), "LOST", P_INQ_CLOSE, false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("cancel", "Cancel", List.of("OPEN"), "CANCELLED", P_INQ_CLOSE))
                .transition(new Transition("mark_quoted", "Record the quotation made from this inquiry", List.of("OPEN"), "QUOTED", P_INQ_QUOTE, false, List.of(Field.doc("quotation", "Quotation", true, SdDocTypes.QUOTATION)))).build());
    }

    public static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, SALES_ORG, "Sales organisations (SD-010): the selling legal unit; a sales area names one. None ship", List.of(new Field("name", "Name", Type.TEXT, true), new Field("companyCode", "Company code it sells for", Type.COMPANY, true)), "salesorg"),
                new RefKind(MODULE, DIST_CHANNEL, "Distribution channels (SD-010): for example direct, partner, online. None ship", List.of(new Field("name", "Name", Type.TEXT, true)), "distchannel"),
                new RefKind(MODULE, DIVISION, "Divisions (SD-010): for example consulting, managed services, licences. None ship", List.of(new Field("name", "Name", Type.TEXT, true)), "division"),
                new RefKind(MODULE, SALES_OFFICE, "Sales offices (SD-010): the office or team a sales area belongs to. None ship", List.of(new Field("name", "Name", Type.TEXT, true), new Field("manager", "Responsible user", Type.TEXT, false)), "salesoffice"),
                new RefKind(MODULE, SALES_AREA, "Sales areas (SD-010): a sales organisation, distribution channel and division, with an optional sales office. Quotations and orders name one while sd.salesarea.enabled is on. None ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.ref("salesOrg", "Sales organisation", true, SALES_ORG), Field.ref("channel", "Distribution channel", true, DIST_CHANNEL), Field.ref("division", "Division", true, DIVISION), Field.ref("office", "Sales office", false, SALES_OFFICE)), "salesarea"),
                new RefKind(MODULE, CUSTOMER_SALES, "Customer sales data (SD-001, SD-003, SD-006): the code is the customer number. Sales areas the customer may be sold in, payment terms, incoterm, price list, standard terms text, dunning procedure and withholding note as text, and the parent customer of a hierarchy. None ship",
                        List.of(new Field("salesAreas", "Sales areas the customer may buy in (codes, comma separated; blank = any)", Type.TEXT, false), new Field("paymentTerms", "Payment terms (text, copied to a new document when sd.customer.defaults_enabled is on)", Type.TEXT, false),
                                new Field("incoterm", "Incoterm or delivery terms", Type.TEXT, false), new Field("priceList", "Price list (pricing conditions naming a price list apply to this customer only)", Type.TEXT, false), Field.ref("termsText", "Standard terms text", false, SD_TEXT),
                                new Field("dunningProcedure", "Dunning procedure (text reference; the dunning run is Finance's)", Type.TEXT, false), new Field("withholdingNote", "Withholding or tax deduction note (text; nothing is calculated from it)", Type.TEXT, false),
                                new Field("taxClassification", "Tax classification (text)", Type.TEXT, false), new Field("parentCustomer", "Parent customer in a hierarchy (SD-006)", Type.PARTNER, false), new Field("deliveryPriority", "Delivery priority (1 = highest)", Type.NUMBER, false)), "customersales"),
                new RefKind(MODULE, SALES_DOC_TYPE, "Sales document types (SD-017): defaults and rules per kind of sales document, for example a service order that needs the customer's purchase order. Used while sd.doctypes.enabled is on. None ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("docKind", "For", true, DOC_KINDS), new Field("validDays", "Quotation validity in days when 'valid until' is blank (0 = none)", Type.NUMBER, false),
                                new Field("requireCustomerPO", "The customer's purchase order is required", Type.BOOL, false), new Field("requireSalesArea", "A sales area is required", Type.BOOL, false), new Field("requireRequestedDate", "A requested delivery date is required", Type.BOOL, false),
                                new Field("defaultPaymentTerms", "Payment terms when the document names none", Type.TEXT, false), Field.ref("termsText", "Standard terms text", false, SD_TEXT), Field.ref("billingBlockReason", "Orders of this type start with a billing block of this reason (needs sd.blocks.enabled)", false, SdB2.REASON)), "salesdoctype"),
                new RefKind(MODULE, SD_TEXT, "Standard texts (SD-021): header or terms text a customer or document type refers to. None ship", List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("textKind", "Used as", true, TEXT_KINDS), new Field("body", "Text", Type.TEXTAREA, true)), "sdtext"),
                new RefKind(MODULE, INCOMPLETION, "Incompletion rules (SD-022): a field a quotation or order must have before it is sent or confirmed (or at once). Used while sd.incompletion.enabled is on. None ship",
                        List.of(Field.enumOf("docKind", "Document", true, DOC_KINDS), new Field("field", "Header field, or line:field for a line field", Type.TEXT, true), Field.enumOf("stage", "SAVE = refused when saved; SEND_OR_CONFIRM = refused when the quotation is sent or the order confirmed", true, STAGES),
                                new Field("orderType", "Only for this sales document type (blank = all)", Type.TEXT, false), new Field("message", "Message shown (blank = a standard one)", Type.TEXT, false)), "sdincompletion"),
                new RefKind(MODULE, SD_AUTH, "Sales authorisations (SD-081): which user may create, confirm or cancel sales documents of which sales area and type. With sd.auth.enabled a user without a matching row (and without sd.auth.all) is refused. None ship",
                        List.of(new Field("user", "User name", Type.TEXT, true), new Field("salesAreas", "Sales areas (codes, comma separated; * = all)", Type.TEXT, true), new Field("docTypes", "Sales document types (codes, comma separated; * = all, including documents without a type)", Type.TEXT, true),
                                new Field("activities", "CREATE, CONFIRM, CANCEL or ANY, comma separated", Type.TEXT, true), new Field("maxValue", "Largest document value this user may confirm in the document currency's minor units (blank = no limit)", Type.MONEY, false)), "sdauth"),
                new RefKind(MODULE, CUSTMAT, "Customer-material information (SD-007): the customer's own part number or service code and delivery data for a material. Code is free. None ship",
                        List.of(new Field("customer", "Customer", Type.PARTNER, true), new Field("material", "Material or service", Type.MATERIAL, true), new Field("customerMaterial", "Customer's part number or service code", Type.TEXT, true), new Field("customerDescription", "Customer's description", Type.TEXT, false),
                                new Field("minQty", "Smallest order quantity for this customer", Type.QTY, false), new Field("deliveryDays", "Agreed delivery time in days", Type.NUMBER, false)), "custmat"),
                new RefKind(MODULE, MATSALES, "Material sales data (SD-008): the code is the material number. Sales unit, smallest order quantity, item category group, material pricing group, tax classification and delivering plant. None ship",
                        List.of(new Field("salesUom", "Sales unit", Type.UOM, false), new Field("minOrderQty", "Smallest order quantity", Type.QTY, false), new Field("itemCategoryGroup", "Item category group (text)", Type.TEXT, false), new Field("pricingGroup", "Material pricing group (conditions can name it)", Type.TEXT, false),
                                new Field("taxClassification", "Tax classification (text)", Type.TEXT, false), new Field("deliveringPlant", "Delivering plant", Type.PLANT, false), Field.ref("checkingGroup", "Availability checking group (SD-041; used while sd.atp.groups_enabled is on)", false, SdW3.CHECK_GROUP)), "matsales"));
    }
}
