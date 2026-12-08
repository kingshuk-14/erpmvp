package com.alphaxine.alphavyne.fi.api;

/**
 * Names for the jurisdiction-neutral tax structure (FI-008, FI-009, MM-012, MM-013, SD-005, SD-006). Structure and configuration only: tax codes and tax rules
 * are reference data the customer enters (empty by default; no rate, slab, code list or format ships with the product; approvals A-03, A-04, A-17, A-700).
 */
public final class FiTax {
    private FiTax() {}

    /** Reference kinds (Admin Console > Reference data). */
    public static final String TAX_CODE = "TAX_CODE", TAX_RULE = "TAX_RULE";
    /** Documents: a recorded request to an external tax service, and an inbound tax document captured by hand for reconciliation. */
    public static final String TAXREQ = "TAXREQ", TAXINBOUND = "TAXINBOUND";

    /** Directions of a tax code. */
    public static final String INPUT = "INPUT", OUTPUT = "OUTPUT", BOTH = "BOTH";
    /** Provider kinds (the three SPIs). */
    public static final String KIND_EINVOICE = "EINVOICE", KIND_EWAYBILL = "EWAYBILL", KIND_RETURN_FILING = "RETURN_FILING";
    public static final String[] KINDS = {KIND_EINVOICE, KIND_EWAYBILL, KIND_RETURN_FILING};
    /** Delivery outcomes of a provider request. Nothing is ever SENT by the shipped stubs. NOT_CONFIGURED (WP-16): the installed adapter is a placeholder, so the service is not connected at all. */
    public static final String NOT_TRANSMITTED = "NOT_TRANSMITTED", SENT = "SENT", FAILED = "FAILED", NOT_CONFIGURED = "NOT_CONFIGURED";

    public static final String P_TAX_READ = "fi.tax.read", P_TAX_CALCULATE = "fi.tax.calculate";
    public static final String P_TAXREQ_RETRY = "fi.taxreq.retry";
    public static final String P_TAXINBOUND_RECONCILE = "fi.taxinbound.reconcile", P_TAXINBOUND_MATCH = "fi.taxinbound.match", P_TAXINBOUND_WAIVE = "fi.taxinbound.waive";

    /** Settings (Admin Console > Configuration). */
    public static final String CFG_ENGINE = "fi.tax.engine_enabled", CFG_ROUNDING = "fi.tax.rounding", CFG_TRANSMISSION = "fi.tax.transmission_enabled", CFG_RECON_TOLERANCE = "fi.tax.recon_tolerance_minor";
}
