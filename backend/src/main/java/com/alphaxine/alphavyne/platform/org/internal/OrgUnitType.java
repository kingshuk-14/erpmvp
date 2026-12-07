package com.alphaxine.alphavyne.platform.org.internal;

import java.util.Locale;

public enum OrgUnitType {
    COMPANY_CODE, PLANT, STORAGE_LOCATION, COST_CENTRE, PROFIT_CENTRE;

    public static OrgUnitType parse(String s) {
        if (s == null) return null;
        try { return valueOf(s.trim().toUpperCase(Locale.ROOT).replace('-', '_')); }
        catch (IllegalArgumentException e) { return null; }
    }
}
