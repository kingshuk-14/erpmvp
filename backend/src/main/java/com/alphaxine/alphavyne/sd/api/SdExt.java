package com.alphaxine.alphavyne.sd.api;

/** Names of the later sales documents: contracts (SD-003), customer portal (SD-009), quote costing (SD-010), export compliance (SD-011). */
public final class SdExt {
    private SdExt() {}

    public static final String CONTRACT = "CONTRACT", CUSTACCT = "CUSTACCT", SUBSCRIPTION = "SUBSCRIPTION";
    public static final String[] FREQUENCIES = {"MONTHLY", "QUARTERLY", "HALF_YEARLY", "ANNUAL"};
    public static final String P_SUB_ACTIVATE = "sd.subscription.activate", P_SUB_BILL = "sd.subscription.bill", P_SUB_SUSPEND = "sd.subscription.suspend", P_SUB_END = "sd.subscription.end", P_SUB_CANCEL = "sd.subscription.cancel";
    /** The customer portal: a role of its own that holds nothing but these (no internal role holds them). */
    public static final String PORTAL_ACCESS = "sd.portal.access", PORTAL_ORDERS = "sd.portal.orders", PORTAL_ACCOUNT = "sd.portal.account", PORTAL_TICKETS = "sd.portal.tickets";
    public static final String EXPORT_RESTRICTION = "EXPORT_RESTRICTION", P_EXPORT_RELEASE = "sd.order.export_release";
    public static final String P_ACCT_MANAGE = "sd.custacct.manage", P_SHIP_INFO = "sd.delivery.ship_info";
    public static final String[] CONTRACT_KINDS = {"QUANTITY", "VALUE"};
    public static final String P_CONTRACT_ACTIVATE = "sd.contract.activate", P_CONTRACT_CLOSE = "sd.contract.close", P_CONTRACT_CANCEL = "sd.contract.cancel";
    /** Contract statuses whose call-offs count against the target. */
    public static final java.util.List<String> CALLED_OFF_STATUSES = java.util.List.of("OPEN", "PARTIALLY_DELIVERED", "DELIVERED", "CLOSED");
}
