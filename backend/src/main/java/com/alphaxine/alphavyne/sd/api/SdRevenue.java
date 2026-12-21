package com.alphaxine.alphavyne.sd.api;

/** Wave A2 (A-1301): service billing without delivery, credit and debit memo requests. Names of documents, reference kinds, configuration keys and permissions. Every switch defaults to OFF. */
public final class SdRevenue {
    private SdRevenue() {}

    public static final String SVCINV = "SVCINV", BILLREQ = "BILLREQ", MEMO_REASON = "MEMO_REASON", BILLSRC = "BILLSRC";
    public static final String CFG_SERVICE_BILLING = "sd.service_billing.enabled", CFG_MEMO_REQUEST = "sd.memo_request.enabled", CFG_SELF_APPROVAL = "sd.memo_request.allow_self_approval";
    public static final String P_SVC_POST = "sd.svcinv.post", P_SVC_DISCARD = "sd.svcinv.discard", P_SVC_CANCEL = "sd.svcinv.cancel", P_SVC_RECON = "sd.svcinv.reconcile";
    public static final String P_REQ_SUBMIT = "sd.billreq.submit", P_REQ_APPROVE = "sd.billreq.approve", P_REQ_RELEASE = "sd.billreq.release", P_REQ_CANCEL = "sd.billreq.cancel";
    /** Source key marker statuses. */
    public static final String HELD = "HELD", BILLED = "BILLED", RELEASED = "RELEASED";
    public static final String SOURCE_SVC = "SD_SVCINV", SOURCE_MEMO = "SD_BILLREQ";
}
