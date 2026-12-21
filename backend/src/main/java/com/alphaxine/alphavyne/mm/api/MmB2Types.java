package com.alphaxine.alphavyne.mm.api;

import static com.alphaxine.alphavyne.mm.api.MmDocTypes.MODULE;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.ArrayList;
import java.util.List;

/** Wave B2 additions of Materials (rows MM-xxx of gap wave B1): master data as reference kinds (Admin Console and CSV importers), plus the new documents. */
public final class MmB2Types {
    private MmB2Types() {}

    public static final String MATGROUP = "MATGROUP", MATPURCH = "MATPURCH", PURCH_ORG = "PURCH_ORG", PURCH_GROUP = "PURCH_GROUP", VENDOR_CONTACT = "VENDOR_CONTACT", SOURCE_LIST = "SOURCE_LIST",
            RELEASE_RULE = "RELEASE_RULE", AUTH_LIMIT = "AUTH_LIMIT", TOLERANCE_KEY = "TOLERANCE_KEY", VENDOR_TERMS = "VENDOR_TERMS", POCONF = "POCONF", INVPLAN = "INVPLAN", SES = "SES";
    public static final String[] USAGE = {"ALLOWED", "FIXED", "BLOCKED"}, DOC_KINDS = {"PR", "PO"}, LIMIT_KINDS = {"PR", "PO", "IV"}, TOL_KEYS = {"PRICE_BP", "PRICE_ABS", "QTY_BP"};
    public static final String P_SES_ACCEPT = "mm.ses.accept", P_INVPLAN_RELEASE = "mm.invplan.release";

    private static Field t(String n, String l, boolean r) { return new Field(n, l, Type.TEXT, r); }
    private static Field num(String n, String l, boolean r) { return new Field(n, l, Type.NUMBER, r); }
    private static Field bool(String n, String l) { return new Field(n, l, Type.BOOL, false); }

    public static List<RefKind> refKinds() {
        List<RefKind> k = new ArrayList<>();
        k.add(new RefKind(MODULE, MATGROUP, "Material groups (purchasing, spend reporting and release rules)", List.of(t("name", "Name", true), t("description", "Description", false), Field.ref("parent", "Parent group", false, MATGROUP)), "matgroup"));
        k.add(new RefKind(MODULE, PURCH_ORG, "Purchasing organisations", List.of(t("name", "Name", true), new Field("companyCode", "Company code it buys for (blank = several)", Type.COMPANY, false)), "purchorg"));
        k.add(new RefKind(MODULE, PURCH_GROUP, "Purchasing groups (buyer teams)", List.of(t("name", "Name", true), Field.ref("purchOrg", "Purchasing organisation", false, PURCH_ORG), t("plants", "Plants it buys for, comma separated (blank = all)", false), t("buyer", "Lead buyer (login)", false)), "purchgroup"));
        k.add(new RefKind(MODULE, MATPURCH, "Purchasing view of a material: the code is the material number", List.of(Field.ref("materialGroup", "Material group", false, MATGROUP), Field.ref("purchasingGroup", "Default purchasing group", false, PURCH_GROUP),
                new Field("orderUom", "Order unit", Type.UOM, false), num("grProcessingDays", "Goods receipt processing time (days)", false), num("underDeliveryBp", "Under-delivery tolerance (basis points)", false), num("overDeliveryBp", "Over-delivery tolerance (basis points; blank = the company value)", false),
                bool("unlimitedOverDelivery", "Unlimited over-delivery"), bool("sourceListRequired", "A source list entry is required to buy it")), "matpurch"));
        k.add(new RefKind(MODULE, VENDOR_CONTACT, "Vendor contacts and addresses (ordering, invoicing)", List.of(new Field("vendor", "Vendor", Type.PARTNER, true), t("name", "Contact name", true), t("role", "Role", false), t("email", "E-mail", false), t("phone", "Phone", false),
                t("address", "Address", false), bool("ordering", "Ordering address"), bool("invoicing", "Invoicing address")), "vendorcontact"));
        k.add(new RefKind(MODULE, SOURCE_LIST, "Source list: which vendor may supply a material in a plant (and quota share)", List.of(new Field("material", "Material", Type.MATERIAL, true), new Field("plant", "Plant (blank = every plant)", Type.PLANT, false), new Field("vendor", "Vendor", Type.PARTNER, true),
                Field.enumOf("usage", "ALLOWED, FIXED (the only source) or BLOCKED", true, USAGE), new Field("validFrom", "Valid from", Type.DATE, true), new Field("validTo", "Valid to", Type.DATE, true), num("priority", "Priority among allowed (1 = first)", false), num("quotaBp", "Quota share of allowed sources (basis points)", false)), "sourcelist"));
        k.add(new RefKind(MODULE, RELEASE_RULE, "Release rule: who may release orders or approve requisitions that match the criteria", List.of(Field.enumOf("docKind", "Document", true, DOC_KINDS), new Field("companyCode", "Company code", Type.COMPANY, false), new Field("plant", "Plant", Type.PLANT, false),
                Field.ref("purchasingGroup", "Purchasing group", false, PURCH_GROUP), Field.ref("materialGroup", "Material group (any line)", false, MATGROUP), Field.enumOf("lineKind", "Line kind (any line)", false, "GOODS", "SERVICE"), new Field("minAmount", "From value (minor units)", Type.MONEY, false),
                new Field("maxAmount", "Up to value (minor units)", Type.MONEY, false), t("approvers", "Logins allowed to release or approve, comma separated", true)), "releaserule"));
        k.add(new RefKind(MODULE, AUTH_LIMIT, "Authorisation limit of a person to release or approve", List.of(t("user", "Login", true), Field.enumOf("docKind", "Document", true, LIMIT_KINDS), Field.ref("purchasingGroup", "Purchasing group (blank = any)", false, PURCH_GROUP), new Field("maxAmount", "Highest value (minor units)", Type.MONEY, true)), "authlimit"));
        k.add(new RefKind(MODULE, TOLERANCE_KEY, "Invoice tolerance key per tolerance group: up to the soft limit silent, up to the hard limit a warning, above it the invoice is blocked", List.of(t("toleranceGroup", "Tolerance group (blank = the default for every vendor)", false),
                Field.enumOf("keyType", "PRICE_BP (price, basis points of order value), PRICE_ABS (price, minor units), QTY_BP (quantity, basis points)", true, TOL_KEYS), new Field("softLimit", "Soft limit", Type.NUMBER, true), new Field("hardLimit", "Hard limit", Type.NUMBER, true)), "tolkey"));
        k.add(new RefKind(MODULE, VENDOR_TERMS, "Standard terms printed on orders to a vendor (text type)", List.of(new Field("vendor", "Vendor (blank = every vendor)", Type.PARTNER, false), t("textType", "Text type", true), new Field("text", "Text", Type.TEXTAREA, true)), "vendorterms"));
        return k;
    }

    public static List<DocType> docTypes() {
        DocType plan = DocType.of(MODULE, INVPLAN, "Invoicing plan of a purchase order").prefix("IPL").statuses("DRAFT", "ACTIVE", "CLOSED").editable("DRAFT").company(null).date(null).currency(null)
                .field(Field.doc("po", "Purchase order", true, MmDocTypes.PO)).field(new Field("note", "Note", Type.TEXT, false))
                .line(num("poLine", "PO line number", true)).line(new Field("dueDate", "Invoice may be raised from", Type.DATE, true)).line(new Field("amount", "Amount released at that date (minor units)", Type.MONEY, true)).line(t("description", "Milestone or period", false))
                .transition(new Transition("activate", "Activate (invoices are then limited to the released amounts)", List.of("DRAFT"), "ACTIVE", P_INVPLAN_RELEASE))
                .transition(new Transition("close", "Close", List.of("ACTIVE"), "CLOSED", P_INVPLAN_RELEASE)).build();
        DocType conf = DocType.of(MODULE, POCONF, "Order confirmation / delivery schedule").prefix("POCF").statuses("DRAFT", "CONFIRMED", "CANCELLED").editable("DRAFT").company(null).currency(null)
                .field(Field.doc("po", "Purchase order", true, MmDocTypes.PO)).field(Field.enumOf("source", "Where the confirmation came from", false, "VENDOR", "PORTAL", "PHONE", "ASN")).field(new Field("docDate", "Date", Type.DATE, true)).field(new Field("note", "Note", Type.TEXT, false))
                .line(num("poLine", "PO line number", true)).line(new Field("qty", "Confirmed quantity of this delivery", Type.QTY, true)).line(new Field("date", "Confirmed delivery date", Type.DATE, true))
                .transition(new Transition("confirm", "Confirm (writes the schedule to the order lines)", List.of("DRAFT"), "CONFIRMED", "mm.poconf.confirm"))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", "mm.poconf.confirm")).build();
        DocType ses = DocType.of(MODULE, SES, "Service entry sheet (acceptance of services)").prefix("SES").statuses("DRAFT", "SUBMITTED", "ACCEPTED", "REJECTED").editable("DRAFT").company("companyCode").plant("plant")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(Field.doc("po", "Service purchase order", true, MmDocTypes.PO)).field(new Field("docDate", "Entry date", Type.DATE, true))
                .field(new Field("periodFrom", "Service period from", Type.DATE, true)).field(new Field("periodTo", "Service period to", Type.DATE, true)).field(t("vendorRef", "Vendor's timesheet or work report reference", false)).field(new Field("description", "Work performed / deliverable", Type.TEXTAREA, true))
                .field(new Field("currency", "Currency", Type.CURRENCY, true)).field(new Field("requester", "Requester who confirms the work (login)", Type.TEXT, false))
                .line(num("poLine", "PO line number (a SERVICE line)", true)).line(new Field("qty", "Quantity performed (hours, days, units)", Type.QTY, true)).line(t("note", "Note", false))
                .transition(new Transition("submit", "Submit for acceptance", List.of("DRAFT"), "SUBMITTED", "mm.ses.submit"))
                .transition(new Transition("accept", "Accept the service", List.of("SUBMITTED"), "ACCEPTED", P_SES_ACCEPT, true))
                .transition(new Transition("reject", "Reject", List.of("SUBMITTED"), "REJECTED", P_SES_ACCEPT, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        return List.of(plan, conf, ses);
    }
}
