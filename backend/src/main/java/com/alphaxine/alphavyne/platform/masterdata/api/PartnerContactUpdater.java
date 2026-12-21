package com.alphaxine.alphavyne.platform.masterdata.api;

/** Changes one contact field of a business partner on behalf of another module (Sourcing, when a supplier change request is approved). Joins the caller's transaction. */
public interface PartnerContactUpdater {
    /** @param field one of name, email, phone. Anything else is refused with {@code PlatformException.Invalid}; bank and tax data are never changed through here. */
    void updateContact(String partner, String field, String value, String actor);
}
