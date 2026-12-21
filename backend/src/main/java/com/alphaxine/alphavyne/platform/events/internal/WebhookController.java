package com.alphaxine.alphavyne.platform.events.internal;

import com.alphaxine.alphavyne.platform.events.api.EventsW2Permissions;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Webhook subscriptions and deliveries (PLATFORM-111). */
@RestController
@RequestMapping("/api/events/webhooks")
public class WebhookController {
    public record NewHook(String code, String name, String url, List<String> topics, String secretRef, String companyCode) {}
    public record Active(boolean active) {}

    private final WebhookService hooks;

    public WebhookController(WebhookService hooks) { this.hooks = hooks; }

    @GetMapping("")
    @RequirePermission(EventsW2Permissions.HOOK_READ)
    public Map<String, Object> list() { return Map.of("enabled", hooks.enabled(), "subscriptions", hooks.subscriptions()); }

    @PostMapping("")
    @RequirePermission(EventsW2Permissions.HOOK_MANAGE)
    public Map<String, Object> create(@RequestBody NewHook b) { return hooks.subscribe(b.code(), b.name(), b.url(), b.topics(), b.secretRef(), b.companyCode(), CurrentUser.require()); }

    @PostMapping("/{code}/active")
    @RequirePermission(EventsW2Permissions.HOOK_MANAGE)
    public Map<String, Object> active(@PathVariable("code") String code, @RequestBody Active b) { return hooks.setActive(code, b.active(), CurrentUser.require()); }

    @PostMapping("/{code}/test")
    @RequirePermission(EventsW2Permissions.HOOK_MANAGE)
    public Map<String, Object> test(@PathVariable("code") String code) { return hooks.test(code, CurrentUser.require()); }

    @GetMapping("/deliveries")
    @RequirePermission(EventsW2Permissions.HOOK_READ)
    public List<Map<String, Object>> deliveries(@RequestParam(name = "status", required = false) String status, @RequestParam(name = "sub", required = false) String sub) { return hooks.deliveries(status, sub, 300); }

    @PostMapping("/deliveries/{id}/requeue")
    @RequirePermission(EventsW2Permissions.HOOK_MANAGE)
    public Map<String, Object> requeue(@PathVariable("id") String id) { return hooks.requeue(id, CurrentUser.require()); }

    @PostMapping("/send-due")
    @RequirePermission(EventsW2Permissions.HOOK_MANAGE)
    public WebhookService.Run sendDue() { return hooks.deliverDue(25); }
}
