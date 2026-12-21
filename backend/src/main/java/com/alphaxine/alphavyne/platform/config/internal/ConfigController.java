package com.alphaxine.alphavyne.platform.config.internal;

import com.alphaxine.alphavyne.platform.config.api.ConfigPermissions;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/config")
public class ConfigController {
    public record DraftRequest(String key, String scope, Object value, String comment) {}

    public record ActivateRequest(String key, String scope, Integer version) {}

    public record DiscardRequest(String key, String scope) {}

    public record ImportResult(int drafts) {}

    private final ConfigService service;

    public ConfigController(ConfigService service) { this.service = service; }

    @GetMapping("/keys")
    @RequirePermission(ConfigPermissions.ITEM_READ)
    public List<ConfigService.KeyView> keys() { return service.keys(); }

    @GetMapping("/history")
    @RequirePermission(ConfigPermissions.ITEM_READ)
    public List<ConfigItem> history(@RequestParam(name = "key") String key,
                                    @RequestParam(name = "scope", required = false) String scope) {
        return service.history(key, scope);
    }

    @PostMapping("/drafts")
    @RequirePermission(ConfigPermissions.ITEM_DRAFT)
    @ResponseStatus(HttpStatus.CREATED)
    public ConfigItem draft(@RequestBody DraftRequest r) { return service.saveDraft(r.key(), r.scope(), r.value(), r.comment(), CurrentUser.username()); }

    @PostMapping("/drafts/discard")
    @RequirePermission(ConfigPermissions.ITEM_DRAFT)
    public ConfigItem discard(@RequestBody DiscardRequest r) { return service.discardDraft(r.key(), r.scope(), CurrentUser.username()); }

    @PostMapping("/activate")
    @RequirePermission(ConfigPermissions.ITEM_ACTIVATE)
    public ConfigItem activate(@RequestBody ActivateRequest r) {
        if (r.version() == null) throw new com.alphaxine.alphavyne.platform.common.PlatformException.BadRequest("version is required");
        return service.activate(r.key(), r.scope(), r.version(), CurrentUser.username());
    }

    @GetMapping("/transport/export")
    @RequirePermission(ConfigPermissions.ITEM_EXPORT)
    public Map<String, Object> export() { return service.exportBundle(CurrentUser.username()); }

    /** Compares a bundle with the active configuration here; changes nothing (PLATFORM-082). */
    @PostMapping("/transport/diff")
    @RequirePermission(ConfigPermissions.ITEM_IMPORT)
    public Map<String, Object> diff(@RequestBody Map<String, Object> bundle) { return service.diffBundle(bundle); }

    @PostMapping("/transport/import")
    @RequirePermission(ConfigPermissions.ITEM_IMPORT)
    public ImportResult importBundle(@RequestBody Map<String, Object> bundle) {
        return new ImportResult(service.importBundle(bundle, CurrentUser.username()));
    }
}
