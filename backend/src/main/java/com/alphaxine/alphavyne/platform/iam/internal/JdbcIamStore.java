package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcIamStore implements IamStore {
    static final String USER_COLS = "id::text AS id, username, display_name, email, password_hash, auth_source, active, "
            + "failed_attempts, locked_until, created_at";
    static final String Q_COUNT_USERS = "SELECT count(*) FROM iam.app_user";
    static final String Q_USERS = "SELECT " + USER_COLS + " FROM iam.app_user ORDER BY username";
    static final String Q_USER = "SELECT " + USER_COLS + " FROM iam.app_user WHERE id = ?::uuid";
    static final String Q_USER_BY_NAME = "SELECT " + USER_COLS + " FROM iam.app_user WHERE username = ?";
    static final String Q_INSERT_USER = "INSERT INTO iam.app_user (id, username, display_name, email, password_hash, "
            + "auth_source, active, failed_attempts, locked_until, created_at) VALUES (?::uuid, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
    static final String Q_UPDATE_USER = "UPDATE iam.app_user SET display_name = ?, email = ?, password_hash = ?, "
            + "active = ?, failed_attempts = ?, locked_until = ?, version = version + 1 WHERE id = ?::uuid";
    static final String Q_LOGIN_FAIL = "UPDATE iam.app_user SET failed_attempts = failed_attempts + 1, "
            + "locked_until = CASE WHEN failed_attempts + 1 >= ? THEN ? ELSE locked_until END WHERE id = ?::uuid";
    static final String Q_LOGIN_OK = "UPDATE iam.app_user SET failed_attempts = 0, locked_until = NULL WHERE id = ?::uuid";
    static final String Q_ALL_USER_ROLES = "SELECT user_id::text AS user_id, role_code FROM iam.user_role";
    static final String Q_USER_ROLES = "SELECT role_code FROM iam.user_role WHERE user_id = ?::uuid";
    static final String Q_DEL_USER_ROLES = "DELETE FROM iam.user_role WHERE user_id = ?::uuid";
    static final String Q_INS_USER_ROLE = "INSERT INTO iam.user_role (user_id, role_code) VALUES (?::uuid, ?)";
    static final String Q_ALL_SCOPES = "SELECT user_id::text AS user_id, scope_type, scope_value FROM iam.user_scope";
    static final String Q_USER_SCOPES = "SELECT scope_type, scope_value FROM iam.user_scope WHERE user_id = ?::uuid";
    static final String Q_DEL_SCOPES = "DELETE FROM iam.user_scope WHERE user_id = ?::uuid";
    static final String Q_INS_SCOPE = "INSERT INTO iam.user_scope (user_id, scope_type, scope_value) VALUES (?::uuid, ?, ?)";
    static final String Q_ROLES = "SELECT code, name, description, system_role FROM iam.role ORDER BY code";
    static final String Q_ROLE = "SELECT code, name, description, system_role FROM iam.role WHERE code = ?";
    static final String Q_INS_ROLE = "INSERT INTO iam.role (code, name, description, system_role) VALUES (?, ?, ?, ?)";
    static final String Q_ROLE_PERMS = "SELECT role_code, permission FROM iam.role_permission";
    static final String Q_DEL_ROLE_PERMS = "DELETE FROM iam.role_permission WHERE role_code = ?";
    static final String Q_INS_ROLE_PERM = "INSERT INTO iam.role_permission (role_code, permission) VALUES (?, ?)";
    static final String Q_UPSERT_PERM = "INSERT INTO iam.permission (code, module, description) VALUES (?, ?, ?) "
            + "ON CONFLICT (code) DO UPDATE SET module = EXCLUDED.module, description = EXCLUDED.description";
    static final String Q_PERMS = "SELECT code, description FROM iam.permission ORDER BY code";
    static final String Q_USER_PERMS = "WITH RECURSIVE r(role_code) AS (SELECT role_code FROM iam.user_role WHERE user_id = ?::uuid "
            + "UNION SELECT ri.included_code FROM iam.role_include ri JOIN r ON ri.role_code = r.role_code) "
            + "SELECT DISTINCT rp.permission FROM r JOIN iam.role_permission rp ON rp.role_code = r.role_code";
    static final String Q_INCLUDES = "SELECT role_code, included_code FROM iam.role_include";
    static final String Q_DEL_INCLUDES = "DELETE FROM iam.role_include WHERE role_code = ?";
    static final String Q_INS_INCLUDE = "INSERT INTO iam.role_include (role_code, included_code) VALUES (?, ?)";

    private final JdbcTemplate jdbc;

    JdbcIamStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static User user(ResultSet rs, int n) throws SQLException {
        Timestamp lu = rs.getTimestamp("locked_until");
        return new User(rs.getString("id"), rs.getString("username"), rs.getString("display_name"), rs.getString("email"),
                rs.getString("password_hash"), rs.getString("auth_source"), rs.getBoolean("active"),
                rs.getInt("failed_attempts"), lu == null ? null : lu.toInstant(), rs.getTimestamp("created_at").toInstant());
    }

    @Override public int countUsers() { Integer n = jdbc.queryForObject(Q_COUNT_USERS, Integer.class); return n == null ? 0 : n; }

    @Override public List<User> users() { return jdbc.query(Q_USERS, JdbcIamStore::user); }

    @Override public Optional<User> user(String id) {
        try { UUID.fromString(id); } catch (IllegalArgumentException e) { return Optional.empty(); }
        return jdbc.query(Q_USER, JdbcIamStore::user, id).stream().findFirst();
    }

    @Override public Optional<User> userByUsername(String username) {
        return jdbc.query(Q_USER_BY_NAME, JdbcIamStore::user, username).stream().findFirst();
    }

    @Override public void insertUser(User u) {
        jdbc.update(Q_INSERT_USER, u.id(), u.username(), u.displayName(), u.email(), u.passwordHash(), u.authSource(),
                u.active(), u.failedAttempts(), u.lockedUntil() == null ? null : Timestamp.from(u.lockedUntil()),
                Timestamp.from(u.createdAt()));
    }

    @Override public void updateUser(User u) {
        jdbc.update(Q_UPDATE_USER, u.displayName(), u.email(), u.passwordHash(), u.active(), u.failedAttempts(),
                u.lockedUntil() == null ? null : Timestamp.from(u.lockedUntil()), u.id());
    }

    @Override public void recordLoginFailure(String userId, int lockThreshold, Instant lockedUntil) {
        jdbc.update(Q_LOGIN_FAIL, lockThreshold, Timestamp.from(lockedUntil), userId);
    }

    @Override public void recordLoginSuccess(String userId) { jdbc.update(Q_LOGIN_OK, userId); }

    @Override public Set<String> userRoles(String userId) {
        return new LinkedHashSet<>(jdbc.query(Q_USER_ROLES, (rs, n) -> rs.getString(1), userId));
    }

    @Override public Map<String, Set<String>> allUserRoles() {
        Map<String, Set<String>> out = new HashMap<>();
        jdbc.query(Q_ALL_USER_ROLES, rs -> { out.computeIfAbsent(rs.getString(1), k -> new LinkedHashSet<>()).add(rs.getString(2)); });
        return out;
    }

    @Override public void setUserRoles(String userId, Set<String> roles) {
        jdbc.update(Q_DEL_USER_ROLES, userId);
        for (String r : roles) jdbc.update(Q_INS_USER_ROLE, userId, r);
    }

    @Override public Map<String, Set<String>> userScopes(String userId) {
        Map<String, Set<String>> out = new TreeMap<>();
        jdbc.query(Q_USER_SCOPES, rs -> { out.computeIfAbsent(rs.getString(1), k -> new LinkedHashSet<>()).add(rs.getString(2)); }, userId);
        return out;
    }

    @Override public Map<String, Map<String, Set<String>>> allUserScopes() {
        Map<String, Map<String, Set<String>>> out = new HashMap<>();
        jdbc.query(Q_ALL_SCOPES, rs -> {
            out.computeIfAbsent(rs.getString(1), k -> new TreeMap<>())
                    .computeIfAbsent(rs.getString(2), k -> new LinkedHashSet<>()).add(rs.getString(3));
        });
        return out;
    }

    @Override public void setUserScopes(String userId, Map<String, Set<String>> scopes) {
        jdbc.update(Q_DEL_SCOPES, userId);
        scopes.forEach((type, vals) -> vals.forEach(v -> jdbc.update(Q_INS_SCOPE, userId, type, v)));
    }

    private static Role role(ResultSet rs, int n) throws SQLException {
        return new Role(rs.getString("code"), rs.getString("name"), rs.getString("description"), rs.getBoolean("system_role"));
    }

    @Override public List<Role> roles() { return jdbc.query(Q_ROLES, JdbcIamStore::role); }

    @Override public Optional<Role> role(String code) { return jdbc.query(Q_ROLE, JdbcIamStore::role, code).stream().findFirst(); }

    @Override public void insertRole(Role r) { jdbc.update(Q_INS_ROLE, r.code(), r.name(), r.description(), r.system()); }

    @Override public Map<String, Set<String>> rolePermissions() {
        Map<String, Set<String>> out = new HashMap<>();
        jdbc.query(Q_ROLE_PERMS, rs -> { out.computeIfAbsent(rs.getString(1), k -> new LinkedHashSet<>()).add(rs.getString(2)); });
        return out;
    }

    @Override public void setRolePermissions(String roleCode, Set<String> permissions) {
        jdbc.update(Q_DEL_ROLE_PERMS, roleCode);
        if (permissions.isEmpty()) return;
        jdbc.batchUpdate(Q_INS_ROLE_PERM, permissions.stream().map(p -> new Object[] { roleCode, p }).toList());
    }

    @Override public void upsertPermissions(List<PermissionDef> defs) {
        if (defs.isEmpty()) return;
        jdbc.batchUpdate(Q_UPSERT_PERM, defs.stream().map(d -> new Object[] { d.code(), d.module(), d.description() }).toList());
    }

    @Override public List<PermissionDef> permissions() {
        return jdbc.query(Q_PERMS, (rs, n) -> new PermissionDef(rs.getString("code"), rs.getString("description")));
    }

    @Override public Set<String> permissionsOfUser(String userId) {
        return new LinkedHashSet<>(jdbc.query(Q_USER_PERMS, (rs, n) -> rs.getString(1), userId));
    }

    @Override public Map<String, Set<String>> roleIncludes() {
        Map<String, Set<String>> m = new TreeMap<>();
        jdbc.query(Q_INCLUDES, rs -> { m.computeIfAbsent(rs.getString("role_code"), k -> new LinkedHashSet<>()).add(rs.getString("included_code")); });
        return m;
    }

    @Override public void setRoleIncludes(String role, Set<String> included) {
        jdbc.update(Q_DEL_INCLUDES, role);
        for (String r : included) jdbc.update(Q_INS_INCLUDE, role, r);
    }
}
