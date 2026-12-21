package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.iam.api.IamW2Permissions;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.PublicEndpoint;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Service accounts (PLATFORM-014) and emergency access (PLATFORM-010). */
@RestController
@RequestMapping("/api/iam")
public class IamW2Controller {
    public record NewAccount(String id, String name, List<String> roles, Map<String, List<String>> scopes, String expiresAt) {}
    public record ActiveBody(boolean active) {}
    public record FfRequest(String role, long minutes, String reason) {}
    public record FfReview(boolean ok, String note) {}

    private final ServiceAccountService svc;
    private final FirefighterService ff;

    public IamW2Controller(ServiceAccountService svc, FirefighterService ff) { this.svc = svc; this.ff = ff; }

    @GetMapping("/service-accounts")
    @RequirePermission(IamW2Permissions.SVC_READ)
    public Map<String, Object> accounts() { return Map.of("enabled", svc.enabled(), "accounts", svc.list()); }

    private static Map<String, Set<String>> scopesOf(Map<String, List<String>> in) {
        Map<String, Set<String>> out = new java.util.LinkedHashMap<>();
        if (in != null) in.forEach((k, v) -> out.put(k, v == null ? Set.of() : new java.util.LinkedHashSet<>(v)));
        return out;
    }

    @PostMapping("/service-accounts")
    @RequirePermission(IamW2Permissions.SVC_MANAGE)
    public ServiceAccountService.Created create(@RequestBody NewAccount b) {
        return svc.create(b.id(), b.name(), b.roles() == null ? Set.of() : new java.util.LinkedHashSet<>(b.roles()), scopesOf(b.scopes()), b.expiresAt() == null || b.expiresAt().isBlank() ? null : Instant.parse(b.expiresAt()), CurrentUser.require());
    }

    @PostMapping("/service-accounts/{id}/rotate")
    @RequirePermission(IamW2Permissions.SVC_MANAGE)
    public ServiceAccountService.Created rotate(@PathVariable("id") String id) { return svc.rotate(id, CurrentUser.require()); }

    @PostMapping("/service-accounts/{id}/active")
    @RequirePermission(IamW2Permissions.SVC_MANAGE)
    public ServiceAccountService.View active(@PathVariable("id") String id, @RequestBody ActiveBody b) { return svc.setActive(id, b.active(), CurrentUser.require()); }

    // ---- emergency access --------------------------------------------------------------------------------------------------

    @GetMapping("/firefighter")
    @RequirePermission(IamW2Permissions.FF_READ)
    public Map<String, Object> grants(@RequestParam(name = "status", required = false) String status) { return Map.of("enabled", ff.enabled(), "grants", ff.list(null, status)); }

    @GetMapping("/firefighter/mine")
    @RequirePermission(IamW2Permissions.FF_REQUEST)
    public List<FirefighterService.View> mine() { return ff.list(CurrentUser.username(), null); }

    @PostMapping("/firefighter/request")
    @RequirePermission(IamW2Permissions.FF_REQUEST)
    public FirefighterService.View request(@RequestBody FfRequest b) { return ff.request(b.role(), b.minutes(), b.reason(), CurrentUser.require()); }

    @PostMapping("/firefighter/{id}/approve")
    @RequirePermission(IamW2Permissions.FF_APPROVE)
    public FirefighterService.View approve(@PathVariable("id") String id) { return ff.approve(id, CurrentUser.require()); }

    @PostMapping("/firefighter/{id}/reject")
    @RequirePermission(IamW2Permissions.FF_APPROVE)
    public FirefighterService.View reject(@PathVariable("id") String id) { return ff.reject(id, CurrentUser.require()); }

    @PostMapping("/firefighter/{id}/end")
    @RequirePermission(IamW2Permissions.FF_REQUEST)
    public FirefighterService.View end(@PathVariable("id") String id) { return ff.end(id, CurrentUser.require()); }

    @PostMapping("/firefighter/{id}/review")
    @RequirePermission(IamW2Permissions.FF_REVIEW)
    public FirefighterService.View review(@PathVariable("id") String id, @RequestBody FfReview b) { return ff.review(id, b.ok(), b.note(), CurrentUser.require()); }

    @GetMapping("/firefighter/{id}/activity")
    @RequirePermission(IamW2Permissions.FF_REVIEW)
    public List<FirefighterService.Activity> activity(@PathVariable("id") String id) { return ff.activity(id); }
}
