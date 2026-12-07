package com.alphaxine.alphavyne.mm.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the Materials data-migration importers. They are checked by the migration framework; the importing person also needs the create permission of the document the importer creates. */
@Component
public class MmMigrationPermissions implements PermissionProvider {
    public static final String MATERIAL_PLANT_IMPORT = "mm.material_plant.import";
    public static final String STOCK_OPENING_IMPORT = "mm.stock_opening.import";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(MATERIAL_PLANT_IMPORT, "Import material valuation setups per plant (data migration)"),
                new PermissionDef(STOCK_OPENING_IMPORT, "Import opening stock quantities and values (data migration)"));
    }
}
