package com.alphaxine.alphavyne.sd.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** The customer portal permissions (SD-009, CRM-007): held by the external role CUSTOMER_PORTAL only. */
@Component
public class SdPortalPermissions implements PermissionProvider {
    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(SdExt.PORTAL_ACCESS, "Open the customer portal (external customers only)"), new PermissionDef(SdExt.PORTAL_ORDERS, "Portal: see own orders, deliveries with tracking and invoices"),
                new PermissionDef(SdExt.PORTAL_ACCOUNT, "Portal: see own account status (open balance, invoices and their payment status)"), new PermissionDef(SdExt.PORTAL_TICKETS, "Portal: raise and follow own service tickets"));
    }
}
