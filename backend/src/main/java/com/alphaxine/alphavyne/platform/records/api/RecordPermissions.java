package com.alphaxine.alphavyne.platform.records.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Component;

/** Permissions of the generic reference-data screens; per-kind permissions come from each module's {@link RefKind}s. */
@Component
public class RecordPermissions implements PermissionProvider {
    public static final String REFERENCE_READ = "config.reference.read";
    public static final String REFERENCE_UPDATE = "config.reference.update";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(REFERENCE_READ, "Open the module configuration (reference data) screens"),
                new PermissionDef(REFERENCE_UPDATE, "Change module configuration (also needs the module's own config permission)"));
    }

    /** Permission list for a module: every doc type's permissions plus the config permissions of its reference kinds plus extras. */
    public static List<PermissionDef> forModule(DocTypeProvider p, PermissionDef... extra) {
        List<PermissionDef> out = new ArrayList<>();
        Set<String> seen = new TreeSet<>();
        for (DocType t : p.docTypes()) for (PermissionDef d : t.permissions()) if (seen.add(d.code())) out.add(d);
        for (RefKind k : p.refKinds()) {
            if (seen.add(k.readPermission())) out.add(new PermissionDef(k.readPermission(), "View " + k.module() + " configuration (" + k.permissionObject() + ")"));
            if (seen.add(k.updatePermission())) out.add(new PermissionDef(k.updatePermission(), "Change " + k.module() + " configuration (" + k.permissionObject() + ")"));
        }
        for (PermissionDef d : extra) if (seen.add(d.code())) out.add(d);
        return out;
    }
}
