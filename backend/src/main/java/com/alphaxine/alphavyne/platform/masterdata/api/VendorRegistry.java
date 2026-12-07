package com.alphaxine.alphavyne.platform.masterdata.api;

/** Creates vendor business partners on behalf of another module (e.g. sourcing, after a supplier registration is approved). Joins the caller's transaction. */
public interface VendorRegistry {
    /** Creates an ORGANISATION partner with the VENDOR role and returns its number. Validation errors surface as {@code PlatformException.Invalid}. */
    String createVendor(String name, String country, String taxId, String email, String actor);
}
