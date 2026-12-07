package com.alphaxine.alphavyne.platform.migration.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Generic data-migration permissions; each importer additionally names its own permission (see {@link ImportHandler#permission()}). */
@Component
public class MigrationPermissions implements PermissionProvider {
    public static final String IMPORT_READ = "migration.import.read";
    public static final String IMPORT_STAGE = "migration.import.stage";
    public static final String IMPORT_COMMIT = "migration.import.commit";
    public static final String IMPORT_ROLLBACK = "migration.import.rollback";
    public static final String DEMO_MANAGE = "migration.demo.manage";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(
                new PermissionDef(IMPORT_READ, "View data-migration importers, templates, batches and results"),
                new PermissionDef(IMPORT_STAGE, "Upload a CSV for an importer, map its columns and validate it (nothing is written)"),
                new PermissionDef(IMPORT_COMMIT, "Commit a validated import batch (also needs the importer's own permission)"),
                new PermissionDef(IMPORT_ROLLBACK, "Roll back a committed import batch where the importer allows it"),
                new PermissionDef(DEMO_MANAGE, "Load or remove the fictional DEMO data set (sandbox environments only)"));
    }
}
