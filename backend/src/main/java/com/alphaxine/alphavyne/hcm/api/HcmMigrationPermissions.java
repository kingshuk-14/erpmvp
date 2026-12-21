package com.alphaxine.alphavyne.hcm.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permission of the employee data-migration importer (checked by the migration framework; the importing person also needs hcm.employee.create). */
@Component
public class HcmMigrationPermissions implements PermissionProvider {
    public static final String EMPLOYEE_IMPORT = "hcm.employee.import", LEAVE_BALANCE_IMPORT = "hcm.leavebalance.import", HOLIDAY_IMPORT = "hcm.holiday.import",
            EMPLOYEE_UPDATE_IMPORT = "hcm.employeeupdate.import", ATTENDANCE_IMPORT = "hcm.attendance.import", ORGUNIT_IMPORT = "hcm.orgunit.import", ASSET_IMPORT = "hcm.empasset.import";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(EMPLOYEE_IMPORT, "Import employee master records (data migration)"),
                new PermissionDef(LEAVE_BALANCE_IMPORT, "Import opening leave balances and leave already taken (data migration; the importing person also needs hcm.leaveadjustment.create and .apply)"),
                new PermissionDef(EMPLOYEE_UPDATE_IMPORT, "Import employee data updates in bulk (data migration, HCM-020; also needs hcm.employee.masschange)"),
                new PermissionDef(ATTENDANCE_IMPORT, "Import attendance records (HCM-050; the importing person also needs hcm.attendance.create)"),
                new PermissionDef(ORGUNIT_IMPORT, "Import organisation units (HCM-026; the importing person also needs hcm.orgunit.create)"),
                new PermissionDef(ASSET_IMPORT, "Import issued assets (HCM-125; the importing person also needs hcm.empasset.create)"),
                new PermissionDef(HOLIDAY_IMPORT, "Import holidays (data migration; the importing person also needs hcm.module.access and the configuration update permission)"));
    }
}
