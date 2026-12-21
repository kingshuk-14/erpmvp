package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.iam.api.IamAccessPermissions;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Account tools of the Admin Console (wave 1): activity, explanation, composite roles, group mapping, sessions and access reviews. */
@RestController
@RequestMapping("/api/iam")
public class AccessController {
    public record IncludesRequest(List<String> includes) {}

    public record GroupRequest(List<String> roles) {}

    public record RevokeRequest(String sessionId, String username) {}

    public record DecisionRequest(String decision, String comment) {}

    public record CloseRequest(Boolean apply) {}

    private final AccessService access;

    public AccessController(AccessService access) { this.access = access; }

    @GetMapping("/activity")
    @RequirePermission(IamAccessPermissions.ACTIVITY_READ)
    public Map<String, Object> activity() { return access.activityReport(); }

    @GetMapping("/explain")
    @RequirePermission(IamAccessPermissions.EXPLAIN_READ)
    public AccessService.Explanation explain(@RequestParam("user") String user, @RequestParam("permission") String permission) { return access.explain(user, permission); }

    @GetMapping("/composites")
    @RequirePermission(IamAccessPermissions.COMPOSITE_READ)
    public List<AccessService.CompositeView> composites() { return access.composites(); }

    @PutMapping("/roles/{code}/includes")
    @RequirePermission(IamAccessPermissions.COMPOSITE_UPDATE)
    public AccessService.CompositeView setIncludes(@PathVariable("code") String code, @RequestBody IncludesRequest r) { return access.setIncludes(code, r.includes(), CurrentUser.username()); }

    @GetMapping("/group-mapping")
    @RequirePermission(IamAccessPermissions.GROUPMAP_READ)
    public List<AccessService.GroupView> groups() { return access.groups(); }

    @PutMapping("/group-mapping")
    @RequirePermission(IamAccessPermissions.GROUPMAP_UPDATE)
    public AccessService.GroupView setGroup(@RequestParam("group") String group, @RequestBody GroupRequest r) { return access.setGroup(group, r.roles(), CurrentUser.username()); }

    @GetMapping("/sessions")
    @RequirePermission(IamAccessPermissions.SESSION_READ)
    public Map<String, Object> sessions(@RequestParam(name = "open", defaultValue = "true") boolean open) { return access.sessions(open); }

    @PostMapping("/sessions/revoke")
    @RequirePermission(IamAccessPermissions.SESSION_REVOKE)
    public Map<String, Object> revoke(@RequestBody RevokeRequest r) { return Map.of("revoked", access.revoke(r.sessionId(), r.username(), CurrentUser.username())); }

    @GetMapping("/recert")
    @RequirePermission(IamAccessPermissions.RECERT_READ)
    public List<AccessService.CampaignView> campaigns() { return access.campaigns(); }

    @PostMapping("/recert")
    @RequirePermission(IamAccessPermissions.RECERT_MANAGE)
    public Map<String, Object> start(@RequestBody AccessService.StartRequest r) { return access.start(r, CurrentUser.require()); }

    @GetMapping("/recert/mine")
    @RequirePermission(IamAccessPermissions.RECERT_REVIEW)
    public List<Map<String, Object>> mine() { return access.myReviews(CurrentUser.require()); }

    @GetMapping("/recert/{id}")
    @RequirePermission(IamAccessPermissions.RECERT_READ)
    public Map<String, Object> campaign(@PathVariable("id") long id) { return access.campaign(id, CurrentUser.require()); }

    @PostMapping("/recert/items/{id}/decide")
    @RequirePermission(IamAccessPermissions.RECERT_REVIEW)
    public Map<String, Object> decide(@PathVariable("id") long id, @RequestBody DecisionRequest r) { return access.decide(id, r.decision(), r.comment(), CurrentUser.require()); }

    @PostMapping("/recert/{id}/close")
    @RequirePermission(IamAccessPermissions.RECERT_MANAGE)
    public Map<String, Object> close(@PathVariable("id") long id, @RequestBody CloseRequest r) { return access.close(id, Boolean.TRUE.equals(r.apply()), CurrentUser.require()); }
}
