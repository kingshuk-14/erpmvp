package com.alphaxine.alphavyne.platform.testsupport;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.iam.internal.IamStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

public class InMemoryIamStore implements IamStore {
    private final Map<String, User> users = new LinkedHashMap<>();
    private final Map<String, Set<String>> userRoles = new HashMap<>();
    private final Map<String, Map<String, Set<String>>> userScopes = new HashMap<>();
    private final Map<String, Role> roles = new TreeMap<>();
    private final Map<String, Set<String>> rolePerms = new HashMap<>();
    private final Map<String, PermissionDef> perms = new TreeMap<>();

    @Override public synchronized int countUsers() { return users.size(); }
    @Override public synchronized List<User> users() { return users.values().stream().sorted(Comparator.comparing(User::username)).toList(); }
    @Override public synchronized Optional<User> user(String id) { return Optional.ofNullable(users.get(id)); }
    @Override public synchronized Optional<User> userByUsername(String n) { return users.values().stream().filter(u -> u.username().equals(n)).findFirst(); }
    @Override public synchronized void insertUser(User u) {
        if (userByUsername(u.username()).isPresent()) throw new IllegalStateException("duplicate username (unique index)");
        users.put(u.id(), u);
    }
    @Override public synchronized void updateUser(User u) { users.put(u.id(), u); }   // like the SQL: writes every mutable column
    @Override public synchronized void recordLoginFailure(String id, int threshold, Instant lockedUntil) {
        User u = users.get(id);
        int f = u.failedAttempts() + 1;
        users.put(id, new User(u.id(), u.username(), u.displayName(), u.email(), u.passwordHash(), u.authSource(), u.active(), f, f >= threshold ? lockedUntil : u.lockedUntil(), u.createdAt()));
    }
    @Override public synchronized void recordLoginSuccess(String id) {
        User u = users.get(id);
        users.put(id, new User(u.id(), u.username(), u.displayName(), u.email(), u.passwordHash(), u.authSource(), u.active(), 0, null, u.createdAt()));
    }
    @Override public synchronized Set<String> userRoles(String id) { return new TreeSet<>(userRoles.getOrDefault(id, Set.of())); }
    @Override public synchronized Map<String, Set<String>> allUserRoles() { Map<String, Set<String>> m = new HashMap<>(); userRoles.forEach((k, v) -> m.put(k, new TreeSet<>(v))); return m; }
    @Override public synchronized void setUserRoles(String id, Set<String> r) {
        for (String c : r) if (!roles.containsKey(c)) throw new IllegalStateException("FK violation: role " + c);
        userRoles.put(id, new TreeSet<>(r));
    }
    @Override public synchronized Map<String, Set<String>> userScopes(String id) { Map<String, Set<String>> m = new TreeMap<>(); userScopes.getOrDefault(id, Map.of()).forEach((k, v) -> m.put(k, new TreeSet<>(v))); return m; }
    @Override public synchronized Map<String, Map<String, Set<String>>> allUserScopes() { Map<String, Map<String, Set<String>>> m = new HashMap<>(); userScopes.keySet().forEach(k -> m.put(k, userScopes(k))); return m; }
    @Override public synchronized void setUserScopes(String id, Map<String, Set<String>> s) { Map<String, Set<String>> c = new TreeMap<>(); s.forEach((k, v) -> c.put(k, new TreeSet<>(v))); userScopes.put(id, c); }
    @Override public synchronized List<Role> roles() { return new ArrayList<>(roles.values()); }
    @Override public synchronized Optional<Role> role(String c) { return Optional.ofNullable(roles.get(c)); }
    @Override public synchronized void insertRole(Role r) { if (roles.putIfAbsent(r.code(), r) != null) throw new IllegalStateException("duplicate role"); }
    @Override public synchronized Map<String, Set<String>> rolePermissions() { Map<String, Set<String>> m = new HashMap<>(); rolePerms.forEach((k, v) -> m.put(k, new TreeSet<>(v))); return m; }
    @Override public synchronized void setRolePermissions(String role, Set<String> p) {
        for (String c : p) if (!perms.containsKey(c)) throw new IllegalStateException("FK violation: permission " + c);
        rolePerms.put(role, new TreeSet<>(p));
    }
    @Override public synchronized void upsertPermissions(List<PermissionDef> defs) { defs.forEach(d -> perms.put(d.code(), d)); }
    @Override public synchronized List<PermissionDef> permissions() { return new ArrayList<>(perms.values()); }
    private final Map<String, Set<String>> includes = new TreeMap<>();
    @Override public synchronized Set<String> permissionsOfUser(String id) {
        Set<String> out = new TreeSet<>();
        java.util.ArrayDeque<String> todo = new java.util.ArrayDeque<>(userRoles.getOrDefault(id, Set.of()));
        Set<String> seen = new java.util.HashSet<>();
        while (!todo.isEmpty()) {
            String r = todo.pop();
            if (!seen.add(r)) continue;
            out.addAll(rolePerms.getOrDefault(r, Set.of()));
            todo.addAll(includes.getOrDefault(r, Set.of()));
        }
        return out;
    }
    @Override public synchronized Map<String, Set<String>> roleIncludes() { Map<String, Set<String>> m = new TreeMap<>(); includes.forEach((k, v) -> m.put(k, new TreeSet<>(v))); return m; }
    @Override public synchronized void setRoleIncludes(String role, Set<String> inc) {
        for (String c : inc) if (!roles.containsKey(c)) throw new IllegalStateException("FK violation: role " + c);
        if (inc.isEmpty()) includes.remove(role); else includes.put(role, new TreeSet<>(inc));
    }
}
