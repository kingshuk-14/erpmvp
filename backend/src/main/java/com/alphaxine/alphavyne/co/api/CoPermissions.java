package com.alphaxine.alphavyne.co.api;

import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class CoPermissions implements PermissionProvider {
    public static final String MODULE_ACCESS = "co.module.access", ACTUALS_READ = "co.actuals.read", VARIANCE_READ = "co.variance.read", PROFIT_READ = "co.profitability.read", DASH_READ = "co.dashboard.read", FORECAST_READ = "co.forecast.read", DASH_PUBLISH = "co.dashboard.publish";

    @Override
    public List<PermissionDef> permissions() {
        return RecordPermissions.forModule(new CoDocTypes(), new PermissionDef(MODULE_ACCESS, "Open the Controlling module"), new PermissionDef(ACTUALS_READ, "View cost-centre and profit-centre actuals"), new PermissionDef(VARIANCE_READ, "View production variance analysis"), new PermissionDef(PROFIT_READ, "View profitability analysis (contribution margin)"), new PermissionDef(DASH_READ, "View cost-centre variance dashboards"), new PermissionDef(FORECAST_READ, "Run the rolling forecast workbench"), new PermissionDef(DASH_PUBLISH, "Publish or withdraw the layout of a role dashboard (PMO, Delivery Head, Project Manager, Finance); users cannot edit layouts"));
    }
}
