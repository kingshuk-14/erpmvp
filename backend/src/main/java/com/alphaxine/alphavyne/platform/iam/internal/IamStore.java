package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public interface IamStore {
    record User(String id, String username, String displayName, String email, String passwordHash,
                String authSource, boolean active, int failedAttempts, Instant lockedUntil, Instant createdAt) {
        public User withProfile(String displayName, String email, boolean active) {
            return new User(id, username, displayName, email, passwordHash, authSource, active, failedAttempts,
                    lockedUntil, createdAt);
        }

        public User withPassword(String hash) {
            return new User(id, username, displayName, email, hash, authSource, active, 0, null, createdAt);
        }
    }

    record Role(String code, String name, String description, boolean system) {}

    int countUsers();

    List<User> users();

    Optional<User> user(String id);

    Optional<User> userByUsername(String username);

    void insertUser(User u);

    /** Updates display name, email, active flag and password hash; keeps failure counters. */
    void updateUser(User u);

    /** Atomically counts a failed login and locks the account when the threshold is reached. */
    void recordLoginFailure(String userId, int lockThreshold, Instant lockedUntil);

    void recordLoginSuccess(String userId);

    Set<String> userRoles(String userId);

    Map<String, Set<String>> allUserRoles();

    void setUserRoles(String userId, Set<String> roles);

    Map<String, Set<String>> userScopes(String userId);

    Map<String, Map<String, Set<String>>> allUserScopes();

    void setUserScopes(String userId, Map<String, Set<String>> scopes);

    List<Role> roles();

    Optional<Role> role(String code);

    void insertRole(Role r);

    Map<String, Set<String>> rolePermissions();

    void setRolePermissions(String roleCode, Set<String> permissions);

    void upsertPermissions(List<PermissionDef> defs);

    List<PermissionDef> permissions();

    /** Permissions of the user's roles AND of every role those roles include, transitively (composite roles, PLATFORM-002). */
    Set<String> permissionsOfUser(String userId);

    /** role -> the roles it includes (composite roles); empty until an administrator defines some. */
    Map<String, Set<String>> roleIncludes();

    /** Replaces the roles {@code role} includes. The caller has checked for cycles. */
    void setRoleIncludes(String role, Set<String> included);

    /** Role code -> its own permissions plus those of every role it includes, transitively. */
    default Map<String, Set<String>> effectiveRolePermissions() {
        Map<String, Set<String>> direct = rolePermissions(), inc = roleIncludes(), out = new java.util.TreeMap<>();
        for (Role r : roles()) {
            Set<String> perms = new java.util.TreeSet<>(direct.getOrDefault(r.code(), Set.of()));
            java.util.ArrayDeque<String> todo = new java.util.ArrayDeque<>(inc.getOrDefault(r.code(), Set.of()));
            Set<String> seen = new java.util.HashSet<>(java.util.List.of(r.code()));
            while (!todo.isEmpty()) {
                String c = todo.pop();
                if (!seen.add(c)) continue;
                perms.addAll(direct.getOrDefault(c, Set.of()));
                todo.addAll(inc.getOrDefault(c, Set.of()));
            }
            out.put(r.code(), perms);
        }
        return out;
    }
}
