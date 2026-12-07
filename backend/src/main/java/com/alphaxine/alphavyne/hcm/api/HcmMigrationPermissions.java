package com.alphaxine.alphavyne.hcm.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permission of the employee data-migration importer (checked by the migration framework; the importing person also needs hcm.employee.create). */
@Component
public class HcmMigrationPermissions implements PermissionProvider {
    public static final String EMPLOYEE_IMPORT = "hcm.employee.import";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(EMPLOYEE_IMPORT, "Import employee master records (data migration)"));
    }
}
