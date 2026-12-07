package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the later finance functions that are not document types: the treasury cash position and forecast (FI-011). */
@Component
public class FiExtPermissions implements PermissionProvider {
    @Override
    public List<PermissionDef> permissions() { return List.of(new PermissionDef(FiExt.TREASURY_READ, "View the treasury cash position and cash forecast"),
            new PermissionDef(FiTax.P_TAX_READ, "View the tax engine status and configuration check"), new PermissionDef(FiTax.P_TAX_CALCULATE, "Preview a tax calculation from the configured rules")); }
}
