package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The wave-1 account tools in one place: last sign-in and inactive users (PLATFORM-023), "why was I denied" (PLATFORM-011), composite roles (PLATFORM-002), identity-provider group mapping
 * (PLATFORM-019), server-side sessions with idle timeout and revocation (PLATFORM-022) and access-review campaigns (PLATFORM-013). Every switch defaults to off; every change is audited.
 */
@Service
public class AccessService {
    static final Duration TOUCH_EVERY = Duration.ofSeconds(60);
    private final IamStore iam;
    private final AccessStore store;
    private final ConfigApi config;
    private final AuditLog audit;
    private final Clock clock;
    private SodGuard sodGuard;

    public AccessService(IamStore iam, AccessStore store, ConfigApi config, AuditLog audit, Clock clock, IamService service) {
        this.iam = iam; this.store = store; this.config = config; this.audit = audit; this.clock = clock;
        service.setAccess(this);
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setSodGuard(SodGuard g) { this.sodGuard = g; }

    /** Further scope dimensions an administrator has declared (upper case, shaped like a code). */
    boolean extraScopeType(String type) {
        return type != null && type.matches("[A-Z][A-Z0-9_]{1,29}") && config.stringList(IamConfigKeys.SCOPE_TYPES, "*").contains(type);
    }

    private Instant now() { return clock.instant(); }

    private boolean on(String key) { return config.bool(key, "*"); }

    // ---- sign-in activity (PLATFORM-023) ----------------------------------------------------------------------------------------

    void onLogin(String userId) { try { store.recordLogin(userId, now()); } catch (RuntimeException ignored) { /* an activity note never blocks a sign-in */ } }

    void onFailure(String userId) { try { store.recordFailure(userId, now()); } catch (RuntimeException ignored) { /* ditto */ } }

    public record ActivityRow(String username, String displayName, boolean active, boolean locked, String authSource, String lastLoginAt, String lastFailedAt, long loginCount, int failedAttempts, boolean inactive, long daysSinceLogin) {}

    @Transactional(readOnly = true)
    public Map<String, Object> activityReport() {
        Instant now = now();
        long inactiveDays = config.number(IamConfigKeys.INACTIVE_DAYS, "*");
        Map<String, AccessStore.Activity> act = store.activity();
        List<ActivityRow> rows = new ArrayList<>();
        long locked = 0, inactive = 0, never = 0;
        for (IamStore.User u : iam.users()) {
            AccessStore.Activity a = act.get(u.id());
            Instant last = a == null ? null : a.lastLoginAt();
            boolean lockedNow = u.lockedUntil() != null && u.lockedUntil().isAfter(now);
            long days = last == null ? -1 : Duration.between(last, now).toDays();
            boolean idle = u.active() && inactiveDays > 0 && (last == null ? Duration.between(u.createdAt(), now).toDays() >= inactiveDays : days >= inactiveDays);
            if (lockedNow) locked++;
            if (idle) inactive++;
            if (last == null && u.active()) never++;
            rows.add(new ActivityRow(u.username(), u.displayName(), u.active(), lockedNow, u.authSource(), last == null ? null : last.toString(), a == null || a.lastFailedAt() == null ? null : a.lastFailedAt().toString(),
                    a == null ? 0 : a.loginCount(), u.failedAttempts(), idle, days));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("users", rows); out.put("locked", locked); out.put("inactive", inactive); out.put("neverSignedIn", never); out.put("inactiveAfterDays", inactiveDays);
        return out;
    }

    // ---- why was I denied (PLATFORM-011) ------------------------------------------------------------------------------------------

    public record Explanation(String user, String permission, boolean granted, boolean permissionExists, List<String> userRoles, List<String> grantedByRoles, List<String> rolesThatWouldGrant, String hint) {}

    @Transactional(readOnly = true)
    public Explanation explain(String username, String permission) {
        IamStore.User u = iam.userByUsername(username == null ? "" : username.trim().toLowerCase(java.util.Locale.ROOT)).orElseThrow(() -> new PlatformException.NotFound("No such user."));
        boolean exists = iam.permissions().stream().anyMatch(p -> p.code().equals(permission));
        Set<String> mine = iam.userRoles(u.id());
        Map<String, Set<String>> eff = iam.effectiveRolePermissions();
        List<String> via = new ArrayList<>(), would = new ArrayList<>();
        for (Map.Entry<String, Set<String>> e : eff.entrySet()) {
            if (!e.getValue().contains(permission)) continue;
            if (mine.contains(e.getKey()) || includedBy(mine, e.getKey())) via.add(e.getKey()); else would.add(e.getKey());
        }
        boolean granted = iam.permissionsOfUser(u.id()).contains(permission);
        String hint = !exists ? "No such permission in the catalogue." : granted ? "The user holds it through " + via + "." : !u.active() ? "The account is switched off." : would.isEmpty() ? "No role holds this permission; add it to a role (Admin Console > Users and roles)." : "Give the user one of the roles " + would + ", or add the permission to one of their roles.";
        return new Explanation(u.username(), permission, granted, exists, new ArrayList<>(new TreeSet<>(mine)), via, would, hint);
    }

    private boolean includedBy(Set<String> mine, String target) {
        Map<String, Set<String>> inc = iam.roleIncludes();
        java.util.ArrayDeque<String> todo = new java.util.ArrayDeque<>(mine);
        Set<String> seen = new java.util.HashSet<>();
        while (!todo.isEmpty()) {
            String r = todo.pop();
            if (!seen.add(r)) continue;
            if (r.equals(target)) return true;
            todo.addAll(inc.getOrDefault(r, Set.of()));
        }
        return false;
    }

    // ---- composite roles (PLATFORM-002) ---------------------------------------------------------------------------------------------

    public record CompositeView(String role, List<String> includes, List<String> effectivePermissions) {}

    @Transactional(readOnly = true)
    public List<CompositeView> composites() {
        Map<String, Set<String>> inc = iam.roleIncludes(), eff = iam.effectiveRolePermissions();
        List<CompositeView> out = new ArrayList<>();
        for (Map.Entry<String, Set<String>> e : inc.entrySet()) out.add(new CompositeView(e.getKey(), new ArrayList<>(new TreeSet<>(e.getValue())), new ArrayList<>(eff.getOrDefault(e.getKey(), Set.of()))));
        return out;
    }

    @Transactional
    public CompositeView setIncludes(String role, List<String> included, String actor) {
        IamStore.Role r = iam.role(role).orElseThrow(() -> new PlatformException.NotFound("Role not found."));
        if (IamService.ADMIN_ROLE.equals(r.code())) throw new PlatformException.Invalid("ADMIN already holds every permission and cannot include roles.");
        Set<String> want = new TreeSet<>();
        if (included != null) for (String c : included) if (c != null && !c.isBlank()) want.add(c.trim());
        List<String> errors = new ArrayList<>();
        for (String c : want) {
            if (iam.role(c).isEmpty()) errors.add("Unknown role: " + c);
            else if (IamService.ADMIN_ROLE.equals(c)) errors.add("ADMIN cannot be included in another role.");
            else if (c.equals(role)) errors.add("A role cannot include itself.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Set<String>> all = iam.roleIncludes();
        all.put(role, want);
        for (String c : want) if (reaches(all, c, role, new LinkedHashSet<>())) throw new PlatformException.Invalid("Including " + c + " in " + role + " would make the roles include each other.");
        Set<String> before = iam.roleIncludes().getOrDefault(role, Set.of());
        iam.setRoleIncludes(role, want);
        if (sodGuard != null) sodGuard.afterRoleChange(role);
        audit.record(AuditEvent.of(actor, "iam", "ROLE_INCLUDES_CHANGED", "role", role).withBefore(Map.of("includes", new ArrayList<>(new TreeSet<>(before)))).withAfter(Map.of("includes", new ArrayList<>(want))));
        return composites().stream().filter(v -> v.role().equals(role)).findFirst().orElse(new CompositeView(role, List.of(), new ArrayList<>(iam.effectiveRolePermissions().getOrDefault(role, Set.of()))));
    }

    private static boolean reaches(Map<String, Set<String>> g, String from, String target, Set<String> seen) {
        if (from.equals(target)) return true;
        if (!seen.add(from)) return false;
        for (String n : g.getOrDefault(from, Set.of())) if (reaches(g, n, target, seen)) return true;
        return false;
    }

    // ---- group mapping (PLATFORM-019) --------------------------------------------------------------------------------------------------

    public record GroupView(String group, List<String> roles) {}

    @Transactional(readOnly = true)
    public List<GroupView> groups() {
        List<GroupView> out = new ArrayList<>();
        store.groupRoles().forEach((g, r) -> out.add(new GroupView(g, new ArrayList<>(new TreeSet<>(r)))));
        return out;
    }

    @Transactional
    public GroupView setGroup(String group, List<String> roles, String actor) {
        if (group == null || group.isBlank() || group.length() > 200) throw new PlatformException.Invalid("Group name is required (up to 200 characters).");
        Set<String> want = new TreeSet<>();
        if (roles != null) for (String c : roles) if (c != null && !c.isBlank()) want.add(c.trim());
        List<String> errors = new ArrayList<>();
        for (String c : want) {
            if (iam.role(c).isEmpty()) errors.add("Unknown role: " + c);
            else if (IamService.ADMIN_ROLE.equals(c)) errors.add("ADMIN cannot be assigned from an identity-provider group: assign it by hand.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        store.setGroupRoles(group.trim(), want);
        audit.record(AuditEvent.of(actor, "iam", "GROUP_MAPPING_CHANGED", "group", group.trim()).withAfter(Map.of("roles", new ArrayList<>(want))));
        return new GroupView(group.trim(), new ArrayList<>(want));
    }

    /** At each OIDC sign-in: the roles that appear anywhere in the mapping follow the user's groups; every other role is left as it is. */
    void applyGroups(IamStore.User u, Map<String, Object> claims) {
        if (!on(IamConfigKeys.GROUP_MAPPING)) return;
        Map<String, Set<String>> map = store.groupRoles();
        if (map.isEmpty()) return;
        Set<String> groups = new LinkedHashSet<>();
        Object g = claims.get(config.string(IamConfigKeys.GROUP_CLAIM, "*").isBlank() ? "groups" : config.string(IamConfigKeys.GROUP_CLAIM, "*"));
        if (g instanceof java.util.Collection<?> c) for (Object o : c) groups.add(String.valueOf(o)); else if (g instanceof String s && !s.isBlank()) groups.add(s);
        Set<String> managed = new TreeSet<>(), wanted = new TreeSet<>();
        map.forEach((grp, roles) -> { managed.addAll(roles); if (groups.contains(grp)) wanted.addAll(roles); });
        managed.remove(IamService.ADMIN_ROLE); wanted.remove(IamService.ADMIN_ROLE);
        Set<String> cur = iam.userRoles(u.id()), next = new TreeSet<>(cur);
        next.removeAll(managed); next.addAll(wanted);
        if (next.equals(cur)) return;
        iam.setUserRoles(u.id(), next);
        if (sodGuard != null) sodGuard.afterUserChange(u.id(), u.username());
        audit.record(AuditEvent.of(u.username(), "iam", "ROLES_FROM_GROUPS", "user", u.id()).withBefore(Map.of("roles", new ArrayList<>(cur))).withAfter(Map.of("roles", new ArrayList<>(next))).withDetail("identity-provider groups " + groups));
    }

    // ---- sessions (PLATFORM-022) -------------------------------------------------------------------------------------------------------

    private static final ThreadLocal<String> CURRENT_KEY = new ThreadLocal<>();

    public boolean tracking() { return on(IamConfigKeys.SESSION_TRACKING); }

    void onSession(String id, String userId, Instant expiresAt) {
        if (!tracking() || id == null) return;
        Instant n = now();
        store.insertSession(new AccessStore.Session(id, userId, n, n, expiresAt, null, null, null));
        long max = config.number(IamConfigKeys.SESSION_MAX, "*");
        if (max > 0) {
            List<AccessStore.Session> mine = store.sessions(true, n, 10000).stream().filter(x -> x.userId().equals(userId)).toList();   // newest first
            for (int i = (int) max; i < mine.size(); i++) {
                if (store.revokeSession(mine.get(i).id(), "system", n, "More than " + max + " sessions at once")) audit.record(AuditEvent.of("system", "iam", "SESSION_LIMIT_ENDED", "user", userId).withDetail("oldest session ended: limit " + max));
            }
        }
    }

    private static String key(Map<String, Object> claims) {
        Object jti = claims.get("jti");
        if (jti != null && !String.valueOf(jti).isBlank()) return String.valueOf(jti);
        try {
            String raw = claims.get("sub") + "|" + claims.get("iat");
            return "h-" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8))).substring(0, 32);
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    /** Called with every authenticated request while tracking is on: throws 401 for a revoked, unknown (local mode) or idle session. */
    void checkSession(Map<String, Object> claims, IamStore.User u, boolean oidc) {
        String id = key(claims);
        CURRENT_KEY.set(id);                                  // so that the sign-out endpoint of THIS request knows which session to end
        if (!tracking()) return;
        Instant n = now();
        AccessStore.Session s = store.session(id).orElse(null);
        if (s == null) {
            if (!oidc) throw new PlatformException.Unauthorized("Invalid or expired token.");   // fail closed: a local token that was not issued while tracking was on has no session
            Object exp = claims.get("exp");
            Instant e = exp instanceof Instant i ? i : exp instanceof Number x ? Instant.ofEpochSecond(x.longValue()) : n.plus(Duration.ofHours(8));
            store.insertSession(new AccessStore.Session(id, u.id(), n, n, e, null, null, null));
            return;
        }
        if (s.revokedAt() != null || !s.expiresAt().isAfter(n) || !s.userId().equals(u.id())) throw new PlatformException.Unauthorized("Invalid or expired token.");
        long idle = config.number(IamConfigKeys.SESSION_IDLE, "*");
        if (idle > 0 && Duration.between(s.lastSeenAt(), n).toMinutes() >= idle) {
            store.revokeSession(id, "system", n, "IDLE");
            throw new PlatformException.Unauthorized("Your session ended after " + idle + " minutes without activity. Sign in again.");
        }
        if (Duration.between(s.lastSeenAt(), n).compareTo(TOUCH_EVERY) >= 0) store.touchSession(id, n);
    }

    /** Ends the session the current request was authenticated with (sign out). With tracking off nothing can be ended on the server and the browser simply forgets the token. */
    @Transactional
    public boolean logoutCurrent(String actor) {
        String id = CURRENT_KEY.get();
        CURRENT_KEY.remove();
        audit.record(AuditEvent.of(actor, "iam", "LOGOUT", "session", id));
        if (!tracking() || id == null) return false;
        return store.revokeSession(id, actor, now(), "LOGOUT");
    }

    void revokeUser(String userId, String by, String reason) { try { store.revokeUserSessions(userId, by, now(), reason); } catch (RuntimeException ignored) { /* the password change itself must not fail */ } }

    public record SessionRow(String id, String username, String createdAt, String lastSeenAt, String expiresAt, String state, String revokedBy, String reason) {}

    @Transactional(readOnly = true)
    public Map<String, Object> sessions(boolean openOnly) {
        Map<String, String> names = new LinkedHashMap<>();
        for (IamStore.User u : iam.users()) names.put(u.id(), u.username());
        Instant n = now();
        List<SessionRow> rows = new ArrayList<>();
        for (AccessStore.Session s : store.sessions(openOnly, n, 500)) {
            String st = s.revokedAt() != null ? "REVOKED" : s.expiresAt().isAfter(n) ? "OPEN" : "EXPIRED";
            rows.add(new SessionRow(s.id(), names.getOrDefault(s.userId(), s.userId()), s.createdAt().toString(), s.lastSeenAt().toString(), s.expiresAt().toString(), st, s.revokedBy(), s.revokeReason()));
        }
        return Map.of("tracking", tracking(), "idleMinutes", config.number(IamConfigKeys.SESSION_IDLE, "*"), "sessions", rows);
    }

    @Transactional
    public int revoke(String sessionIdOrNull, String username, String actor) {
        int n = 0;
        if (sessionIdOrNull != null && !sessionIdOrNull.isBlank()) n = store.revokeSession(sessionIdOrNull, actor, now(), "ADMIN") ? 1 : 0;
        else {
            IamStore.User u = iam.userByUsername(username == null ? "" : username.trim().toLowerCase(java.util.Locale.ROOT)).orElseThrow(() -> new PlatformException.NotFound("No such user."));
            n = store.revokeUserSessions(u.id(), actor, now(), "ADMIN");
        }
        audit.record(AuditEvent.of(actor, "iam", "SESSIONS_REVOKED", "session", sessionIdOrNull == null ? String.valueOf(username) : sessionIdOrNull).withDetail(n + " session(s)"));
        return n;
    }

    // ---- access reviews (PLATFORM-013) -----------------------------------------------------------------------------------------------------

    public record StartRequest(String name, String dueDate, String reviewer, String role, Boolean includeInactive) {}

    public record CampaignView(long id, String name, String status, String dueDate, String createdBy, String createdAt, long total, long pending, long confirmed, long revoked) {}

    private CampaignView view(AccessStore.Campaign c) {
        List<AccessStore.Item> items = store.items(c.id());
        return new CampaignView(c.id(), c.name(), c.status(), c.dueDate() == null ? null : c.dueDate().toString(), c.createdBy(), c.createdAt().toString(), items.size(),
                items.stream().filter(i -> "PENDING".equals(i.decision())).count(), items.stream().filter(i -> "CONFIRMED".equals(i.decision())).count(), items.stream().filter(i -> "REVOKED".equals(i.decision())).count());
    }

    @Transactional(readOnly = true)
    public List<CampaignView> campaigns() { return store.campaigns().stream().map(this::view).toList(); }

    /** Starts a campaign: one item per active user (optionally only holders of one role), each with the roles and scopes as they are now as the evidence. The reviewer never reviews themselves. */
    @Transactional
    public Map<String, Object> start(StartRequest q, Principal by) {
        if (q == null || q.name() == null || q.name().isBlank()) throw new PlatformException.Invalid("A campaign name is required.");
        String reviewer = q.reviewer() == null || q.reviewer().isBlank() ? by.username() : q.reviewer().trim().toLowerCase(java.util.Locale.ROOT);
        if (iam.userByUsername(reviewer).filter(IamStore.User::active).isEmpty()) throw new PlatformException.Invalid("The reviewer " + reviewer + " is not an active user.");
        LocalDate due = null;
        if (q.dueDate() != null && !q.dueDate().isBlank()) {
            try { due = LocalDate.parse(q.dueDate().trim()); } catch (java.time.format.DateTimeParseException e) { throw new PlatformException.Invalid("The due date must be YYYY-MM-DD."); }
        }
        AccessStore.Campaign c = store.insertCampaign(new AccessStore.Campaign(0, q.name().trim(), "OPEN", due, by.username(), now(), null, null));
        Map<String, Set<String>> roles = iam.allUserRoles();
        Map<String, Map<String, Set<String>>> scopes = iam.allUserScopes();
        List<AccessStore.Item> items = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        for (IamStore.User u : iam.users()) {
            if (!u.active() && !Boolean.TRUE.equals(q.includeInactive())) continue;
            Set<String> r = roles.getOrDefault(u.id(), Set.of());
            if (q.role() != null && !q.role().isBlank() && !r.contains(q.role().trim())) continue;
            String rev = reviewer.equals(u.username()) ? by.username() : reviewer;
            if (rev.equals(u.username())) { skipped.add(u.username()); continue; }
            Map<String, Object> snap = new LinkedHashMap<>();
            snap.put("roles", new ArrayList<>(new TreeSet<>(r)));
            Map<String, List<String>> sc = new TreeMap<>();
            scopes.getOrDefault(u.id(), Map.of()).forEach((k, v) -> sc.put(k, new ArrayList<>(new TreeSet<>(v))));
            snap.put("scopes", sc); snap.put("permissions", iam.permissionsOfUser(u.id()).size());
            items.add(new AccessStore.Item(0, c.id(), u.id(), u.username(), rev, Json.write(snap), "PENDING", null, null, null));
        }
        store.insertItems(items);
        audit.record(AuditEvent.of(by.username(), "iam", "RECERT_STARTED", "recert_campaign", String.valueOf(c.id())).withDetail(items.size() + " users, reviewer " + reviewer));
        return Map.of("campaign", view(c), "skippedSelfReview", skipped);
    }

    /** The items a reviewer must decide (all open campaigns), or every item of one campaign for a manager/auditor. */
    @Transactional(readOnly = true)
    public Map<String, Object> campaign(long id, Principal by) {
        AccessStore.Campaign c = store.campaign(id).orElseThrow(() -> new PlatformException.NotFound("Campaign not found."));
        boolean all = by.has(IamAccessPermissionsRef.READ);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (AccessStore.Item i : store.items(id)) {
            if (!all && !i.reviewer().equals(by.username())) continue;
            rows.add(itemView(i));
        }
        return Map.of("campaign", view(c), "items", rows);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> myReviews(Principal by) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (AccessStore.Campaign c : store.campaigns()) {
            if (!"OPEN".equals(c.status())) continue;
            for (AccessStore.Item i : store.items(c.id())) if (i.reviewer().equals(by.username()) && "PENDING".equals(i.decision())) { Map<String, Object> m = itemView(i); m.put("campaign", c.name()); rows.add(m); }
        }
        return rows;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> itemView(AccessStore.Item i) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", i.id()); m.put("campaignId", i.campaignId()); m.put("username", i.username()); m.put("reviewer", i.reviewer()); m.put("decision", i.decision()); m.put("decidedBy", i.decidedBy());
        m.put("decidedAt", i.decidedAt() == null ? null : i.decidedAt().toString()); m.put("comment", i.comment()); m.put("snapshot", Json.parseObject(i.snapshot()));
        return m;
    }

    @Transactional
    public Map<String, Object> decide(long itemId, String decision, String comment, Principal by) {
        AccessStore.Item i = store.item(itemId).orElseThrow(() -> new PlatformException.NotFound("Review item not found."));
        String d = decision == null ? "" : decision.trim().toUpperCase(java.util.Locale.ROOT);
        if (!d.equals("CONFIRMED") && !d.equals("REVOKED")) throw new PlatformException.Invalid("The decision is CONFIRMED or REVOKED.");
        if (!i.reviewer().equals(by.username())) throw new PlatformException.Forbidden("This review is assigned to " + i.reviewer() + ".");
        if (i.username().equals(by.username())) throw new PlatformException.Forbidden("Nobody reviews their own access.");
        AccessStore.Campaign c = store.campaign(i.campaignId()).orElseThrow();
        if (!"OPEN".equals(c.status())) throw new PlatformException.Conflict("The campaign is closed.");
        if (d.equals("REVOKED") && (comment == null || comment.isBlank())) throw new PlatformException.Invalid("Say why the access is revoked.");
        if (!store.decide(itemId, d, by.username(), now(), comment == null ? null : comment.trim())) throw new PlatformException.Conflict("This item was already decided.");
        audit.record(AuditEvent.of(by.username(), "iam", "RECERT_" + d, "recert_item", String.valueOf(itemId)).withDetail(i.username()));
        return itemView(store.item(itemId).orElseThrow());
    }

    /** Closes the campaign; with {@code apply} the roles of every REVOKED user are removed and their sessions ended. Items still PENDING change nothing and are reported. */
    @Transactional
    public Map<String, Object> close(long id, boolean apply, Principal by) {
        AccessStore.Campaign c = store.campaign(id).orElseThrow(() -> new PlatformException.NotFound("Campaign not found."));
        if (!"OPEN".equals(c.status())) throw new PlatformException.Conflict("The campaign is already closed.");
        List<String> removed = new ArrayList<>(), pending = new ArrayList<>();
        for (AccessStore.Item i : store.items(id)) {
            if ("PENDING".equals(i.decision())) pending.add(i.username());
            if (apply && "REVOKED".equals(i.decision())) {
                Set<String> before = iam.userRoles(i.userId());
                iam.setUserRoles(i.userId(), Set.of());
                store.revokeUserSessions(i.userId(), by.username(), now(), "RECERT");
                audit.record(AuditEvent.of(by.username(), "iam", "RECERT_ACCESS_REMOVED", "user", i.userId()).withBefore(Map.of("roles", new ArrayList<>(before))).withDetail("campaign " + id));
                removed.add(i.username());
            }
        }
        store.closeCampaign(id, by.username(), now());
        audit.record(AuditEvent.of(by.username(), "iam", "RECERT_CLOSED", "recert_campaign", String.valueOf(id)).withDetail(removed.size() + " removed, " + pending.size() + " not reviewed"));
        return Map.of("campaign", view(store.campaign(id).orElseThrow()), "accessRemoved", removed, "notReviewed", pending);
    }
}
