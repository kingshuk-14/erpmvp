package com.alphaxine.alphavyne.fi.api;

/** Business events published by Finance (posting templates configured in the Admin Console). */
public final class BusinessEvents {
    private BusinessEvents() {}

    public static final String GR_FOR_PO = "GR_FOR_PO";
    /** Service receipt against a purchase order: expense by service type, GR/IR accrual (WP-05). */
    public static final String GR_SERVICE = "GR_SERVICE";
    /** A-764: a service receipt with no service type; posts to the SERVICE_SUSPENSE key, which has no default account. */
    public static final String GR_SERVICE_SUSPENSE = "GR_SERVICE_SUSPENSE";
    public static final String INVOICE_RECEIPT = "INVOICE_RECEIPT";
    public static final String SALES_BILLING = "SALES_BILLING";
    public static final String VENDOR_PAYMENT = "VENDOR_PAYMENT";
    public static final String CUSTOMER_RECEIPT = "CUSTOMER_RECEIPT";
    public static final String DEPRECIATION_RUN = "DEPRECIATION_RUN";
    public static final String ASSET_ACQUISITION = "ASSET_ACQUISITION";
    public static final String ASSET_DISPOSAL = "ASSET_DISPOSAL";
    public static final String ASSET_REVALUATION = "ASSET_REVALUATION";
    public static final String GI_DELIVERY = "GI_DELIVERY";
    public static final String GI_COST_OBJECT = "GI_COST_OBJECT";
    public static final String INVENTORY_ADJUSTMENT = "INVENTORY_ADJUSTMENT";
    public static final String PAYROLL_POSTING = "PAYROLL_POSTING";
    public static final String PRODUCTION_ORDER_SETTLEMENT = "PRODUCTION_ORDER_SETTLEMENT";
    public static final String SALES_CREDIT_MEMO = "SALES_CREDIT_MEMO";
    public static final String GI_RETURN_DELIVERY = "GI_RETURN_DELIVERY";
    public static final String GI_PRODUCTION = "GI_PRODUCTION";
    public static final String PRODUCTION_ACTIVITY = "PRODUCTION_ACTIVITY";
    public static final String GR_PRODUCTION = "GR_PRODUCTION";
    public static final String PRODUCTION_VARIANCE = "PRODUCTION_VARIANCE";
    /** A-32: project stage invoice that holds retention as a separate receivable, and the later release of that retention. */
    public static final String PROJECT_STAGE_BILLING = "PROJECT_STAGE_BILLING", PROJECT_RETENTION_RELEASE = "PROJECT_RETENTION_RELEASE";

    /** FI-081: a small difference on a customer receipt written off, and a bank charge that the payer deducted. */
    public static final String PAYMENT_DIFFERENCE_WRITEOFF = "PAYMENT_DIFFERENCE_WRITEOFF", BANK_CHARGE_DEDUCTION = "BANK_CHARGE_DEDUCTION";

    /** Document type under which FI documents appear in the document flow; id = "&lt;company&gt;:&lt;number&gt;". */
    public static final String FI_DOCUMENT = "FI_DOC";

    public static String fiDocumentId(String companyCode, String number) { return companyCode + ":" + number; }
}
