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

    Set<String> permissionsOfUser(String userId);
}
