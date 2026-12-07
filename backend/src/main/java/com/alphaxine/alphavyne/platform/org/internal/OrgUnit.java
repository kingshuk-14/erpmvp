package com.alphaxine.alphavyne.platform.org.internal;

/**
 * One organisation unit. {@code key} is the code, except for storage locations where it is "PLANT:CODE".
 * {@code parentCode}: company code for plant / cost centre / profit centre, plant for storage location.
 * {@code companyCode} is always the owning company code. country / currency apply to company codes and plants.
 */
public record OrgUnit(OrgUnitType type, String key, String code, String name, String parentCode, String companyCode,
                      String country, String currency, boolean active) {
    public static String keyOf(OrgUnitType type, String parent, String code) {
        return type == OrgUnitType.STORAGE_LOCATION ? parent + ":" + code : code;
    }
}
