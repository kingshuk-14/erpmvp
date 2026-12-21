package com.alphaxine.alphavyne.platform.masterdata.api;

/** Creates customer business partners on behalf of another module (CRM, when a lead is converted into an account). Joins the caller's transaction. */
public interface PartnerRegistry {
    /** Creates an ORGANISATION partner with the CUSTOMER role and returns its number. Validation errors surface as {@code PlatformException.Invalid}. */
    String createCustomer(String name, String country, String email, String phone, String actor);
}
