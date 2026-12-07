package com.alphaxine.alphavyne.platform.security;

import java.util.Map;
import java.util.Set;

/**
 * The authenticated caller as seen by every module. Permissions are the union over the user's roles;
 * scopes restrict org units per type (e.g. COMPANY_CODE -> {1000, 2000}); the value "*" means all.
 * A scope type with no entry means no access to any unit of that type.
 */
public record Principal(String userId, String username, String displayName,
                        Set<String> permissions, Map<String, Set<String>> scopes) {
    public static final String ALL = "*";
    public static final String SCOPE_COMPANY_CODE = "COMPANY_CODE";
    public static final String SCOPE_PLANT = "PLANT";

    public Principal {
        permissions = Set.copyOf(permissions);
        scopes = Map.copyOf(scopes);
    }

    public boolean has(String permission) { return permissions.contains(permission); }

    public boolean canAccess(String scopeType, String value) {
        Set<String> allowed = scopes.get(scopeType);
        return allowed != null && (allowed.contains(ALL) || allowed.contains(value));
    }

    /** True if the user may see every unit of the type. */
    public boolean unrestricted(String scopeType) {
        Set<String> allowed = scopes.get(scopeType);
        return allowed != null && allowed.contains(ALL);
    }
}
