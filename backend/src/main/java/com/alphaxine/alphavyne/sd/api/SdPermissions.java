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
    public static final String BILLING_PRINT = "sd.billing.print";
    public static final String OPEN_ORDERS_READ = "sd.openorders.read", ATP_READ = "sd.atp.read";

    @Override
    public List<PermissionDef> permissions() {
        List<PermissionDef> base = RecordPermissions.forModule(new SdDocTypes(), new PermissionDef(MODULE_ACCESS, "Open the Sales module"), new PermissionDef(PRICE_READ, "Run the price simulation (conditions applied to a material and quantity)"),
                new PermissionDef(CREDIT_READ, "View a customer's credit exposure"), new PermissionDef(BILLING_PRINT, "Download the invoice PDF of a posted billing document"), new PermissionDef(OPEN_ORDERS_READ, "View open order and delivery backlog"), new PermissionDef(ATP_READ, "Run an availability-to-promise check"));
        java.util.Set<String> have = new java.util.HashSet<>();
        base.forEach(d -> have.add(d.code()));
        List<PermissionDef> out = new java.util.ArrayList<>(base);
        for (PermissionDef d : SdA1Types.permissions()) if (have.add(d.code())) out.add(d);
        for (PermissionDef d : SdB1.permissions()) if (have.add(d.code())) out.add(d);
        for (PermissionDef d : SdB2.permissions()) if (have.add(d.code())) out.add(d);
        for (PermissionDef d : SdW1.permissions()) if (have.add(d.code())) out.add(d);
        return out;
    }
}
