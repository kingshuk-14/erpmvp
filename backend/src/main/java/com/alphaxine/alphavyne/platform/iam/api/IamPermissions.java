package com.alphaxine.alphavyne.platform.iam.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class IamPermissions implements PermissionProvider {
    public static final String SOD_READ = "iam.sod.read";
    public static final String SOD_UPDATE = "iam.sod.update";
    public static final String USER_READ = "iam.user.read";
    public static final String USER_CREATE = "iam.user.create";
    public static final String USER_UPDATE = "iam.user.update";
    public static final String USER_RESET_PASSWORD = "iam.user.reset_password";
    public static final String ROLE_READ = "iam.role.read";
    public static final String ROLE_CREATE = "iam.role.create";
    public static final String ROLE_UPDATE = "iam.role.update";
    public static final String PERMISSION_READ = "iam.permission.read";
    public static final String POLICY_READ = "iam.policy.read";
    public static final String POLICY_UPDATE = "iam.policy.update";
    public static final String ADMIN_CONSOLE = "admin.console.access";
    /** Holders of a permission with one of these prefixes are external customers: MFA is always required for them, whatever the policy says (WP-13), and their session is short. */
    public static final List<String> EXTERNAL_PERMISSION_PREFIXES = List.of("sd.portal.");

    public static boolean isExternal(java.util.Collection<String> permissions) {
        for (String p : permissions) for (String prefix : EXTERNAL_PERMISSION_PREFIXES) if (p.startsWith(prefix)) return true;
        return false;
    }

    @Override
    public List<PermissionDef> permissions() {
        return List.of(
                new PermissionDef(SOD_READ, "View segregation-of-duties rules and the access-review report"),
                new PermissionDef(SOD_UPDATE, "Create and switch segregation-of-duties rules"),
                new PermissionDef(USER_READ, "View users, their roles and org scopes"),
                new PermissionDef(USER_CREATE, "Create users"),
                new PermissionDef(USER_UPDATE, "Change users: details, active flag, roles, org scopes"),
                new PermissionDef(USER_RESET_PASSWORD, "Set a new password for a local user"),
                new PermissionDef(ROLE_READ, "View roles and the permission matrix"),
                new PermissionDef(ROLE_CREATE, "Create roles"),
                new PermissionDef(ROLE_UPDATE, "Change the permissions of a role"),
                new PermissionDef(PERMISSION_READ, "View the permission catalogue"),
                new PermissionDef(POLICY_READ, "View the security policy (MFA enforcement, password and lockout rules)"),
                new PermissionDef(POLICY_UPDATE, "Change the security policy"),
                new PermissionDef(ADMIN_CONSOLE, "Open the Admin & Configuration Console"));
    }
}
