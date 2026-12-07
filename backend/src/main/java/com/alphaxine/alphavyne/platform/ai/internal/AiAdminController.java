package com.alphaxine.alphavyne.platform.ai.internal;

import com.alphaxine.alphavyne.platform.ai.api.AiPermissions;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ai/settings")
public class AiAdminController {
    public record EnabledRequest(boolean enabled) {}
    public record RouteRequest(String providerId) {}
    public record RulesRequest(List<Redactor.Rule> rules) {}

    private final AiAdminService admin;

    public AiAdminController(AiAdminService admin) { this.admin = admin; }

    @GetMapping("")
    @RequirePermission(AiPermissions.SETTINGS_READ)
    public AiAdminService.SettingsView settings() { return admin.view(); }

    @PutMapping("/providers/{id}")
    @RequirePermission(AiPermissions.SETTINGS_UPDATE)
    public AiAdminService.ProviderView save(@PathVariable("id") String id, @RequestBody AiAdminService.ProviderInput in) { return admin.saveProvider(id, in, CurrentUser.username()); }

    @PostMapping("/providers/{id}/enabled")
    @RequirePermission(AiPermissions.SETTINGS_UPDATE)
    public AiAdminService.ProviderView enabled(@PathVariable("id") String id, @RequestBody EnabledRequest r) { return admin.setEnabled(id, r.enabled(), CurrentUser.username()); }

    @PutMapping("/routes/{useCase}")
    @RequirePermission(AiPermissions.SETTINGS_UPDATE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void route(@PathVariable("useCase") String useCase, @RequestBody RouteRequest r) { admin.setRoute(useCase, r.providerId(), CurrentUser.username()); }

    @PutMapping("/redaction")
    @RequirePermission(AiPermissions.SETTINGS_UPDATE)
    public List<Redactor.Rule> redaction(@RequestBody RulesRequest r) { return admin.setRules(r.rules(), CurrentUser.username()); }

    @GetMapping("/usage")
    @RequirePermission(AiPermissions.USAGE_READ)
    public List<AiStore.Usage> usage(@RequestParam(name = "limit", required = false, defaultValue = "100") int limit) { return admin.usage(limit); }
}
