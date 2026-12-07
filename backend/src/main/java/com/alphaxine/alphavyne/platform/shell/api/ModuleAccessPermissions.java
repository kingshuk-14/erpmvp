package com.alphaxine.alphavyne.platform.shell.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Launcher-tile permissions of the modules that have no screens or APIs yet (planned modules). Built modules declare their own
 * {@code <module>.module.access} next to their document permissions. Granting one of these only shows a tile that explains the module is not built.
 */
@Component
public class ModuleAccessPermissions implements PermissionProvider {
    /** id, name, one-line scope (from the PRD), launcher order. */
    public static final List<String[]> PLANNED = List.of(
            new String[] {"ewm", "Extended Warehouse (EWM)", "Advanced warehouse processes beyond basic WM", "140"},
            new String[] {"tm", "Transportation (TM)", "Freight orders, carriers, routes and freight settlement", "150"});

    @Override
    public List<PermissionDef> permissions() {
        return PLANNED.stream().map(p -> new PermissionDef(p[0] + ".module.access", "Open the " + p[1] + " tile (planned module, not built yet)")).toList();
    }
}
