package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.iam.api.IamW2Permissions;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** SCIM 2.0 Users (minimal). Authentication: the bearer token of a service account (see /api/auth/service-token). */
@RestController
@RequestMapping("/api/iam/scim/v2")
public class ScimController {
    private final ScimService scim;

    public ScimController(ScimService scim) { this.scim = scim; }

    @GetMapping("/Users")
    @RequirePermission(IamW2Permissions.SCIM)
    public Map<String, Object> list(@RequestParam(name = "filter", required = false) String filter) { return scim.list(filter); }

    @PostMapping("/Users")
    @RequirePermission(IamW2Permissions.SCIM)
    public Map<String, Object> create(@RequestBody Map<String, Object> body) { return scim.create(body, CurrentUser.require()); }

    @GetMapping("/Users/{id}")
    @RequirePermission(IamW2Permissions.SCIM)
    public Map<String, Object> get(@PathVariable("id") String id) { return scim.get(id); }

    @PatchMapping("/Users/{id}")
    @RequirePermission(IamW2Permissions.SCIM)
    public Map<String, Object> patch(@PathVariable("id") String id, @RequestBody Map<String, Object> body) { return scim.patch(id, body, CurrentUser.require()); }

    @DeleteMapping("/Users/{id}")
    @RequirePermission(IamW2Permissions.SCIM)
    public Map<String, Object> delete(@PathVariable("id") String id) { scim.deactivate(id, CurrentUser.require()); return Map.of("deactivated", id); }
}
