package com.alphaxine.alphavyne.sd.api;

import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Wave B2 Sales: reason codes and billing / delivery blocks (SD-020, SD-056), the billing due list, collective billing run and pro forma (SD-055, SD-056), and the pricing extras (SD-034, SD-035, SD-037, SD-038, SD-039).
 * Every switch defaults to OFF: with them off, documents, prices and billing are exactly those of wave B1.
 */
public final class SdB2 {
    private SdB2() {}

    public static final String REASON = "SD_REASON", CUSTOMER_GROUP = "SD_CUSTOMER_GROUP";
    public static final String[] REASON_KINDS = {"CANCELLATION", "BILLING_BLOCK", "DELIVERY_BLOCK", "REJECTION"};
    public static final String[] CONDITION_TYPES_EXTRA = {"MIN_PRICE"};

    public static final String CFG_BLOCKS = "sd.blocks.enabled", CFG_REASONS_REQUIRED = "sd.reasons.required", CFG_RUN_POST = "sd.billing.run_post", CFG_RUN_MAX = "sd.billing.run_max_documents",
            CFG_PRICE_GROUPS = "sd.pricing.groups_enabled", CFG_VALUE_SCALES = "sd.pricing.value_scales_enabled", CFG_ROUNDING = "sd.pricing.rounding_enabled", CFG_MANUAL = "sd.pricing.manual_conditions_enabled",
            CFG_MANUAL_MAX_DISCOUNT_BP = "sd.pricing.manual_max_discount_bp";

    public static final String P_DUE_LIST = "sd.billingduelist.read", P_RUN = "sd.billingrun.execute", P_PROFORMA = "sd.proforma.print", P_MASS_CHANGE = "sd.condition.masschange", P_MANUAL = "sd.order.manual_condition",
            P_BLOCK_BILLING = "sd.order.block_billing", P_BLOCK_DELIVERY = "sd.order.block_delivery";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_DUE_LIST, "View the billing due list: delivered and not yet billed"), new PermissionDef(P_RUN, "Run collective billing from the due list (creates, and when configured posts, the invoices)"),
                new PermissionDef(P_PROFORMA, "View and download the pro forma invoice of a delivery"), new PermissionDef(P_MASS_CHANGE, "Change prices of many pricing conditions at once (new conditions from a date; nothing is overwritten)"),
                new PermissionDef(P_MANUAL, "Type a manual discount or surcharge on a sales document line (sd.pricing.manual_conditions_enabled)"));
    }

    public static List<RefKind> refKinds() {
        return List.of(new RefKind(SdDocTypes.MODULE, REASON, "Reason codes (SD-020): why an order was cancelled, or why billing or delivery of an order is blocked. Required when sd.reasons.required is on; none ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("reasonKind", "Used for", true, REASON_KINDS)), "sdreason"),
                new RefKind(SdDocTypes.MODULE, CUSTOMER_GROUP, "Customer price groups (SD-035): the code is the customer number and the group is a short name that pricing conditions can name. Used when sd.pricing.groups_enabled is on; none ship",
                        List.of(new Field("group", "Price group (for example GOLD, PARTNER)", Type.TEXT, true)), "customergroup"));
    }

    public static List<Field> orderFields() {
        return List.of(Field.ref("billingBlock", "Billing block reason (set by the block action)", false, REASON), Field.ref("deliveryBlock", "Delivery block reason (set by the block action)", false, REASON));
    }

    public static List<Field> cancelParams() { return List.of(Field.ref("reasonCode", "Reason code (required while sd.reasons.required is on)", false, REASON)); }

    public static List<Transition> orderTransitions() {
        List<String> live = List.of("OPEN", "PARTIALLY_DELIVERED", "DELIVERED");
        return List.of(new Transition("block_billing", "Block billing", live, null, P_BLOCK_BILLING, false, List.of(Field.ref("reasonCode", "Reason code (required while sd.reasons.required is on)", false, REASON))),
                new Transition("release_billing", "Release billing block", live, null, P_BLOCK_BILLING),
                new Transition("block_delivery", "Block delivery", live, null, P_BLOCK_DELIVERY, false, List.of(Field.ref("reasonCode", "Reason code (required while sd.reasons.required is on)", false, REASON))),
                new Transition("release_delivery", "Release delivery block", live, null, P_BLOCK_DELIVERY));
    }

    /** Extra fields of a pricing condition: a value scale, rounding, the customer price group. */
    public static List<Field> conditionFields() {
        return List.of(new Field("minValue", "Value scale: applies from this line value (list price x quantity, minor units); blank = a quantity scale or none", Type.NUMBER, false),
                new Field("customerGroup", "Customer price group (blank = all); the customer's group is set in the SD_CUSTOMER_GROUP reference data", Type.TEXT, false),
                new Field("roundTo", "Round the net unit price to a multiple of this (minor units, price conditions only); blank = no rounding", Type.NUMBER, false));
    }

    /** Extra line fields of quotation and order lines: a manual discount and a manual surcharge on top of the conditions. */
    public static List<Field> lineFields() {
        return List.of(new Field("manualDiscountBp", "Manual discount in basis points of the net price (needs sd.order.manual_condition)", Type.NUMBER, false),
                new Field("manualSurcharge", "Manual surcharge per unit (minor units; needs sd.order.manual_condition)", Type.MONEY, false));
    }
}
