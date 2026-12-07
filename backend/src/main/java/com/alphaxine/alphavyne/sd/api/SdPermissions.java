package com.alphaxine.alphavyne.sd.api;

import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class SdPermissions implements PermissionProvider {
    public static final String MODULE_ACCESS = "sd.module.access";
    public static final String PRICE_READ = "sd.pricing.read";
    public static final String CREDIT_READ = "sd.credit.read";
    public static final String OPEN_ORDERS_READ = "sd.openorders.read", ATP_READ = "sd.atp.read";

    @Override
    public List<PermissionDef> permissions() {
        return RecordPermissions.forModule(new SdDocTypes(), new PermissionDef(MODULE_ACCESS, "Open the Sales module"), new PermissionDef(PRICE_READ, "Run the price simulation (conditions applied to a material and quantity)"),
                new PermissionDef(CREDIT_READ, "View a customer's credit exposure"), new PermissionDef(OPEN_ORDERS_READ, "View open order and delivery backlog"), new PermissionDef(ATP_READ, "Run an availability-to-promise check"));
    }
}
