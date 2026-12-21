package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequireAuthenticated;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Self-service settings of the signed-in person: nothing here reads or changes anybody else's data, so it needs no permission beyond being signed in (publishing needs iam.setting.publish, checked in the service). */
@RestController
@RequestMapping("/api/me/settings")
public class SettingsController {
    public record SaveRequest(String name, Map<String, Object> data, Boolean shared) {}

    private final SettingsService settings;

    public SettingsController(SettingsService settings) { this.settings = settings; }

    @GetMapping("/preferences")
    @RequireAuthenticated
    public Map<String, Object> preferences() { return settings.preferences(CurrentUser.require()); }

    @GetMapping("/{kind}")
    @RequireAuthenticated
    public List<SettingsService.View> list(@PathVariable("kind") String kind) { return settings.list(kind, CurrentUser.require()); }

    @PutMapping("/{kind}")
    @RequireAuthenticated
    public SettingsService.View save(@PathVariable("kind") String kind, @RequestBody SaveRequest r) { return settings.save(kind, r.name(), r.data(), Boolean.TRUE.equals(r.shared()), CurrentUser.require()); }

    @DeleteMapping("/item/{id}")
    @RequireAuthenticated
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable("id") long id) { settings.delete(id, CurrentUser.require()); }
}
