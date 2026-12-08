package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The administrator-editable security policy: MFA enforcement and the password/lockout rules. Every value shows whether it is still
 * the product DEFAULT. Defaults come from the environment-bound {@link AuthSettings}; they are starting points, not a compliance claim (A-09).
 */
@Service
public class SecurityPolicyService {
    public static final String MFA_REQUIRED_ALL = "mfa.required_for_all";
    public static final String PW_MIN_LENGTH = "password.min_length";
    public static final String PW_HISTORY = "password.history";
    public static final String LOCK_MAX_FAILED = "lockout.max_failed";
    public static final String LOCK_MINUTES = "lockout.minutes";
    public static final String ADMIN_MAX_AGE_DAYS = "password.admin_max_age_days";
    public static final int DEFAULT_PASSWORD_HISTORY = 5;
    /**
     * The approved baseline (A-09 / A-61, WP-12). An administrator may make the rules STRICTER but never weaker than these; a stored value below a floor
     * (saved before the floors existed) is raised to it when read. Security parameters, not statutory values.
     */
    public static final int MIN_LENGTH_FLOOR = 12, HISTORY_FLOOR = 5, MAX_FAILED_CEILING = 5, LOCK_MINUTES_FLOOR = 15;
    public static final int DEFAULT_ADMIN_MAX_AGE_DAYS = 180, ADMIN_MAX_AGE_LOWEST = 30, ADMIN_MAX_AGE_HIGHEST = 180;

    public record Item(String key, String type, String value, String defaultValue, boolean isDefault, String description) {}

    public record View(List<Item> items, String adminRule) {}

    private final SecurityStore store;
    private final AuthSettings settings;
    private final AuditLog audit;
    private final Clock clock;

    public SecurityPolicyService(SecurityStore store, AuthSettings settings, AuditLog audit, Clock clock) {
        this.store = store;
        this.settings = settings;
        this.audit = audit;
        this.clock = clock;
    }

    private Map<String, String> defaults() {
        Map<String, String> d = new LinkedHashMap<>();
        d.put(MFA_REQUIRED_ALL, "true");
        d.put(PW_MIN_LENGTH, String.valueOf(Math.max(MIN_LENGTH_FLOOR, settings.passwordMinLength())));
        d.put(PW_HISTORY, String.valueOf(DEFAULT_PASSWORD_HISTORY));
        d.put(LOCK_MAX_FAILED, String.valueOf(Math.min(MAX_FAILED_CEILING, settings.maxFailedAttempts())));
        d.put(LOCK_MINUTES, String.valueOf(Math.max(LOCK_MINUTES_FLOOR, settings.lockDuration().toMinutes())));
        d.put(ADMIN_MAX_AGE_DAYS, String.valueOf(DEFAULT_ADMIN_MAX_AGE_DAYS));
        return d;
    }

    private static final Map<String, String> DESCRIPTIONS = Map.of(
            MFA_REQUIRED_ALL, "Require multi-factor authentication for every user. Users holding administrator access (admin console) always need it, whatever this says.",
            PW_MIN_LENGTH, "Minimum password length for local accounts (12 to 128; 12 is the approved floor).",
            PW_HISTORY, "How many previous passwords may not be reused (5 to 24; 5 is the approved floor).",
            LOCK_MAX_FAILED, "Failed password or MFA attempts before the account is locked (3 to 5; 5 is the approved ceiling).",
            LOCK_MINUTES, "Minutes an account stays locked (15 to 1440; 15 is the approved floor).",
            ADMIN_MAX_AGE_DAYS, "Maximum age in days of the password of anyone holding administrator-console access (30 to 180). There is no way to switch it off and no exemption.");

    public String value(String key) {
        String v = store.policy().get(key);
        return v != null ? v : defaults().get(key);
    }

    public boolean mfaRequiredForAll() { return Boolean.parseBoolean(value(MFA_REQUIRED_ALL)); }
    public int passwordMinLength() { return Math.max(MIN_LENGTH_FLOOR, Integer.parseInt(value(PW_MIN_LENGTH))); }
    public int passwordHistory() { return Math.max(HISTORY_FLOOR, Integer.parseInt(value(PW_HISTORY))); }
    public int maxFailedAttempts() { return Math.min(MAX_FAILED_CEILING, Integer.parseInt(value(LOCK_MAX_FAILED))); }
    public Duration lockDuration() { return Duration.ofMinutes(Math.max(LOCK_MINUTES_FLOOR, Long.parseLong(value(LOCK_MINUTES)))); }
    /** Never longer than the approved maximum, whatever is stored. */
    public int adminMaxAgeDays() { return Math.min(ADMIN_MAX_AGE_HIGHEST, Math.max(ADMIN_MAX_AGE_LOWEST, Integer.parseInt(value(ADMIN_MAX_AGE_DAYS)))); }

    public View view() {
        Map<String, String> saved = store.policy();
        List<Item> items = new ArrayList<>();
        defaults().forEach((k, d) -> items.add(new Item(k, MFA_REQUIRED_ALL.equals(k) ? "boolean" : "number",
                saved.getOrDefault(k, d), d, !saved.containsKey(k) || saved.get(k).equals(d), DESCRIPTIONS.get(k))));
        return new View(items, "MFA cannot be switched off for users with administrator access, and their password cannot be exempted from the maximum age.");
    }

    @Transactional
    public View update(Map<String, String> changes, String actor) {
        List<String> errors = new ArrayList<>();
        Map<String, String> clean = new LinkedHashMap<>();
        Map<String, String> known = defaults();
        for (var e : changes.entrySet()) {
            if (!known.containsKey(e.getKey())) { errors.add("Unknown policy setting: " + e.getKey()); continue; }
            String v = e.getValue() == null ? "" : e.getValue().trim();
            switch (e.getKey()) {
                case MFA_REQUIRED_ALL -> { if (!v.equals("true") && !v.equals("false")) errors.add("MFA enforcement must be true or false."); }
                case PW_MIN_LENGTH -> range(errors, "Minimum password length", v, MIN_LENGTH_FLOOR, 128);
                case PW_HISTORY -> range(errors, "Password history", v, HISTORY_FLOOR, 24);
                case LOCK_MAX_FAILED -> range(errors, "Failed attempts before lock", v, 3, MAX_FAILED_CEILING);
                case LOCK_MINUTES -> range(errors, "Lock duration (minutes)", v, LOCK_MINUTES_FLOOR, 1440);
                case ADMIN_MAX_AGE_DAYS -> range(errors, "Administrator password maximum age (days)", v, ADMIN_MAX_AGE_LOWEST, ADMIN_MAX_AGE_HIGHEST);
                default -> { }
            }
            clean.put(e.getKey(), v);
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> before = new LinkedHashMap<>(), after = new LinkedHashMap<>();
        clean.forEach((k, v) -> {
            before.put(k, value(k));
            store.setPolicy(k, v, actor, clock.instant());
            after.put(k, v);
        });
        audit.record(AuditEvent.of(actor, "iam", "SECURITY_POLICY_CHANGED", "policy", "security").withBefore(before).withAfter(after));
        return view();
    }

    private static void range(List<String> errors, String label, String v, int lo, int hi) {
        try {
            int n = Integer.parseInt(v);
            if (n < lo || n > hi) errors.add(label + " must be between " + lo + " and " + hi + ".");
        } catch (NumberFormatException e) {
            errors.add(label + " must be a whole number.");
        }
    }
}
