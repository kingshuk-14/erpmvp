package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;

/** Org-scope (ABAC) check: a caller may touch a company code only if it is inside their COMPANY_CODE scope. */
public final class CompanyScope {
    private CompanyScope() {}

    public static String require(String companyCode) {
        if (companyCode == null || companyCode.isBlank()) throw new PlatformException.BadRequest("companyCode is required.");
        return require(CurrentUser.require(), companyCode);
    }

    public static String require(Principal p, String companyCode) {
        if (!p.canAccess(Principal.SCOPE_COMPANY_CODE, companyCode)) {
            throw new PlatformException.Forbidden("You have no access to company code " + companyCode + ".");
        }
        return companyCode;
    }
}
