package com.alphaxine.alphavyne.fi.api;

/**
 * Hand-off point to an external tax service (e-invoice registration portal through a GSP, e-way bill portal, return-filing portal). A request is ALWAYS recorded as a TAXREQ document first;
 * the adapter is offered it only if {@code fi.tax.transmission_enabled} is on (default off: default-deny). The shipped adapters are stubs that transmit nothing and open no connection.
 * A real adapter is a new implementation chosen after the specification, credentials and sign-off named in approvals A-03, A-17 and A-700 exist (rules B1, B2, B8).
 * The {@code summary} is an internal, neutral description of the business document; it is NOT any statutory payload or schema.
 */
public interface TaxProvider {
    /** One of {@link FiTax#KINDS}. */
    String kind();

    String name();

    Result submit(Request request);

    /** WP-16: false for a placeholder adapter that is connected to nothing; the request then ends NOT_CONFIGURED (never a reference number) and the result names {@link #missingApprovals()}. */
    default boolean configured() { return true; }

    /** Approval ids that must be decided before a real adapter exists (shown with the NOT_CONFIGURED state). */
    default String missingApprovals() { return ""; }

    record Request(String requestNumber, String kind, String operation, String companyCode, String relatedKind, String relatedNumber, String note) {}

    /** @param transmitted true only if the external service accepted the request; {@code reference} is that service's id for it. */
    record Result(boolean transmitted, String reference, String detail) {}
}
