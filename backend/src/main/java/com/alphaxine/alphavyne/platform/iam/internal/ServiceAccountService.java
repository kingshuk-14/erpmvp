package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.ratelimit.SlidingWindow;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service accounts (PLATFORM-014): technical users for integrations. An account signs in with a client id and a secret (client credentials) at /api/auth/service-token and receives a
 * short-lived bearer token (local mode; with an identity provider the provider's client-credentials token is mapped by user name instead). The account has roles and scopes like a person,
 * but never the ADMIN role and never any permission that administers identity or the console; the secret is shown once and kept only as a hash; there is no MFA and no interactive login.
 * Off until iam.svcaccount.enabled.
 */
@Service
public class ServiceAccountService {
    public static final String KIND = "SVCACCT", MODULE = "iam", PREFIX = "svc:";
    public static final String ENABLED = "iam.svcaccount.enabled", TOKEN_MINUTES = "iam.svcaccount.token_minutes", MAX_FAILED = "iam.svcaccount.max_failed_per_minute";
    /** Permissions that administer identity or the console: stripped from a service account on every request, and refused at creation. */
    static final Set<String> NEVER = Set.of("admin.console.access", "iam.user.create", "iam.user.update", "iam.user.reset_password", "iam.role.create", "iam.role.update", "iam.policy.update",
            "iam.svcaccount.manage", "iam.firefighter.approve", "iam.firefighter.request", "iam.composite.update", "iam.groupmap.update", "iam.recert.manage", "iam.session.revoke");
    private static final java.util.regex.Pattern ID = java.util.regex.Pattern.compile("[a-z][a-z0-9-]{2,39}");
    private final RecordStores stores;
    private final IamStore iam;
    private final PasswordHasher hasher;
    private final LocalTokenService tokens;
    private final ConfigApi config;
    private final AuditLog audit;
    private final Clock clock;
    private final SlidingWindow limiter;
    private final SecureRandom random = new SecureRandom();

    public ServiceAccountService(RecordStores stores, IamStore iam, PasswordHasher hasher, LocalTokenService tokens, ConfigApi config, AuditLog audit, Clock clock, IamService service) {
        this.stores = stores; this.iam = iam; this.hasher = hasher; this.tokens = tokens; this.config = config; this.audit = audit; this.clock = clock;
        this.limiter = new SlidingWindow(clock, "svc-token");
        service.setServiceAccounts(this);
    }

    private RecordStore store() { return stores.of(MODULE); }
    private Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.MICROS); }
    public boolean enabled() { return config.bool(ENABLED, "*"); }

    private void requireOn() { if (!enabled()) throw new PlatformException.Conflict("Service accounts are switched off (iam.svcaccount.enabled)."); }

    public record View(String id, String name, List<String> roles, Map<String, List<String>> scopes, boolean active, String expiresAt, String lastUsedAt, String createdBy, boolean expired) {}

    public record Created(View account, String clientSecret) {}

    private View view(Doc d) {
        Instant exp = parse(Data.str(d.data(), "expiresAt"));
        @SuppressWarnings("unchecked") List<String> roles = (List<String>) d.data().getOrDefault("roles", List.of());
        Map<String, List<String>> sc = new LinkedHashMap<>();
        if (d.data().get("scopes") instanceof Map<?, ?> m) m.forEach((k, v) -> sc.put(String.valueOf(k), v instanceof List<?> l ? l.stream().map(String::valueOf).toList() : List.of()));
        return new View(d.number(), Data.str(d.data(), "name"), roles, sc, "ACTIVE".equals(d.status()), Data.str(d.data(), "expiresAt"), Data.str(d.data(), "lastUsedAt"), d.createdBy(), exp != null && !exp.isAfter(now()));
    }

    private static Instant parse(String s) { return s == null || s.isBlank() ? null : Instant.parse(s); }

    @Transactional(readOnly = true)
    public List<View> list() {
        List<View> out = new ArrayList<>();
        for (Doc d : store().list(RecordStore.Query.of(KIND).limit(1000))) out.add(view(d));
        out.sort(Comparator.comparing(View::id));
        return out;
    }

    private String newSecret() { byte[] b = new byte[32]; random.nextBytes(b); return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }

    private void checkRoles(Set<String> roles) {
        if (roles.isEmpty()) throw new PlatformException.Invalid("A service account needs at least one role.");
        Map<String, Set<String>> eff = iam.effectiveRolePermissions();
        for (String r : roles) {
            if (r.equals("ADMIN")) throw new PlatformException.Invalid("A service account never holds the ADMIN role.");
            if (iam.role(r).isEmpty()) throw new PlatformException.Invalid("No role " + r + ".");
            for (String p : eff.getOrDefault(r, Set.of())) if (NEVER.contains(p)) throw new PlatformException.Invalid("Role " + r + " contains " + p + ", which a service account may never hold.");
        }
    }

    @Transactional
    public Created create(String id, String name, Set<String> roles, Map<String, Set<String>> scopes, Instant expiresAt, Principal by) {
        requireOn();
        if (id == null || !ID.matcher(id).matches()) throw new PlatformException.Invalid("The client id is 3 to 40 lower-case letters, digits or - , starting with a letter.");
        if (name == null || name.isBlank()) throw new PlatformException.Invalid("A name is required.");
        Set<String> r = roles == null ? Set.of() : new TreeSet<>(roles);
        checkRoles(r);
        long max = config.number("iam.svcaccount.max_days", "*");
        Instant exp = expiresAt;
        if (exp == null && max > 0) exp = now().plus(max, ChronoUnit.DAYS);
        if (exp != null && !exp.isAfter(now())) throw new PlatformException.Invalid("The expiry is in the past.");
        if (exp != null && max > 0 && exp.isAfter(now().plus(max, ChronoUnit.DAYS))) throw new PlatformException.Invalid("A service account may be valid for at most " + max + " days (iam.svcaccount.max_days).");
        String secret = newSecret();
        Map<String, Object> sc = new LinkedHashMap<>();
        if (scopes != null) scopes.forEach((k, v) -> sc.put(k, new ArrayList<>(new TreeSet<>(v))));
        Instant at = now();
        Doc d = store().insert(new Doc(0, KIND, id, null, "ACTIVE", null, null, null, 0,
                Data.mapOf("name", name.trim(), "roles", new ArrayList<>(r), "scopes", sc, "secretHash", hasher.hash(secret), "expiresAt", exp == null ? "" : exp.toString(), "lastUsedAt", ""), by.username(), at, by.username(), at, 0));
        audit.record(AuditEvent.of(by.username(), MODULE, "SVCACCOUNT_CREATED", "service_account", id).withDetail("roles " + r));
        return new Created(view(d), secret);
    }

    @Transactional
    public Created rotate(String id, Principal by) {
        requireOn();
        Doc d = store().findForUpdate(KIND, id).orElseThrow(() -> new PlatformException.NotFound("No service account " + id + "."));
        String secret = newSecret();
        store().update(d.put("secretHash", hasher.hash(secret)));
        audit.record(AuditEvent.of(by.username(), MODULE, "SVCACCOUNT_SECRET_ROTATED", "service_account", id));
        return new Created(view(d), secret);
    }

    @Transactional
    public View setActive(String id, boolean active, Principal by) {
        requireOn();
        Doc d = store().findForUpdate(KIND, id).orElseThrow(() -> new PlatformException.NotFound("No service account " + id + "."));
        Doc u = d.withStatus(active ? "ACTIVE" : "INACTIVE");
        store().update(u);
        audit.record(AuditEvent.of(by.username(), MODULE, active ? "SVCACCOUNT_ENABLED" : "SVCACCOUNT_DISABLED", "service_account", id));
        return view(u);
    }

    public record Token(String token, long expiresAt, String type) {}

    /** Client-credentials sign-in. Every refusal is the same message (no hint which part was wrong); failures are throttled and audited. */
    @Transactional
    public Token token(String clientId, String secret) {
        PlatformException.Unauthorized bad = new PlatformException.Unauthorized("Invalid client credentials.");
        if (!enabled()) throw bad;
        long per = config.number(MAX_FAILED, "*");
        String key = clientId == null ? "-" : clientId.toLowerCase(java.util.Locale.ROOT);
        if (per > 0 && !limiter.allow("all", per * 20, 60_000)) throw new PlatformException.Conflict("Too many sign-in attempts; wait a minute.");
        Doc d = clientId == null ? null : store().findForUpdate(KIND, key).orElse(null);
        boolean ok = hasher.verify(secret == null ? "" : secret, d == null ? DUMMY.get() : Data.str(d.data(), "secretHash"));
        Instant exp = d == null ? null : parse(Data.str(d.data(), "expiresAt"));
        if (d == null || !ok || !"ACTIVE".equals(d.status()) || (exp != null && !exp.isAfter(now()))) {
            if (d != null && per > 0 && !limiter.allow("fail:" + key, per, 60_000)) throw new PlatformException.Conflict("Too many sign-in attempts; wait a minute.");
            audit.record(AuditEvent.of(PREFIX + key, MODULE, "SVCACCOUNT_LOGIN_FAILED", "service_account", key).withDetail(d == null ? "unknown client" : !ok ? "bad secret" : "inactive or expired"));
            throw bad;
        }
        store().update(d.put("lastUsedAt", now().toString()));
        long minutes = Math.max(1, config.number(TOKEN_MINUTES, "*"));
        LocalTokenService.Issued t = tokens.issue(PREFIX + d.number(), PREFIX + d.number(), Map.of("svc", true, "amr", List.of("svc")), Duration.ofMinutes(minutes));
        audit.record(AuditEvent.of(PREFIX + d.number(), MODULE, "SVCACCOUNT_LOGIN", "service_account", d.number()));
        return new Token(t.token(), t.expiresAtEpochSeconds(), "Bearer");
    }

    private final java.util.function.Supplier<String> DUMMY = new java.util.function.Supplier<>() {
        private String h;
        @Override public synchronized String get() { if (h == null) h = hasher.hash("dummy-" + random.nextLong()); return h; }
    };

    /** The principal of a token issued by {@link #token}; the account's CURRENT roles apply, so a change or switch-off takes effect at once. */
    @Transactional(readOnly = true)
    public Principal authenticate(Map<String, Object> claims) {
        String sub = String.valueOf(claims.get("sub"));
        if (!enabled() || !Boolean.TRUE.equals(claims.get("svc")) || !sub.startsWith(PREFIX)) throw new PlatformException.Unauthorized("Invalid or expired token.");
        Doc d = store().find(KIND, sub.substring(PREFIX.length())).orElse(null);
        Instant exp = d == null ? null : parse(Data.str(d.data(), "expiresAt"));
        if (d == null || !"ACTIVE".equals(d.status()) || (exp != null && !exp.isAfter(now()))) throw new PlatformException.Unauthorized("Invalid or expired token.");
        Map<String, Set<String>> eff = iam.effectiveRolePermissions();
        Set<String> perms = new LinkedHashSet<>();
        @SuppressWarnings("unchecked") List<String> roles = (List<String>) d.data().getOrDefault("roles", List.of());
        for (String r : roles) if (!r.equals("ADMIN")) perms.addAll(eff.getOrDefault(r, Set.of()));
        perms.removeAll(NEVER);
        Map<String, Set<String>> scopes = new LinkedHashMap<>();
        if (d.data().get("scopes") instanceof Map<?, ?> m) m.forEach((k, v) -> scopes.put(String.valueOf(k), v instanceof List<?> l ? new TreeSet<>(l.stream().map(String::valueOf).toList()) : Set.of()));
        return new Principal(sub, sub, Data.str(d.data(), "name"), perms, scopes);
    }

    @Component public static class Keys implements ConfigKeyProvider {
        @Override public List<ConfigKeySpec> keys() {
            return List.of(new ConfigKeySpec(ENABLED, ValueType.BOOLEAN, "Service accounts for integrations (client id and secret, short-lived token, roles but never ADMIN). Off: the token endpoint refuses and existing tokens stop working (A-2002)", false),
                    new ConfigKeySpec(TOKEN_MINUTES, ValueType.NUMBER, "Lifetime of a service-account token in minutes", 15L),
                    new ConfigKeySpec("iam.svcaccount.max_days", ValueType.NUMBER, "Longest validity of a service account in days (0 = no limit); an account without an expiry gets this one", 365L),
                    new ConfigKeySpec(MAX_FAILED, ValueType.NUMBER, "Failed token requests per client id and minute before further attempts are refused (0 = no limit)", 10L));
        }
    }
}
