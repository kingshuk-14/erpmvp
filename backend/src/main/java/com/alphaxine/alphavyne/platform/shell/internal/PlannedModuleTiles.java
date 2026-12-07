package com.alphaxine.alphavyne.platform.shell.internal;

import com.alphaxine.alphavyne.platform.shell.api.ModuleAccessPermissions;
import com.alphaxine.alphavyne.platform.shell.api.ModuleDescriptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Launcher tiles for the modules of the PRD that are not built yet; each opens a page that says so (and does not pretend to work). */
@Configuration
public class PlannedModuleTiles {
    private static ModuleDescriptor tile(String id) {
        String[] p = ModuleAccessPermissions.PLANNED.stream().filter(x -> x[0].equals(id)).findFirst().orElseThrow();
        return new ModuleDescriptor(id, p[1], "PLANNED, not built yet. " + p[2], "/planned/" + id, id + ".module.access", Integer.parseInt(p[3]));
    }

    @Bean public ModuleDescriptor ewmModule() { return tile("ewm"); }
    @Bean public ModuleDescriptor tmModule() { return tile("tm"); }
}
