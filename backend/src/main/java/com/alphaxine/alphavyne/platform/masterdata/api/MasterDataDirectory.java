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
}
