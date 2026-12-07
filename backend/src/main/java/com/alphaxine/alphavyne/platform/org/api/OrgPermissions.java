package com.alphaxine.alphavyne.platform.org.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class OrgPermissions implements PermissionProvider {
    public static final String UNIT_READ = "org.unit.read";
    public static final String UNIT_CREATE = "org.unit.create";
    public static final String UNIT_UPDATE = "org.unit.update";
    public static final String UNIT_IMPORT = "org.unit.import";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(
                new PermissionDef(UNIT_READ, "View organisation units (company codes, plants, storage locations, cost and profit centres) within the user's org scope"),
                new PermissionDef(UNIT_CREATE, "Create organisation units within the user's org scope"),
                new PermissionDef(UNIT_UPDATE, "Change or deactivate organisation units within the user's org scope"),
                new PermissionDef(UNIT_IMPORT, "Data migration: import organisation units and cost centres from a CSV (also needs migration.import.*)"));
    }
}
