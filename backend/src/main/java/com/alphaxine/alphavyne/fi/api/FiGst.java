package com.alphaxine.alphavyne.fi.api;

/**
 * Wave A2 GST determination (approval A-1303, Chairman 2026-12-09): names of the reference kinds, configuration keys and permissions. NOTHING statutory ships: no rate, HSN/SAC code,
 * state code, place-of-supply rule, reverse-charge rule or credit rule is in code or in a seed; all of it is configuration the customer or the tax adviser loads. The engine is OFF by
 * default (tax.gst.enabled) and fails closed until the rules are signed (tax.rules_signed with tax.rules_signed_by and tax.rules_signed_on).
 * e-invoice (IRN/QR), e-way bill and returns are Phase 2 and are NOT built; see {@link GstApi#PHASE2_NOTE}.
 */
public final class FiGst {
    private FiGst() {}

    // reference kinds (fi.record kind = "ref." + name)
    public static final String GST_STATE = "GST_STATE", GST_REGISTRATION = "GST_REGISTRATION", GST_PARTY = "GST_PARTY", GST_HSN = "GST_HSN", GST_HSN_TAX = "GST_HSN_TAX",
            GST_ITEM = "GST_ITEM", GST_POS_RULE = "GST_POS_RULE", GST_RCM_RULE = "GST_RCM_RULE", GST_ITC_RULE = "GST_ITC_RULE";
    /** The tax register (one record per document line and tax component); written by the engine only, never by a user. */
    public static final String GSTREG = "GSTREG";

    // configuration keys
    public static final String CFG_ENABLED = "tax.gst.enabled", CFG_SIGNED = "tax.rules_signed", CFG_SIGNED_BY = "tax.rules_signed_by", CFG_SIGNED_ON = "tax.rules_signed_on",
            CFG_ROUND_SCOPE = "tax.gst.rounding_scope", CFG_ROUND_UNIT = "tax.gst.rounding_unit_minor", CFG_ITC_DEFAULT = "tax.itc.default_status";

    // scopes the engine itself knows: same state / other state. A place-of-supply rule may name any other scope label; a tax rule's appliesTo is compared with the scope.
    public static final String INTRA = "INTRA", INTER = "INTER";
    public static final String LINE = "LINE", DOCUMENT = "DOCUMENT";
    public static final String ELIGIBLE = "ELIGIBLE", INELIGIBLE = "INELIGIBLE", BLOCKED = "BLOCKED";
    // place basis values of a place-of-supply rule
    public static final String B_SUPPLIER = "SUPPLIER_STATE", B_RECIPIENT = "RECIPIENT_STATE", B_SHIPTO = "SHIP_TO_STATE", B_FIXED = "FIXED", B_TYPED = "TYPED";

    // permissions
    public static final String P_GST_READ = "fi.gst.read", P_GST_DETERMINE = "fi.gst.determine", P_GST_REPORT = "fi.gstreport.read";

    /** The component name of the posting template line that carries the reverse-charge liability (migration fi V28). */
    public static final String RCM_COMPONENT = "RCM_TAX";
}
