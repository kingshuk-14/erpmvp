package com.alphaxine.alphavyne.platform.common.deploy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Start-up refusals for an unsafe deployment (WP-12, A-09/A-60/A-246). Plain Java with no framework types, so every rule is unit-tested
 * without Spring; {@code app.StartupGuard} feeds it from the environment and throws, which stops the Spring context from starting.
 *
 * <p>The single switch is the {@code dev} profile. Outside it ("prod", staging, no profile at all) the guard fails closed:
 * <ul>
 *   <li>JWT_SECRET and MFA_ENCRYPTION_KEY are mandatory, at least {@value #MIN_SECRET_LENGTH} characters, not trivially repetitive and not equal
 *       to each other; the random-per-start fallback exists only in {@code dev};</li>
 *   <li>local accounts (HS256 tokens) are refused for more than one replica and for an internet-facing deployment: OIDC first;</li>
 *   <li>the customer portal may only be declared publicly exposed ({@code portal.public_exposure=true}) together with a non-empty WAF marker (WP-13); the marker's
 *       presence is all this process can check, it cannot see the WAF itself;</li>
 *   <li>schema migrations in the application process ({@code on-start}) are refused: the migration user (DDL) and the runtime user (DML) are
 *       separate, so migrations run as a one-shot job ({@code only}) and the replicas start with {@code skip}.</li>
 * </ul>
 * The runtime-user-cannot-run-DDL check needs a database and lives in {@code app.DbRoleGuard}; its decision rule is {@link #ddlViolation}.
 */
public final class DeploymentGuard {
    public static final int MIN_SECRET_LENGTH = 32;
    static final int MIN_DISTINCT_CHARS = 8;

    /** Everything the guard needs; secrets are already resolved values (never references). Values are never put into messages. */
    public record Settings(Set<String> profiles, String authMode, String jwtSecret, String mfaKey, int replicas, boolean internetFacing, String migrationsMode,
                           boolean portalPublicExposure, String wafMarker) {
        /** The settings before WP-13: the customer portal is not exposed publicly and no WAF marker is configured. */
        public Settings(Set<String> profiles, String authMode, String jwtSecret, String mfaKey, int replicas, boolean internetFacing, String migrationsMode) {
            this(profiles, authMode, jwtSecret, mfaKey, replicas, internetFacing, migrationsMode, false, null);
        }
    }

    private DeploymentGuard() {}

    public static Set<String> parseProfiles(String csv) {
        if (csv == null) return Set.of();
        return Arrays.stream(csv.split(",")).map(s -> s.trim().toLowerCase(Locale.ROOT)).filter(s -> !s.isEmpty()).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** True only when the {@code dev} profile is active. No profile at all is NOT dev: forgetting to set one must not relax anything. */
    public static boolean isDev(Set<String> profiles) { return profiles != null && profiles.contains("dev"); }

    /** Why a secret is not acceptable outside dev, or null if it is. The value itself is never part of the answer. */
    public static String secretProblem(String name, String value) {
        if (value == null || value.isBlank()) return name + " is not set";
        if (value.length() < MIN_SECRET_LENGTH) return name + " is shorter than " + MIN_SECRET_LENGTH + " characters";
        if (value.chars().distinct().count() < MIN_DISTINCT_CHARS) return name + " is too repetitive to be a secret (fewer than " + MIN_DISTINCT_CHARS + " distinct characters)";
        return null;
    }

    public static List<String> violations(Settings s) {
        List<String> v = new ArrayList<>();
        if (isDev(s.profiles())) return v;
        String jwt = secretProblem("JWT_SECRET", s.jwtSecret());
        if (jwt != null) v.add(jwt + "; a random per-start key exists only in the 'dev' profile (tokens would not survive a restart or work on a second replica)");
        String mfa = secretProblem("MFA_ENCRYPTION_KEY", s.mfaKey());
        if (mfa != null) v.add(mfa + "; deriving it from JWT_SECRET or generating a random one exists only in the 'dev' profile (a random key makes every enrolled authenticator unreadable after a restart)");
        if (jwt == null && mfa == null && s.jwtSecret().equals(s.mfaKey())) v.add("MFA_ENCRYPTION_KEY must differ from JWT_SECRET (rotating one must not touch the other)");
        boolean local = !"oidc".equalsIgnoreCase(s.authMode());
        if (s.replicas() < 1) v.add("alphavyne.deploy.replicas (APP_REPLICAS) must be at least 1");
        if (local && s.replicas() > 1) v.add("local accounts (HS256 tokens) are only allowed for a single replica (APP_REPLICAS=" + s.replicas() + "); set AUTH_MODE=oidc before running more than one replica");
        if (local && s.internetFacing()) v.add("local accounts are not allowed for an internet-facing deployment (INTERNET_FACING=true); set AUTH_MODE=oidc first");
        String mig = s.migrationsMode() == null ? "" : s.migrationsMode().trim().toLowerCase(Locale.ROOT);
        if (mig.isEmpty() || mig.equals("on-start")) v.add("MIGRATIONS_MODE=on-start would run schema migrations as the runtime database user; run the migration job as the separate migration user (MIGRATIONS_MODE=only) and start the application with MIGRATIONS_MODE=skip");
        if (s.portalPublicExposure() && (s.wafMarker() == null || s.wafMarker().isBlank()))
            v.add("portal.public_exposure=true needs a WAF marker (PORTAL_WAF_MARKER: the name of the WAF/CDN rule set or ticket in front of the customer portal); without one the portal is not allowed to face the internet (WP-13)");
        return v;
    }

    /** Throws one IllegalStateException listing every violation (so an operator fixes them in one pass). */
    public static void enforce(Settings s) {
        List<String> v = violations(s);
        if (v.isEmpty()) return;
        throw new IllegalStateException("Refusing to start: unsafe deployment (" + v.size() + " problem" + (v.size() == 1 ? "" : "s") + ", profile 'dev' is not active):\n - " + String.join("\n - ", v));
    }

    /**
     * Decision rule of the database-role check. The runtime user must not be able to run DDL when the process does not itself migrate
     * (mode skip). Returns the refusal text, or null when the combination is acceptable.
     *
     * @param ddlReasons why the current database user could run DDL (empty = it cannot)
     */
    public static String ddlViolation(Set<String> profiles, String migrationsMode, List<String> ddlReasons) {
        if (isDev(profiles)) return null;
        String mig = migrationsMode == null ? "" : migrationsMode.trim().toLowerCase(Locale.ROOT);
        if (mig.equals("only") || mig.isEmpty() || mig.equals("on-start")) return null;   // the migration job needs DDL; on-start is refused by violations()
        if (ddlReasons == null || ddlReasons.isEmpty()) return null;
        return "Refusing to start: the runtime database user can run DDL (" + String.join("; ", ddlReasons)
                + "). Use a separate DML-only user for the application (see deploy/postgres/init/02-roles.sh) and keep the DDL-capable migration user for the migration job only.";
    }

    /**
     * Go-live gate rule (A-812, wave 9). Outside the dev profile, every company code must have fi.migration.go_live_gate on (or the key must be on for all companies when none exists yet),
     * otherwise postings would be accepted before the opening-balance reconciliation is signed off. Returns the refusal text, or null when acceptable.
     *
     * @param unguarded the company codes (or "*" when no company exists yet) for which the gate is off
     */
    public static String goLiveGateViolation(Set<String> profiles, List<String> unguarded) {
        if (isDev(profiles)) return null;
        if (unguarded == null || unguarded.isEmpty()) return null;
        return "Refusing to start: fi.migration.go_live_gate is off for " + String.join(", ", unguarded)
                + ". Outside the dev profile no posting may be accepted before the opening-balance reconciliation is signed off (A-812); switch the configuration item on in the Admin Console (scope '*' covers every company code) before starting.";
    }
}
