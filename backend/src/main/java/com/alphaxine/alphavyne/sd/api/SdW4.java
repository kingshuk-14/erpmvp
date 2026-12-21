package com.alphaxine.alphavyne.sd.api;

import static com.alphaxine.alphavyne.sd.api.SdDocTypes.MODULE;

import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.ArrayList;
import java.util.List;

/**
 * Wave W4 Sales (second commercial pass): customer sales data beyond W1 (SD-002), item categories (SD-018), per customer and per material delivery rules (SD-048), packing list and shipping label output (SD-052), revenue
 * dimensions passed to the billing posting (SD-060, SD-031) and profitability by characteristics (SD-079). Every switch defaults to off; with all of them off a document, a posting and a report are those of wave W3.
 */
public final class SdW4 {
    private SdW4() {}

    public static final String ITEM_CATEGORY = "ITEM_CATEGORY";
    public static final String[] BEHAVIOURS = {"STANDARD", "FREE_OF_CHARGE", "NON_STOCK"}, PARTIAL_RULES = {"ANY", "COMPLETE"};
    public static final String BEHAVIOUR_FREE = "FREE_OF_CHARGE", BEHAVIOUR_NON_STOCK = "NON_STOCK";

    public static final String CFG_CUSTOMER_DEFAULTS = "sd.w4.customer_defaults", CFG_ITEM_CATEGORIES = "sd.w4.item_categories", CFG_DELIVERY_RULES = "sd.w4.delivery_rules", CFG_PAPERWORK = "sd.w4.shipping_paperwork",
            CFG_BILLING_DIMENSIONS = "sd.w4.billing_dimensions", CFG_PROFITABILITY = "sd.w4.profitability", CFG_DELIVERY_PROPOSAL = "sd.w4.delivery_proposal";

    public static final String P_PROPOSAL = "sd.delivery.proposal", P_PAPERWORK = "sd.delivery.paperwork", P_PROFITABILITY = "sd.profitability.read";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_PROPOSAL, "View the proposal of deliveries: open order lines grouped by ship-to, shipping condition and priority (nothing is created)"),
                new PermissionDef(P_PAPERWORK, "Print the packing list and the shipping labels of a delivery"),
                new PermissionDef(P_PROFITABILITY, "View the profitability analysis of billed sales by characteristics (customer, material, channel, division, month)"));
    }

    /** Header fields of sales orders (SD-002, SD-060, SD-031). */
    public static List<Field> orderHeaderFields() {
        return List.of(new Field("shippingCondition", "Shipping condition (from the customer's sales data when blank and sd.w4.customer_defaults is on)", Type.TEXT, false),
                new Field("deliveryPriority", "Delivery priority, 1 = highest (from the customer's sales data when blank)", Type.NUMBER, false),
                new Field("profitCentre", "Profit centre of the revenue (passed to the billing posting while sd.w4.billing_dimensions is on)", Type.TEXT, false),
                new Field("segment", "Segment of the revenue (passed to the billing posting while sd.w4.billing_dimensions is on)", Type.TEXT, false),
                new Field("project", "Project the order is for (passed to the billing posting while sd.w4.billing_dimensions is on)", Type.TEXT, false),
                new Field("wbs", "WBS element of the project (needs the project)", Type.TEXT, false));
    }

    /** Line field of quotations and orders (SD-018). */
    public static List<Field> orderLineFields() {
        return List.of(Field.ref("itemCategory", "Item category (blank = the item category group of the material's sales data; used while sd.w4.item_categories is on)", false, ITEM_CATEGORY));
    }

    /** Fields added to the customer sales data (SD-002, SD-048). */
    public static List<Field> customerSalesFields() {
        return List.of(new Field("shippingCondition", "Shipping condition (text, copied to a new order while sd.w4.customer_defaults is on)", Type.TEXT, false),
                Field.enumOf("partialDelivery", "Partial-delivery rule: ANY allows partial deliveries, COMPLETE needs every open line on one delivery (used while sd.w4.delivery_rules is on; blank = the company setting)", false, PARTIAL_RULES),
                new Field("orderCombination", "Open orders of this customer may be combined into one delivery (delivery proposal)", Type.BOOL, false),
                new Field("overToleranceBp", "Over-delivery tolerance in basis points of the open quantity (blank = the company setting; used while sd.w4.delivery_rules is on)", Type.NUMBER, false),
                new Field("underToleranceBp", "Under-delivery tolerance in basis points of the open quantity (blank = the company setting)", Type.NUMBER, false));
    }

    /** Fields added to the material sales data (SD-048, SD-060). */
    public static List<Field> materialSalesFields() {
        return List.of(new Field("overToleranceBp", "Over-delivery tolerance of this material in basis points (blank = the customer's, then the company setting)", Type.NUMBER, false),
                new Field("underToleranceBp", "Under-delivery tolerance of this material in basis points", Type.NUMBER, false),
                new Field("revenueGroup", "Revenue group: passed as the material group of the revenue line of the invoice, so that Finance's account determination can separate licence, service and so on (used while sd.w4.billing_dimensions is on)", Type.TEXT, false));
    }

    public static RefKind extend(RefKind k, List<Field> extra) {
        List<Field> all = new ArrayList<>(k.fields());
        for (Field f : extra) if (all.stream().noneMatch(x -> x.name().equals(f.name()))) all.add(f);
        return new RefKind(k.module(), k.kind(), k.label(), all, k.permissionObject());
    }

    public static List<RefKind> refKinds() {
        return List.of(new RefKind(MODULE, ITEM_CATEGORY, "Item categories (SD-018): how a line behaves. FREE_OF_CHARGE prices the line at zero (the list price stays for information) and the goods still leave stock; NON_STOCK is a service or licence line: availability is not checked and the delivery does not touch stock or cost of sales. The code is the item category group of the material's sales data or the code named on the line. Used while sd.w4.item_categories is on. None ship",
                List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("behaviour", "STANDARD, FREE_OF_CHARGE or NON_STOCK", true, BEHAVIOURS)), "itemcategory"));
    }
}
