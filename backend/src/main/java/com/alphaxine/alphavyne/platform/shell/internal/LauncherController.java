package com.alphaxine.alphavyne.platform.shell.internal;

import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequireAuthenticated;
import com.alphaxine.alphavyne.platform.shell.api.ModuleDescriptor;
import java.util.Comparator;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The launcher shows only the modules the signed-in user is allowed to open (like a Fiori launchpad). */
@RestController
@RequestMapping("/api/platform")
public class LauncherController {
    private final List<ModuleDescriptor> modules;

    public LauncherController(List<ModuleDescriptor> modules) { this.modules = modules; }

    @GetMapping("/modules")
    @RequireAuthenticated
    public List<ModuleDescriptor> modules() { return visibleTo(CurrentUser.require()); }

    List<ModuleDescriptor> visibleTo(Principal p) {
        return modules.stream().filter(m -> p.has(m.requiredPermission()))
                .sorted(Comparator.comparingInt(ModuleDescriptor::order)).toList();
    }
}
