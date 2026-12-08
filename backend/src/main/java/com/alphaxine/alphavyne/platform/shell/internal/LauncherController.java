package com.alphaxine.alphavyne.platform.shell.internal;

import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequireAuthenticated;
import com.alphaxine.alphavyne.platform.shell.api.ModuleDescriptor;
import com.alphaxine.alphavyne.platform.shell.api.ParkedModules;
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
    private final ParkedModules parked;

    public LauncherController(List<ModuleDescriptor> modules, ParkedModules parked) { this.modules = modules; this.parked = parked; }

    /** Parked modules (configuration {@code alphavyne.module.parked}) and the banner text; presentation only. */
    public record ParkedView(List<String> modules, String message, List<String> hiddenNavigation) {}

    @GetMapping("/parked-modules")
    @RequireAuthenticated
    public ParkedView parkedModules() { return new ParkedView(parked.ids(), parked.message(), parked.hiddenNavigation()); }

    @GetMapping("/modules")
    @RequireAuthenticated
    public List<ModuleDescriptor> modules() { return visibleTo(CurrentUser.require()); }

    List<ModuleDescriptor> visibleTo(Principal p) {
        return modules.stream().filter(m -> p.has(m.requiredPermission())).filter(m -> !parked.isHidden(m.id()))
                .sorted(Comparator.comparingInt(ModuleDescriptor::order)).toList();
    }
}
