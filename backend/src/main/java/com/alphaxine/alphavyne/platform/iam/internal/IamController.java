package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.iam.api.IamPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/iam")
public class IamController {
    public record PermissionView(String code, String module, String object, String action, String description) {
        static PermissionView of(PermissionDef d) {
            return new PermissionView(d.code(), d.module(), d.object(), d.action(), d.description());
        }
    }

    public record CreateUserRequest(String username, String displayName, String email, String password,
                                    List<String> roles, Map<String, List<String>> scopes) {}

    public record UpdateUserRequest(String displayName, String email, Boolean active, List<String> roles,
                                    Map<String, List<String>> scopes) {}

    public record PasswordRequest(String password) {}

    public record CreateRoleRequest(String code, String name, String description) {}

    public record RolePermissionsRequest(List<String> permissions) {}

    public record PolicyRequest(java.util.Map<String, String> values) {}

    private final IamService iam;
    private final MfaService mfa;
    private final SecurityPolicyService policy;

    public IamController(IamService iam, MfaService mfa, SecurityPolicyService policy) { this.iam = iam; this.mfa = mfa; this.policy = policy; }

    @GetMapping("/security-policy")
    @RequirePermission(IamPermissions.POLICY_READ)
    public SecurityPolicyService.View policy() { return policy.view(); }

    @PutMapping("/security-policy")
    @RequirePermission(IamPermissions.POLICY_UPDATE)
    public SecurityPolicyService.View updatePolicy(@RequestBody PolicyRequest r) { return policy.update(r.values() == null ? java.util.Map.of() : r.values(), CurrentUser.username()); }

    @PostMapping("/users/{id}/mfa/reset")
    @RequirePermission(IamPermissions.USER_UPDATE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetMfa(@PathVariable("id") String id) { mfa.reset(id, CurrentUser.username()); }

    @GetMapping("/users")
    @RequirePermission(IamPermissions.USER_READ)
    public List<IamService.UserView> users() { return iam.users(); }

    @PostMapping("/users")
    @RequirePermission(IamPermissions.USER_CREATE)
    @ResponseStatus(HttpStatus.CREATED)
    public IamService.UserView createUser(@RequestBody CreateUserRequest r) {
        return iam.createUser(new IamService.NewUser(r.username(), r.displayName(), r.email(), r.password(),
                r.roles(), r.scopes()), CurrentUser.username());
    }

    @PutMapping("/users/{id}")
    @RequirePermission(IamPermissions.USER_UPDATE)
    public IamService.UserView updateUser(@PathVariable("id") String id, @RequestBody UpdateUserRequest r) {
        return iam.updateUser(id, new IamService.UserUpdate(r.displayName(), r.email(), r.active(), r.roles(), r.scopes()),
                CurrentUser.username());
    }

    @PostMapping("/users/{id}/password")
    @RequirePermission(IamPermissions.USER_RESET_PASSWORD)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@PathVariable("id") String id, @RequestBody PasswordRequest r) {
        iam.resetPassword(id, r.password(), CurrentUser.username());
    }

    @GetMapping("/roles")
    @RequirePermission(IamPermissions.ROLE_READ)
    public List<IamService.RoleView> roles() { return iam.roles(); }

    @PostMapping("/roles")
    @RequirePermission(IamPermissions.ROLE_CREATE)
    @ResponseStatus(HttpStatus.CREATED)
    public IamService.RoleView createRole(@RequestBody CreateRoleRequest r) {
        return iam.createRole(r.code(), r.name(), r.description(), CurrentUser.username());
    }

    @PutMapping("/roles/{code}/permissions")
    @RequirePermission(IamPermissions.ROLE_UPDATE)
    public IamService.RoleView setPermissions(@PathVariable("code") String code, @RequestBody RolePermissionsRequest r) {
        return iam.setRolePermissions(code, r.permissions(), CurrentUser.username());
    }

    @GetMapping("/permissions")
    @RequirePermission(IamPermissions.PERMISSION_READ)
    public List<PermissionView> permissions() { return iam.permissions().stream().map(PermissionView::of).toList(); }
}
