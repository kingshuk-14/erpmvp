package com.alphaxine.alphavyne.sd.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import org.springframework.stereotype.Component;

/** Sales and distribution documents: pricing conditions, quotation, sales order, delivery, billing, return (RMA) and credit memo (SD-001, 002, 004, 007, 008). */
@Component
public class SdDocTypes implements DocTypeProvider {
    public static final String MODULE = "sd";
    public static final String CONDITION = "CONDITION", QUOTATION = "QUOTATION", ORDER = "ORDER", DELIVERY = "DELIVERY", BILLING = "BILLING", RETURN = "RETURN", CREDIT_MEMO = "CREDIT_MEMO", PROJBILL = "PROJBILL";
    public static final String CREDIT_PROFILE = "CREDIT_PROFILE";
    public static final String[] CONDITION_TYPES = {"PRICE", "DISCOUNT_PCT", "DISCOUNT_AMT", "SURCHARGE_PCT", "SURCHARGE_AMT", "MIN_PRICE"};
    public static final String[] CREDIT_MODES = {"WARN", "BLOCK"};
    public static final String P_QUO_SEND = "sd.quotation.send", P_QUO_ACCEPT = "sd.quotation.accept", P_QUO_CANCEL = "sd.quotation.cancel", P_ORDER_CONFIRM = "sd.order.confirm", P_CREDIT_RELEASE = "sd.order.credit_release",
            P_ORDER_CANCEL = "sd.order.cancel", P_DEL_PICK = "sd.delivery.pick", P_DEL_GI = "sd.delivery.post_gi", P_DEL_CANCEL = "sd.delivery.cancel", P_BILL_POST = "sd.billing.post", P_BILL_CANCEL = "sd.billing.cancel",
            P_RET_RECEIVE = "sd.return.receive", P_RET_CANCEL = "sd.return.cancel", P_CM_POST = "sd.credit_memo.post", P_CM_CANCEL = "sd.credit_memo.cancel", P_COND_ACTIVATE = "sd.condition.activate", P_FROM = "sd.flow.create";

    @Override
    public List<DocType> docTypes() {
        DocType cond = DocType.of(MODULE, CONDITION, "Pricing condition").prefix("PC").statuses("ACTIVE", "INACTIVE").initial("ACTIVE").editable("ACTIVE").company(null).date(null)
                .field(Field.enumOf("conditionType", "Condition type", true, CONDITION_TYPES)).field(new Field("material", "Material (blank = all)", Type.MATERIAL, false))
                .field(new Field("customer", "Customer (blank = all)", Type.PARTNER, false)).field(new Field("minQty", "Scale: from quantity", Type.QTY, false))
                .field(new Field("validFrom", "Valid from", Type.DATE, true)).field(new Field("validTo", "Valid to (blank = open)", Type.DATE, false))
                .field(new Field("value", "Value (price or amount per unit in minor units; percentages in basis points)", Type.NUMBER, true)).field(new Field("currency", "Currency (price and amount conditions)", Type.CURRENCY, false))
                .field(new Field("description", "Description", Type.TEXT, false))
                .transition(new Transition("deactivate", "Switch off", List.of("ACTIVE"), "INACTIVE", P_COND_ACTIVATE)).transition(new Transition("activate", "Switch on", List.of("INACTIVE"), "ACTIVE", P_COND_ACTIVATE)).build();
        DocType quo = DocType.of(MODULE, QUOTATION, "Quotation").prefix("QT").statuses("DRAFT", "SENT", "ACCEPTED", "CONVERTED", "REJECTED", "CANCELLED").editable("DRAFT").plant("plant")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("customer", "Customer", Type.PARTNER, true)).field(new Field("plant", "Plant", Type.PLANT, true))
                .field(new Field("docDate", "Quotation date", Type.DATE, true)).field(new Field("validUntil", "Valid until", Type.DATE, false)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                .field(new Field("opportunity", "CRM opportunity", Type.TEXT, false)).field(new Field("paymentTerms", "Payment terms (text)", Type.TEXT, false)).field(new Field("note", "Note", Type.TEXT, false))
                .line(new Field("material", "Material", Type.MATERIAL, true)).line(new Field("qty", "Quantity", Type.QTY, true)).line(new Field("uom", "Unit", Type.UOM, true))
                .line(new Field("unitPrice", "Unit price (blank = priced from conditions)", Type.MONEY, false))
                .line(new Field("grade", "Grade (an hourly service line: quote costing uses the cost rate of this grade instead of the cost of goods; the quantity is hours)", Type.TEXT, false))
                .partner("customer", "CUSTOMER")
                .transition(new Transition("send", "Mark as sent", List.of("DRAFT"), "SENT", P_QUO_SEND)).transition(new Transition("accept", "Customer accepted", List.of("SENT"), "ACCEPTED", P_QUO_ACCEPT))
                .transition(new Transition("reject", "Customer rejected", List.of("SENT"), "REJECTED", P_QUO_ACCEPT, false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("convert", "Mark converted", List.of("SENT", "ACCEPTED"), "CONVERTED", P_FROM, false, List.of(Field.doc("salesOrder", "Sales order", true, ORDER))))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "SENT", "ACCEPTED"), "CANCELLED", P_QUO_CANCEL)).build();
        DocType so = DocType.of(MODULE, ORDER, "Sales order").prefix("SO").statuses("DRAFT", "OPEN", "PARTIALLY_DELIVERED", "DELIVERED", "CLOSED", "CANCELLED").editable("DRAFT").plant("plant")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("customer", "Customer", Type.PARTNER, true)).field(new Field("plant", "Plant", Type.PLANT, true))
                .field(new Field("storageLocation", "Shipping storage location", Type.TEXT, true)).field(new Field("docDate", "Order date", Type.DATE, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                .field(new Field("rate", "Exchange rate (only for a foreign-currency order, where sd.fx.enabled is on): company-currency units per 1 unit of the order currency, as published by the RBI for the order date (rate type M). Blank = the rate of that date in Master data > Exchange rates", Type.TEXT, false))
                .field(new Field("exportSupply", "Export of services: zero-rated supply (the invoice prints the LUT reference)", Type.BOOL, false)).field(new Field("lutRef", "LUT acknowledgement / ARN reference for an export supply", Type.TEXT, false))
                .field(new Field("requestedDate", "Requested delivery date", Type.DATE, false)).field(new Field("customerPO", "Customer's purchase order", Type.TEXT, false)).field(Field.doc("quotation", "Quotation", false, QUOTATION)).field(Field.doc("contract", "Framework contract this order calls off (SD-003)", false, SdExt.CONTRACT)).field(new Field("shipToCountry", "Destination country code (screened against your export restrictions)", Type.TEXT, false)).field(new Field("channel", "Sales channel for profitability analysis (blank = DIRECT)", Type.TEXT, false))
                .field(new Field("opportunity", "CRM opportunity", Type.TEXT, false)).field(new Field("paymentTerms", "Payment terms (text)", Type.TEXT, false)).field(new Field("note", "Note", Type.TEXT, false))
                .line(new Field("material", "Material", Type.MATERIAL, true)).line(new Field("qty", "Quantity", Type.QTY, true)).line(new Field("uom", "Unit", Type.UOM, true))
                .line(new Field("unitPrice", "Unit price (blank = priced from conditions)", Type.MONEY, false))
                .partner("customer", "CUSTOMER")
                .transition(new Transition("confirm", "Confirm (credit and availability check)", List.of("DRAFT"), "OPEN", P_ORDER_CONFIRM))
                .transition(new Transition("credit_release", "Release credit block", List.of("OPEN", "PARTIALLY_DELIVERED"), "OPEN", P_CREDIT_RELEASE, true))
                .transition(new Transition("export_release", "Release export hold (after compliance review)", List.of("OPEN"), "OPEN", SdExt.P_EXPORT_RELEASE, false, List.of(new Field("note", "Review outcome", Type.TEXT, true))))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "OPEN"), "CANCELLED", P_ORDER_CANCEL, false, SdB2.cancelParams())).build();
        DocType dl = DocType.of(MODULE, DELIVERY, "Delivery").prefix("DL").statuses("DRAFT", "PICKING", "POSTED", "CANCELLED", "REVERSED").editable("DRAFT").plant("plant")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.doc("salesOrder", "Sales order", true, ORDER)).field(new Field("plant", "Plant", Type.PLANT, true))
                .field(new Field("storageLocation", "Storage location", Type.TEXT, true)).field(new Field("docDate", "Goods issue date", Type.DATE, true))
                .line(new Field("soLine", "Order line number", Type.NUMBER, true)).line(new Field("qty", "Quantity to deliver", Type.QTY, true))
                .transition(new Transition("pick", "Create pick tasks", List.of("DRAFT"), "PICKING", P_DEL_PICK))
                .transition(new Transition("post_gi", "Post goods issue", List.of("DRAFT", "PICKING"), "POSTED", P_DEL_GI))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "PICKING"), "CANCELLED", P_DEL_CANCEL))
                .transition(new Transition("reverse_gi", "Reverse the goods issue (nothing billed yet)", List.of("POSTED"), "REVERSED", "sd.delivery.reverse_gi", false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("ship_info", "Record carrier and tracking (shown to the customer in the portal)", List.of("POSTED"), "POSTED", SdExt.P_SHIP_INFO, false,
                        List.of(new Field("carrier", "Carrier", Type.TEXT, false), new Field("trackingRef", "Tracking reference", Type.TEXT, false), new Field("expectedArrival", "Expected arrival", Type.DATE, false)))).build();
        DocType bl = DocType.of(MODULE, BILLING, "Billing document").prefix("BL").statuses("DRAFT", "POSTED", "CANCELLED").editable("DRAFT")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.doc("delivery", "Delivery", true, DELIVERY)).field(new Field("docDate", "Billing date", Type.DATE, true))
                .field(new Field("reference", "Reference", Type.TEXT, false))
                .field(new Field("exportSupply", "Export of services: zero-rated supply (blank = as on the order)", Type.BOOL, false)).field(new Field("lutRef", "LUT acknowledgement / ARN reference (blank = as on the order)", Type.TEXT, false))
                .field(new Field("placeOfSupply", "Place of supply: two-digit state code, as entered (printed on the invoice)", Type.TEXT, false))
                .field(Field.enumOf("taxLayout", "Tax layout as entered: INTRA = central + state tax, INTER = integrated tax, NONE = not split", false, "INTRA", "INTER", "NONE"))
                .field(new Field("reverseCharge", "Tax is payable on reverse charge (printed on the invoice)", Type.BOOL, false))
                .line(new Field("sac", "HSN / SAC code of the line (printed)", Type.TEXT, false)).line(new Field("cgstAmount", "Central tax on the line (entered)", Type.MONEY, false))
                .line(new Field("sgstAmount", "State tax on the line (entered)", Type.MONEY, false)).line(new Field("igstAmount", "Integrated tax on the line (entered)", Type.MONEY, false))
                .field(new Field("rate", "Exchange rate for a foreign-currency invoice (rate type M, RBI reference rate of the billing date). Blank = the rate of that date in Master data > Exchange rates", Type.TEXT, false))
                .line(new Field("dlLine", "Delivery line number", Type.NUMBER, true)).line(new Field("qty", "Quantity to bill", Type.QTY, true))
                .line(new Field("taxCode", "Tax code (only when the tax engine is switched on: the tax is then calculated from the configured rules)", Type.TEXT, false))
                .line(new Field("taxAmount", "Tax amount on the line (entered; replaced by the calculation when a tax code is given: approval A-17)", Type.MONEY, false))
                .transition(new Transition("post", "Post to accounting", List.of("DRAFT"), "POSTED", P_BILL_POST))
                .transition(new Transition("cancel", "Cancel (reverse)", List.of("POSTED"), "CANCELLED", P_BILL_CANCEL, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        DocType rt = DocType.of(MODULE, RETURN, "Return (RMA)").prefix("RMA").statuses("DRAFT", "RECEIVED", "CREDITED", "CANCELLED").editable("DRAFT").plant("plant")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.doc("billing", "Billing document of the sale", true, BILLING)).field(new Field("plant", "Plant", Type.PLANT, true))
                .field(new Field("storageLocation", "Storage location for the returned goods", Type.TEXT, true)).field(new Field("docDate", "Return date", Type.DATE, true)).field(new Field("reason", "Reason for the return", Type.TEXT, true))
                .line(new Field("billingLine", "Billing line number", Type.NUMBER, true)).line(new Field("qty", "Quantity returned", Type.QTY, true))
                .transition(new Transition("receive", "Receive goods into stock", List.of("DRAFT"), "RECEIVED", P_RET_RECEIVE))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", P_RET_CANCEL)).build();
        DocType cm = DocType.of(MODULE, CREDIT_MEMO, "Credit memo").prefix("CM").statuses("DRAFT", "POSTED", "CANCELLED").editable("DRAFT")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.doc("returnDoc", "Return (RMA)", true, RETURN)).field(new Field("docDate", "Credit memo date", Type.DATE, true))
                .field(new Field("reference", "Reference", Type.TEXT, false))
                .line(new Field("billingLine", "Billing line number", Type.NUMBER, true)).line(new Field("qty", "Quantity credited", Type.QTY, true))
                .line(new Field("taxCode", "Tax code (only when the tax engine is switched on: the tax is then calculated from the configured rules)", Type.TEXT, false))
                .line(new Field("taxAmount", "Tax amount on the line (entered; replaced by the calculation when a tax code is given: approval A-17)", Type.MONEY, false))
                .transition(new Transition("post", "Post to accounting", List.of("DRAFT"), "POSTED", P_CM_POST))
                .transition(new Transition("cancel", "Cancel (reverse)", List.of("POSTED"), "CANCELLED", P_CM_CANCEL, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        DocType pb = DocType.of(MODULE, PROJBILL, "Project invoice (advance, stage payment, retention)").prefix("PB").statuses("POSTED", "CANCELLED").initial("POSTED").editable().date("docDate").currency("currency").partner("customer", "CUSTOMER")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("customer", "Customer", Type.PARTNER, true)).field(new Field("docDate", "Invoice date", Type.DATE, true)).field(new Field("currency", "Currency", Type.CURRENCY, true))
                .field(new Field("project", "Project", Type.TEXT, false)).field(new Field("plan", "Billing plan", Type.TEXT, false)).field(new Field("kind", "Kind (ADVANCE, STAGE, VARIATION, RETENTION)", Type.TEXT, false)).field(new Field("reference", "Reference", Type.TEXT, false))
                .field(new Field("advanceReference", "Advance invoice recovered by this invoice (the advance was taxed on receipt; this invoice is for the balance)", Type.TEXT, false))
                .field(new Field("retentionBooked", "Retention booked to the retention receivable with this invoice (A-32)", Type.MONEY, false)).build();
        for (Field f : SdA1Types.partnerFields()) { quo = quo.withField(f); so = so.withField(f); }
        for (Field f : SdB2.orderFields()) so = so.withField(f);
        for (DocType.Transition t : SdB2.orderTransitions()) so = so.withTransition(t);
        for (Field f : SdB2.conditionFields()) cond = cond.withField(f);
        for (DocType.Transition t : SdW1.orderTransitions()) so = so.withTransition(t);
        for (Field f : SdW1.conditionFields()) cond = cond.withField(f);
        for (Field f : SdW1.headerFields()) { quo = quo.withField(f); so = so.withField(f); }
        for (Field f : SdW2.salespersonFields()) { quo = quo.withField(f); so = so.withField(f); }
        for (Field f : SdW3.headerFields()) { quo = quo.withField(f); so = so.withField(f); }
        for (Field f : SdW3.orderLineFields()) { quo = quo.withLine(f); so = so.withLine(f); }
        for (Field f : SdW3.deliveryLineFields()) dl = dl.withLine(f);
        for (Field f : SdW4.orderHeaderFields()) so = so.withField(f);
        for (Field f : SdW4.orderLineFields()) { quo = quo.withLine(f); so = so.withLine(f); }
        for (Field f : SdW1.lineFields()) { so = so.withLine(f); if (!f.name().startsWith("line") && !f.name().equals("rejectionReason")) quo = quo.withLine(f); }
        for (Field f : SdB2.lineFields()) { quo = quo.withLine(f); so = so.withLine(f); }
        List<DocType> all = new java.util.ArrayList<>(List.of(cond, quo, so, dl, bl, rt, cm, pb));
        all.addAll(SdExtTypes.docTypes());
        all.addAll(SdRevenueTypes.docTypes());   // A-1301
        all.addAll(SdA1Types.docTypes());
        all.addAll(SdW1.docTypes());
        all.addAll(SdW2.docTypes());
        all.addAll(SdW3.docTypes());
        all.addAll(SdW3b.docTypes());
        for (int i = 0; i < all.size(); i++) if (SdRevenue.SVCINV.equals(all.get(i).kind())) { DocType sv = all.get(i); for (Field f : SdW2.salespersonFields()) sv = sv.withField(f); all.set(i, sv); }
        return all;
    }

    @Override
    public List<RefKind> refKinds() {
        List<RefKind> all = new java.util.ArrayList<>(SdExtTypes.refKinds());
        all.addAll(SdRevenueTypes.refKinds());   // A-1301
        all.addAll(SdA1Types.refKinds());
        all.addAll(SdB1.refKinds());
        all.addAll(SdB2.refKinds());
        all.addAll(SdW1.refKinds());
        all.addAll(SdW2.refKinds());
        all.addAll(SdW3.refKinds());
        all.addAll(SdW4.refKinds());
        all.addAll(coreRefKinds());
        for (int i = 0; i < all.size(); i++) {   // W4: fields added to the customer and material sales data (SD-002, SD-048, SD-060)
            if (SdW1.CUSTOMER_SALES.equals(all.get(i).kind())) all.set(i, SdW4.extend(all.get(i), SdW4.customerSalesFields()));
            else if (SdW1.MATSALES.equals(all.get(i).kind())) all.set(i, SdW4.extend(all.get(i), SdW4.materialSalesFields()));
        }
        return all;
    }

    private List<RefKind> coreRefKinds() {
        return List.of(new RefKind(MODULE, CREDIT_PROFILE, "Customer credit profiles (code = customer number; limit and check mode)",
                List.of(new Field("name", "Customer name (for reference)", Type.TEXT, false), new Field("limit", "Credit limit in the company currency (minor units)", Type.MONEY, true),
                        Field.enumOf("mode", "When the limit is exceeded", true, CREDIT_MODES), new Field("hold", "Customer on credit hold (every order is blocked)", Type.BOOL, false),
                        SdB1.profileFields().get(0), SdB1.profileFields().get(1)), "creditprofile"));
    }
}
