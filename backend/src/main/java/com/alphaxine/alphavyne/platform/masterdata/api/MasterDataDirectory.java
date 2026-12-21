package com.alphaxine.alphavyne.platform.masterdata.api;

import java.util.Optional;

/** Read access to shared master data for other modules: they store the key, never a copy of the data. */
public interface MasterDataDirectory {
    boolean currencyExists(String code);

    /** Minor-unit exponent of an active currency (2 for INR), if it exists. */
    Optional<Integer> currencyMinorUnits(String code);

    boolean uomExists(String code);

    boolean businessPartnerExists(String number);

    boolean materialExists(String number);

    /** Base unit of measure of an active material; empty if it does not exist. Test doubles may return empty. */
    default Optional<String> materialBaseUom(String number) { return Optional.empty(); }

    /** True if the active partner exists and has the role (CUSTOMER, VENDOR, EMPLOYEE, BANK). */
    boolean businessPartnerHasRole(String number, String role);

    /** Printable details of a partner (for documents): empty if it does not exist. Test doubles may return empty. */
    default Optional<PartnerCard> partnerCard(String number) { return Optional.empty(); }

    /** Description of a material, for documents; empty if unknown. */
    default Optional<String> materialDescription(String number) { return Optional.empty(); }

    /** Name, tax ID, address, e-mail and phone as typed on the business partner; blank parts are null. */
    record PartnerCard(String number, String name, String taxId, String country, String city, String address, String email, String phone) {}
}
