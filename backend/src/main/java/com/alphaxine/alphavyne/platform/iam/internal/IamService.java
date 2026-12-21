package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.Validation;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IamService implements com.alphaxine.alphavyne.platform.iam.api.LimitedAccounts, com.alphaxine.alphavyne.platform.iam.api.PrincipalLookup {
    static final Pattern USERNAME = Pattern.compile("[a-z0-9][a-z0-9._@-]{1,63}");
    static final Pattern ROLE_CODE = Pattern.compile("[A-Z][A-Z0-9_]{1,39}");
    static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
    static final Set<String> SCOPE_TYPES = Set.of(Principal.SCOPE_COMPANY_CODE, Principal.SCOPE_PLANT);
    public static final String ADMIN_ROLE = "ADMIN";

    private final IamStore store;
    private final PasswordHasher hasher;
    private final LocalTokenService tokens;
    private final AuthSettings settings;
    private final AuditLog audit;
    private final Clock clock;
    private final String dummyHash;
    private final SecurityPolicyService policy;
    private final MfaGate gate;
    private final SecurityStore sec;

    public IamService(IamStore store, PasswordHasher hasher, LocalTokenService tokens,
                      AuthSettings settings, AuditLog audit, Clock clock,
                      SecurityPolicyService policy, MfaGate gate, SecurityStore sec) {
        this.policy = policy;
        this.gate = gate;
        this.sec = sec;
        this.store = store;
        this.hasher = hasher;
        this.tokens = tokens;
        this.settings = settings;
        this.audit = audit;
        this.clock = clock;
        this.dummyHash = hasher.hash("not-a-real-password");
    }

    public AuthSettings settings() { return settings; }

    private SodGuard sodGuard;

    /** Set by the segregation-of-duties service (kept out of the constructor so existing wiring is unchanged). */
    public void setSodGuard(SodGuard g) { this.sodGuard = g; }

    private AccessService access;
    private ServiceAccountService serviceAccounts;
    private FirefighterService firefighter;

    /** Set by the service-account service (PLATFORM-014); absent in tests that build the service by hand. */
    public void setServiceAccounts(ServiceAccountService s) { this.serviceAccounts = s; }

    /** Set by the emergency-access service (PLATFORM-010). */
    public void setFirefighter(FirefighterService f) { this.firefighter = f; }

    /** Set by the wave-1 account tools (activity, sessions, group mapping); absent in tests that build the service by hand. */
    public void setAccess(AccessService a) { this.access = a; }

    // ---- authentication ------------------------------------------------------------------------

    /**
     * Either a signed-in session (token set) or, when MFA is required, a challenge: {@code mfaToken} is a short-lived token that is
     * accepted ONLY by the MFA endpoints (never as an API bearer token) and {@code enrolmentRequired} tells the UI to enrol first.
     */
    public record LoginResult(String token, long expiresAt, Principal principal, String mfaToken, boolean enrolmentRequired) {
        public LoginResult(String token, long expiresAt, Principal principal) { this(token, expiresAt, principal, null, false); }
        public boolean mfaRequired() { return mfaToken != null; }
    }

    public static final String MFA_PENDING = "mfa_pending";
    static final Duration MFA_CHALLENGE_TTL = Duration.ofMinutes(5);

    /** Not transactional on purpose: failure counters and the audit of a failed login must survive the exception. */
    public LoginResult login(String username, String password) {
        if (settings.oidc()) throw new PlatformException.NotFound("Local login is disabled; sign in through the identity provider.");
        String name = norm(username);
        IamStore.User u = name == null ? null : store.userByUsername(name).filter(x -> "LOCAL".equals(x.authSource())).orElse(null);
        boolean passwordOk = hasher.verify(password == null ? "" : password, u != null ? u.passwordHash() : dummyHash);
        Instant now = clock.instant();
        boolean locked = u != null && u.lockedUntil() != null && u.lockedUntil().isAfter(now);
        if (u == null || !passwordOk || !u.active() || locked) {
            if (u != null && !locked && u.active()) {
                store.recordLoginFailure(u.id(), policy.maxFailedAttempts(), now.plus(policy.lockDuration()));
            }
            if (u != null && access != null) access.onFailure(u.id());
            audit.record(AuditEvent.of(name == null ? "(unknown)" : name, "iam", "LOGIN_FAILED", "user",
                    u == null ? null : u.id()).withDetail(locked ? "account locked" : u == null ? "unknown user" : "bad credentials or inactive"));
            throw new PlatformException.Unauthorized("Invalid username or password.");
        }
        Principal p = principalOf(u);
        if (p.has(com.alphaxine.alphavyne.platform.iam.api.IamPermissions.ADMIN_CONSOLE) && passwordExpired(u, now)) {
            audit.record(AuditEvent.of(u.username(), "iam", "LOGIN_REFUSED_PASSWORD_EXPIRED", "user", u.id())
                    .withDetail("administrator password older than " + policy.adminMaxAgeDays() + " days"));
            throw new PlatformException.Unauthorized("Your password has expired: administrator passwords must be changed at least every " + policy.adminMaxAgeDays()
                    + " days. Ask another administrator to reset it (Users, Reset password).");
        }
        if (gate.required(u, p.permissions())) {
            boolean enrolled = sec.mfa(u.id()).map(SecurityStore.Mfa::confirmed).orElse(false);
            LocalTokenService.Issued c = tokens.issue(u.id(), u.username(), Map.of(MFA_PENDING, true), MFA_CHALLENGE_TTL);
            audit.record(AuditEvent.of(u.username(), "iam", "MFA_CHALLENGE", "user", u.id()).withDetail(enrolled ? "verify" : "enrolment required"));
            return new LoginResult(null, 0, null, c.token(), !enrolled);
        }
        return completeLogin(u, List.of("pwd"));
    }

    /** True when the password of an administrator-console user is older than the policy maximum (age = newest history entry, else the account's creation). */
    boolean passwordExpired(IamStore.User u, Instant now) {
        Instant since = sec.lastPasswordChange(u.id()).orElse(u.createdAt());
        return since.plus(Duration.ofDays(policy.adminMaxAgeDays())).isBefore(now);
    }

    /** Final step of a local sign-in (after the password and, when required, the second factor): resets counters, audits, issues the session token. */
    public LoginResult completeLogin(IamStore.User u, List<String> amr) {
        store.recordLoginSuccess(u.id());
        audit.record(AuditEvent.of(u.username(), "iam", "LOGIN", "user", u.id()).withDetail("amr=" + String.join(",", amr)));
        Principal p = principalOf(u);
        LocalTokenService.Issued t = tokens.issue(u.id(), u.username(), Map.of("amr", amr), tokenTtl(p.permissions()));
        if (access != null) {
            access.onLogin(u.id());
            access.onSession(t.id(), u.id(), java.time.Instant.ofEpochSecond(t.expiresAtEpochSeconds()));
        }
        return new LoginResult(t.token(), t.expiresAtEpochSeconds(), p);
    }

    /** Session length of an external (customer portal) login: never longer than this, whatever TOKEN_TTL_MINUTES says (WP-13). A security parameter, not a statutory value. */
    static final Duration EXTERNAL_SESSION_TTL = Duration.ofMinutes(30);

    private Duration tokenTtl() { return tokens.defaultTtl(); }

    Duration tokenTtl(Set<String> permissions) {
        Duration d = tokenTtl();
        return com.alphaxine.alphavyne.platform.iam.api.IamPermissions.isExternal(permissions) && d.compareTo(EXTERNAL_SESSION_TTL) > 0 ? EXTERNAL_SESSION_TTL : d;
    }

    /** The "amr" claim (authentication methods references) as a list; empty if absent. */
    public static List<String> amrOf(Map<String, Object> claims) {
        return claims.get("amr") instanceof List<?> l ? l.stream().map(String::valueOf).toList() : List.of();
    }

    /**
     * Maps the claims of an ALREADY VERIFIED token (signature, issuer, audience, expiry are checked by the Spring Security
     * decoder) to the caller, loading current permissions (changes apply immediately).
     */
    public Principal authenticate(Map<String, Object> claims) {
        IamStore.User u;
        if (settings.oidc()) {
            Object un = claims.get(settings.oidcUsernameClaim());
            String name = un instanceof String s ? norm(s) : null;
            if (name == null) throw new PlatformException.Unauthorized("Invalid or expired token.");
            u = store.userByUsername(name).orElse(null);
            if (u == null) {
                if (!settings.autoProvisionOidcUsers()) throw new PlatformException.Unauthorized("No AlphaVyne account for this identity.");
                u = provisionOidcUser(name, claims);
            }
        } else {
            if (serviceAccounts != null && claims.get("sub") instanceof String sub && sub.startsWith(ServiceAccountService.PREFIX)) return serviceAccounts.authenticate(claims);
            if (Boolean.TRUE.equals(claims.get(MFA_PENDING))) throw new PlatformException.Unauthorized("Invalid or expired token.");   // challenge tokens are not sessions
            u = store.user(String.valueOf(claims.get("sub"))).orElse(null);
        }
        if (u == null || !u.active()) throw new PlatformException.Unauthorized("Invalid or expired token.");
        if (access != null) {
            access.checkSession(claims, u, settings.oidc());
            if (settings.oidc()) access.applyGroups(u, claims);
        }
        Principal p = principalOf(u);
        // A-820: until the handed-over / reset password has been replaced the session holds NO permission: only the endpoints that need no permission work (change password, who am I)
        if (!settings.oidc() && sec.passwordMustChange(u.id())) return new Principal(p.userId(), p.username(), p.displayName(), java.util.Set.of(), java.util.Map.of());
        if (settings.oidc() && gate.required(u, p.permissions()) && !mfaAsserted(claims)) {
            audit.record(AuditEvent.of(u.username(), "iam", "MFA_NOT_ASSERTED", "user", u.id())
                    .withDetail("the identity provider's token carries no accepted amr/acr value"));
            throw new PlatformException.Unauthorized("Multi-factor authentication is required.");
        }
        return p;
    }

    /**
     * IdP-asserted MFA. When acr values are configured (OIDC_MFA_ACR_VALUES) ONLY an accepted "acr" counts: the SPA asks the IdP for them with
     * acr_values (step-up), so the assertion is about THIS authentication and cannot be satisfied by a stale or generic "amr" entry. Only when no acr value
     * is configured does the fixed list of "amr" values (RFC 8176) apply (WP-12, A-61). Both lists are configuration.
     */
    boolean mfaAsserted(Map<String, Object> claims) {
        if (!settings.oidcMfaAcrValues().isEmpty()) return claims.get("acr") instanceof String acr && settings.oidcMfaAcrValues().contains(acr);
        for (String a : amrOf(claims)) if (settings.oidcMfaAmrValues().contains(a)) return true;
        return false;
    }

    private IamStore.User provisionOidcUser(String name, Map<String, Object> claims) {
        Object dn = claims.get("name");
        Object em = claims.get("email");
        IamStore.User u = new IamStore.User(UUID.randomUUID().toString(), name,
                dn instanceof String s && !s.isBlank() ? s : name, em instanceof String e ? e : null, null, "OIDC", true,
                0, null, clock.instant());
        store.insertUser(u);
        store.setUserRoles(u.id(), Set.of());
        store.setUserScopes(u.id(), Map.of());
        audit.record(AuditEvent.of(name, "iam", "USER_PROVISIONED", "user", u.id()).withDetail("first OIDC sign-in, no roles"));
        return u;
    }

    @Override
    public java.util.Optional<Principal> activePrincipal(String username) {
        if (username == null || username.isBlank()) return java.util.Optional.empty();
        return store.userByUsername(norm(username)).filter(IamStore.User::active).map(this::principalOf);
    }

    public Principal principalOf(IamStore.User u) {
        java.util.Set<String> perms = store.permissionsOfUser(u.id());
        if (firefighter != null) {
            java.util.Set<String> extra = firefighter.extraPermissions(u.id());
            if (!extra.isEmpty()) { perms = new java.util.LinkedHashSet<>(perms); perms.addAll(extra); }
        }
        return new Principal(u.id(), u.username(), u.displayName(), perms, store.userScopes(u.id()));
    }

    // ---- users ------------------------------------------------------------------------------------

    public record UserView(String id, String username, String displayName, String email, boolean active,
                           String authSource, boolean locked, List<String> roles, Map<String, List<String>> scopes,
                           boolean mfaEnrolled) {}

    public List<UserView> users() {
        Map<String, Set<String>> roles = store.allUserRoles();
        Map<String, Map<String, Set<String>>> scopes = store.allUserScopes();
        Instant now = clock.instant();
        return store.users().stream().map(u -> view(u, roles.getOrDefault(u.id(), Set.of()),
                scopes.getOrDefault(u.id(), Map.of()), now)).toList();
    }

    private UserView view(IamStore.User u, Set<String> roles, Map<String, Set<String>> scopes, Instant now) {
        Map<String, List<String>> sc = new TreeMap<>();
        scopes.forEach((k, v) -> sc.put(k, new TreeSet<>(v).stream().toList()));
        return new UserView(u.id(), u.username(), u.displayName(), u.email(), u.active(), u.authSource(),
                u.lockedUntil() != null && u.lockedUntil().isAfter(now), new TreeSet<>(roles).stream().toList(), sc,
                sec.mfa(u.id()).map(SecurityStore.Mfa::confirmed).orElse(false));
    }

    public record NewUser(String username, String displayName, String email, String password,
                          List<String> roles, Map<String, List<String>> scopes) {}

    @Transactional
    public UserView createUser(NewUser req, String actor) {
        Validation v = Validation.start();
        String name = norm(req.username());
        v.require(name != null && USERNAME.matcher(name).matches(),
                "Username must be 2-64 characters: lower-case letters, digits, . _ @ -");
        v.notBlank(req.displayName(), "Display name");
        v.require(req.email() == null || req.email().isBlank() || EMAIL.matcher(req.email()).matches(), "Email address is not valid.");
        checkPassword(v, req.password(), name);
        Set<String> roles = codes(req.roles());
        Map<String, Set<String>> scopes = checkScopes(v, req.scopes());
        checkRolesExist(v, roles);
        v.check();
        if (store.userByUsername(name).isPresent()) throw new PlatformException.Conflict("Username '" + name + "' already exists.");
        IamStore.User u = new IamStore.User(UUID.randomUUID().toString(), name, req.displayName().trim(),
                blankToNull(req.email()), hasher.hash(req.password()), "LOCAL", true, 0, null, clock.instant());
        store.insertUser(u);
        sec.addPasswordHistory(u.id(), u.passwordHash(), clock.instant());
        store.setUserRoles(u.id(), roles);
        store.setUserScopes(u.id(), scopes);
        if (sodGuard != null) sodGuard.afterUserChange(u.id(), name);
        audit.record(AuditEvent.of(actor, "iam", "USER_CREATED", "user", u.id())
                .withAfter(snapshot(u, roles, scopes)));
        return view(u, roles, scopes, clock.instant());
    }

    @Override
    @Transactional
    public void create(String username, String displayName, String email, String initialPassword, String role, String actor) {
        if (role == null || role.isBlank() || ADMIN_ROLE.equals(role)) throw new PlatformException.Invalid("A limited account needs a non-administrator role.");
        UserView created = createUser(new NewUser(username, displayName, email, initialPassword, List.of(role), Map.of()), actor);
        sec.setPasswordMustChange(created.id(), true);   // A-820: a limited (portal) login is handed over with a password somebody else knows
    }

    /** A-820: true while the user must change the password (the session then holds no permission). */
    /** The user must replace the handed-over password at the next sign-in (A-820); used by the user importer. */
    @Transactional
    public void requirePasswordChange(String userId, String actor) {
        sec.setPasswordMustChange(userId, true);
        audit.record(AuditEvent.of(actor, "iam", "PASSWORD_CHANGE_REQUIRED", "user", userId));
    }

    /** Sign-out: ends the server-side session of the current request when session tracking is on (PLATFORM-022). */
    public boolean logout(String actor) { return access != null && access.logoutCurrent(actor); }

    public boolean passwordChangeRequired(String userId) { return sec.passwordMustChange(userId); }

    @Override
    public boolean initialPasswordReplaced(String username) {
        return store.userByUsername(norm(username)).map(u -> !sec.passwordMustChange(u.id()) && sec.passwordHistory(u.id(), 2).size() > 1).orElse(false);   // A-820: the flag AND the old history test
    }

    @Override
    @Transactional
    public void setActive(String username, boolean active, String actor) {
        IamStore.User u = store.userByUsername(norm(username)).orElseThrow(() -> new PlatformException.NotFound("Login " + username + " not found."));
        updateUser(u.id(), new UserUpdate(null, null, active, null, null), actor);
    }

    public record UserUpdate(String displayName, String email, Boolean active, List<String> roles,
                             Map<String, List<String>> scopes) {}

    @Transactional
    public UserView updateUser(String id, UserUpdate req, String actor) {
        IamStore.User u = store.user(id).orElseThrow(() -> new PlatformException.NotFound("User not found."));
        Set<String> oldRoles = store.userRoles(id);
        Map<String, Set<String>> oldScopes = store.userScopes(id);
        Validation v = Validation.start();
        String dn = req.displayName() == null ? u.displayName() : req.displayName().trim();
        v.notBlank(dn, "Display name");
        v.require(req.email() == null || req.email().isBlank() || EMAIL.matcher(req.email()).matches(), "Email address is not valid.");
        Set<String> roles = req.roles() == null ? oldRoles : codes(req.roles());
        Map<String, Set<String>> scopes = req.scopes() == null ? oldScopes : checkScopes(v, req.scopes());
        checkRolesExist(v, roles);
        boolean active = req.active() == null ? u.active() : req.active();
        v.check();
        boolean wasAdmin = oldRoles.contains(ADMIN_ROLE) && u.active();
        boolean willBeAdmin = roles.contains(ADMIN_ROLE) && active;
        if (wasAdmin && !willBeAdmin && activeAdmins() <= 1) {
            throw new PlatformException.Invalid("At least one active user must keep the ADMIN role.");
        }
        IamStore.User n = u.withProfile(dn, req.email() == null ? u.email() : blankToNull(req.email()), active);
        store.updateUser(n);
        store.setUserRoles(id, roles);
        store.setUserScopes(id, scopes);
        if (sodGuard != null) sodGuard.afterUserChange(id, u.username());
        audit.record(AuditEvent.of(actor, "iam", "USER_UPDATED", "user", id)
                .withBefore(snapshot(u, oldRoles, oldScopes)).withAfter(snapshot(n, roles, scopes)));
        return view(n, roles, scopes, clock.instant());
    }

    @Transactional
    public void resetPassword(String id, String newPassword, String actor) {
        IamStore.User u = store.user(id).orElseThrow(() -> new PlatformException.NotFound("User not found."));
        if (!"LOCAL".equals(u.authSource())) throw new PlatformException.Invalid("This user signs in through the identity provider.");
        Validation v = Validation.start();
        checkPassword(v, newPassword, u.username());
        checkNotReused(v, u, newPassword);
        v.check();
        setPasswordHash(u, newPassword);
        sec.setPasswordMustChange(u.id(), true);   // A-820: the person who sets a password knows it, so the user must replace it at the next sign-in
        if (access != null) access.revokeUser(id, actor, "PASSWORD_RESET");
        audit.record(AuditEvent.of(actor, "iam", "PASSWORD_RESET", "user", id).withDetail("password_must_change set"));
    }

    /** Self-service change: needs the current password (a stolen session alone cannot change it). */
    @Transactional
    public void changePassword(String userId, String current, String newPassword) {
        IamStore.User u = store.user(userId).orElseThrow(() -> new PlatformException.NotFound("User not found."));
        if (!"LOCAL".equals(u.authSource())) throw new PlatformException.Invalid("This user signs in through the identity provider.");
        if (!hasher.verify(current == null ? "" : current, u.passwordHash())) throw new PlatformException.Invalid("The current password is not correct.");
        Validation v = Validation.start();
        checkPassword(v, newPassword, u.username());
        checkNotReused(v, u, newPassword);
        v.check();
        setPasswordHash(u, newPassword);
        sec.setPasswordMustChange(u.id(), false);   // A-820: cleared only by a successful self-service change
        audit.record(AuditEvent.of(u.username(), "iam", "PASSWORD_CHANGED", "user", u.id()));
    }

    private void setPasswordHash(IamStore.User u, String newPassword) {
        String h = hasher.hash(newPassword);
        store.updateUser(u.withPassword(h));
        sec.addPasswordHistory(u.id(), h, clock.instant());
    }

    private void checkNotReused(Validation v, IamStore.User u, String newPassword) {
        int n = policy.passwordHistory();
        if (n <= 0 || newPassword == null) return;
        List<String> recent = new ArrayList<>(sec.passwordHistory(u.id(), n));
        if (u.passwordHash() != null && !recent.contains(u.passwordHash())) recent.add(u.passwordHash());   // accounts older than the history table
        for (String h : recent) {
            if (hasher.verify(newPassword, h)) { v.require(false, "Password was used before; choose one not among the last " + n + " passwords."); return; }
        }
    }

    private long activeAdmins() {
        Map<String, Set<String>> roles = store.allUserRoles();
        return store.users().stream().filter(IamStore.User::active)
                .filter(x -> roles.getOrDefault(x.id(), Set.of()).contains(ADMIN_ROLE)).count();
    }

    private void checkPassword(Validation v, String pw, String username) {
        if (pw == null || pw.length() < policy.passwordMinLength()) {
            v.require(false, "Password must be at least " + policy.passwordMinLength() + " characters.");
        } else if (username != null && pw.toLowerCase(Locale.ROOT).contains(username)) {
            v.require(false, "Password must not contain the username.");
        }
    }

    private Map<String, Object> snapshot(IamStore.User u, Set<String> roles, Map<String, Set<String>> scopes) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("username", u.username());
        m.put("displayName", u.displayName());
        m.put("email", u.email());
        m.put("active", u.active());
        m.put("roles", new TreeSet<>(roles).stream().toList());
        Map<String, Object> sc = new TreeMap<>();
        scopes.forEach((k, val) -> sc.put(k, new TreeSet<>(val).stream().toList()));
        m.put("scopes", sc);
        return m;
    }

    // ---- roles & permissions ----------------------------------------------------------------------

    public record RoleView(String code, String name, String description, boolean system, List<String> permissions) {}

    public List<RoleView> roles() {
        Map<String, Set<String>> perms = store.rolePermissions();
        return store.roles().stream().map(r -> new RoleView(r.code(), r.name(), r.description(), r.system(),
                new TreeSet<>(perms.getOrDefault(r.code(), Set.of())).stream().toList())).toList();
    }

    public List<PermissionDef> permissions() { return store.permissions(); }

    @Transactional
    public RoleView createRole(String code, String name, String description, String actor) {
        Validation v = Validation.start();
        v.require(code != null && ROLE_CODE.matcher(code).matches(), "Role code must be 2-40 characters: A-Z, 0-9, _ and start with a letter.");
        v.notBlank(name, "Role name");
        v.check();
        if (store.role(code).isPresent()) throw new PlatformException.Conflict("Role '" + code + "' already exists.");
        store.insertRole(new IamStore.Role(code, name.trim(), description == null ? "" : description.trim(), false));
        audit.record(AuditEvent.of(actor, "iam", "ROLE_CREATED", "role", code));
        return new RoleView(code, name.trim(), description == null ? "" : description.trim(), false, List.of());
    }

    @Transactional
    public RoleView setRolePermissions(String code, List<String> requested, String actor) {
        IamStore.Role role = store.role(code).orElseThrow(() -> new PlatformException.NotFound("Role not found."));
        if (ADMIN_ROLE.equals(role.code())) throw new PlatformException.Invalid("The ADMIN role always holds every permission and cannot be edited.");
        Set<String> wanted = new TreeSet<>(requested == null ? List.of() : requested);
        Set<String> known = new TreeSet<>();
        store.permissions().forEach(p -> known.add(p.code()));
        List<String> unknown = new ArrayList<>(wanted.stream().filter(p -> !known.contains(p)).toList());
        if (!unknown.isEmpty()) throw new PlatformException.Invalid("Unknown permission(s): " + String.join(", ", unknown));
        Set<String> before = new TreeSet<>(store.rolePermissions().getOrDefault(code, Set.of()));
        store.setRolePermissions(code, wanted);
        if (sodGuard != null) sodGuard.afterRoleChange(code);
        Set<String> added = new TreeSet<>(wanted); added.removeAll(before);
        Set<String> removed = new TreeSet<>(before); removed.removeAll(wanted);
        Map<String, Object> b = new LinkedHashMap<>(); b.put("permissions", before.stream().toList());
        Map<String, Object> a = new LinkedHashMap<>(); a.put("permissions", wanted.stream().toList());
        audit.record(AuditEvent.of(actor, "iam", "ROLE_PERMISSIONS_CHANGED", "role", code).withBefore(b).withAfter(a)
                .withDetail("added " + added.size() + ", removed " + removed.size()));
        return new RoleView(role.code(), role.name(), role.description(), role.system(), wanted.stream().toList());
    }

    // ---- helpers --------------------------------------------------------------------------------------

    private static String norm(String s) { return s == null || s.isBlank() ? null : s.trim().toLowerCase(Locale.ROOT); }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    private static Set<String> codes(List<String> l) {
        Set<String> out = new TreeSet<>();
        if (l != null) l.stream().filter(x -> x != null && !x.isBlank()).forEach(x -> out.add(x.trim()));
        return out;
    }

    private void checkRolesExist(Validation v, Set<String> roles) {
        Set<String> known = new TreeSet<>();
        store.roles().forEach(r -> known.add(r.code()));
        roles.stream().filter(r -> !known.contains(r)).forEach(r -> v.require(false, "Unknown role: " + r));
    }

    private Map<String, Set<String>> checkScopes(Validation v, Map<String, List<String>> in) {
        Map<String, Set<String>> out = new TreeMap<>();
        if (in == null) return out;
        in.forEach((type, vals) -> {
            if (!SCOPE_TYPES.contains(type) && !(access != null && access.extraScopeType(type))) { v.require(false, "Unknown scope type: " + type); return; }
            Set<String> c = codes(vals);
            if (!c.isEmpty()) out.put(type, c);
        });
        return out;
    }
}
