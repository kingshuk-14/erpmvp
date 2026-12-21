package com.alphaxine.alphavyne.co.internal.web;

import com.alphaxine.alphavyne.co.api.CoPermissions;
import com.alphaxine.alphavyne.co.internal.service.DashboardLayoutService;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequireAuthenticated;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Role dashboard layouts (WP-14): readable by every signed-in user (widget ids only), publishable only with co.dashboard.publish. There is no edit endpoint. */
@RestController
@RequestMapping("/api/co/dashboards")
public class CoDashboardController {
    private final DashboardLayoutService layouts;

    public CoDashboardController(DashboardLayoutService layouts) { this.layouts = layouts; }

    public record PublishBody(String template, List<String> widgets) {}

    @GetMapping("/layouts")
    @RequireAuthenticated
    public Map<String, Object> layouts() { return layouts.layouts(); }

    @PostMapping("/layouts/{role}/publish")
    @RequirePermission(CoPermissions.DASH_PUBLISH)
    public Map<String, Object> publish(@PathVariable("role") String role, @RequestBody PublishBody b) { return layouts.publish(role, b.template(), b.widgets(), CurrentUser.require()); }

    @PostMapping("/layouts/{role}/withdraw")
    @RequirePermission(CoPermissions.DASH_PUBLISH)
    public Map<String, Object> withdraw(@PathVariable("role") String role) { return layouts.withdraw(role, CurrentUser.require()); }
}
