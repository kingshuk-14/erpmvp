package com.alphaxine.alphavyne.pm.api;

import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class PmPermissions implements PermissionProvider {
    public static final String MODULE_ACCESS = "pm.module.access", COSTS_READ = "pm.costs.read";

    @Override
    public List<PermissionDef> permissions() {
        return RecordPermissions.forModule(new PmDocTypes(), new PermissionDef(MODULE_ACCESS, "Open the Plant Maintenance module"), new PermissionDef(COSTS_READ, "View maintenance cost and breakdown figures per equipment"),
                new PermissionDef(PmDocTypes.P_FLOW, "Generate due maintenance orders and raise orders from notifications"),
                new PermissionDef(PmDocTypes.P_CAL_READ, "View the calibration schedule of instruments"), new PermissionDef(PmDocTypes.P_COMPLIANCE_READ, "View statutory and safety inspection compliance"),
                new PermissionDef(PmDocTypes.P_RELIABILITY_READ, "View MTBF, MTTR and availability per equipment"),
                new PermissionDef(PmDocTypes.P_SENSOR_INGEST, "Push sensor readings (integration accounts) and trigger predictive alerts"), new PermissionDef(PmDocTypes.P_PREDICTIVE_READ, "View sensor status, trends and failure predictions"),
                new PermissionDef(PmDocTypes.P_SPARES_READ, "View the spare-parts requirement of maintenance and the digital-twin scoping"),
                new PermissionDef(PmDocTypes.P_FROM_TEMPLATE, "Create equipment and its first maintenance plan from an equipment template"), new PermissionDef(PmDocTypes.P_SCHEDULE_READ, "View the preview of coming preventive-maintenance calls and the functional-location tree"),
                new PermissionDef(PmDocTypes.P_SENSOR_ROLLUP, "Run the sensor readings roll-up into daily aggregates"), new PermissionDef(PmDocTypes.P_SPARES_REORDER, "Create the spare-parts requisition automatically (scheduled job)"));
    }
}
