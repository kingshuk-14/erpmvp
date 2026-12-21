package com.alphaxine.alphavyne.platform.config.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Configuration is data: every change is a new immutable version that goes DRAFT -> ACTIVE (previous ACTIVE becomes
 * SUPERSEDED) with who/when, and is audited. Optional four-eyes rule: the activator must differ from the author.
 */
@Service
public class ConfigService implements ConfigApi {
    static final Pattern SCOPE = Pattern.compile("\\*|[A-Z0-9]{2,6}");
    public static final String BUNDLE_FORMAT = "alphavyne-config/1";

    private final ConfigStore store;
    private final AuditLog audit;
    private final Clock clock;
    private final Map<String, ConfigKeySpec> specs = new TreeMap<>();
    private final boolean fourEyes;
    private final byte[] transportKey;
    private List<com.alphaxine.alphavyne.platform.config.api.ConfigChangeGuard> guards = List.of();

    public ConfigService(ConfigStore store, AuditLog audit, Clock clock, List<ConfigKeyProvider> providers,
                         @Value("${alphavyne.config.four-eyes:false}") boolean fourEyes,
                         @Value("${alphavyne.config.transport-key:}") String transportKey) {
        this.store = store;
        this.audit = audit;
        this.clock = clock;
        this.fourEyes = fourEyes;
        this.transportKey = transportKey == null || transportKey.length() < 32 ? null : transportKey.getBytes(StandardCharsets.UTF_8);
        for (ConfigKeyProvider p : providers) {
            for (ConfigKeySpec s : p.keys()) {
                if (specs.put(s.key(), s) != null) throw new IllegalStateException("Config key declared twice: " + s.key());
            }
        }
    }

    /** Module guards over configuration changes (A-1301): set by the container, none in a plain unit test. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setGuards(List<com.alphaxine.alphavyne.platform.config.api.ConfigChangeGuard> guards) { this.guards = guards == null ? List.of() : guards; }

    private void guard(String key, String scope, Object value) {
        List<String> problems = new ArrayList<>();
        for (var g : guards) problems.addAll(g.check(key, scope, value, this));
        if (!problems.isEmpty()) throw new PlatformException.Invalid(problems);
    }

    // ---- reading (api) -----------------------------------------------------------------------------------------

    @Override
    public Optional<Object> value(String key, String scope) {
        ConfigKeySpec spec = specs.get(key);
        if (spec == null) throw new IllegalArgumentException("Undeclared config key: " + key);
        String s = scope == null || scope.isBlank() ? "*" : scope;
        Optional<ConfigItem> hit = store.active(key, s);
        if (hit.isEmpty() && !s.equals("*")) hit = store.active(key, "*");
        if (hit.isPresent()) return Optional.of(hit.get().value());
        return Optional.ofNullable(spec.defaultValue());
    }

    @Override public String string(String key, String scope) { return value(key, scope).map(String::valueOf).orElse(""); }

    @Override public long number(String key, String scope) { return value(key, scope).filter(v -> v instanceof Number).map(v -> ((Number) v).longValue()).orElse(0L); }

    @Override public boolean bool(String key, String scope) { return value(key, scope).map(v -> Boolean.TRUE.equals(v)).orElse(false); }

    @Override public List<String> stringList(String key, String scope) {
        return value(key, scope).filter(v -> v instanceof Collection).map(v -> ((Collection<?>) v).stream().map(String::valueOf).toList()).orElse(List.of());
    }

    // ---- console ----------------------------------------------------------------------------------------------------

    public record KeyView(String key, String type, String description, Object defaultValue, List<ConfigItem> current) {}

    public List<KeyView> keys() {
        List<ConfigItem> cur = store.current();
        return specs.values().stream().map(s -> new KeyView(s.key(), s.type().name(), s.description(), s.defaultValue(),
                cur.stream().filter(i -> i.key().equals(s.key())).toList())).toList();
    }

    public List<ConfigItem> history(String key, String scope) {
        requireSpec(key);
        return store.history(key, normScope(scope));
    }

    @Transactional
    public ConfigItem saveDraft(String key, String scope, Object value, String comment, String actor) {
        ConfigKeySpec spec = requireSpec(key);
        String sc = normScope(scope);
        List<String> problems = validateValue(spec, value);
        if (!problems.isEmpty()) throw new PlatformException.Invalid(problems);
        guard(key, sc, value);
        Optional<ConfigItem> old = store.draft(key, sc);
        old.ifPresent(d -> store.setStatus(key, sc, d.version(), ConfigItem.DISCARDED, null, null));
        ConfigItem item = new ConfigItem(key, sc, store.maxVersion(key, sc) + 1, ConfigItem.DRAFT, value,
                comment == null ? "" : comment.trim(), actor, clock.instant(), null, null);
        store.insert(item);
        audit.record(AuditEvent.of(actor, "config", "DRAFT_SAVED", "config_item", key + "@" + sc).withAfter(snap(item)));
        return item;
    }

    @Transactional
    public ConfigItem discardDraft(String key, String scope, String actor) {
        requireSpec(key);
        String sc = normScope(scope);
        ConfigItem d = store.draft(key, sc).orElseThrow(() -> new PlatformException.NotFound("There is no draft to discard."));
        store.setStatus(key, sc, d.version(), ConfigItem.DISCARDED, null, null);
        audit.record(AuditEvent.of(actor, "config", "DRAFT_DISCARDED", "config_item", key + "@" + sc).withBefore(snap(d)));
        return d;
    }

    @Transactional
    public ConfigItem activate(String key, String scope, int version, String actor) {
        requireSpec(key);
        String sc = normScope(scope);
        ConfigItem d = store.draft(key, sc).orElseThrow(() -> new PlatformException.NotFound("There is no draft to activate."));
        if (d.version() != version) throw new PlatformException.Conflict("The draft changed (now version " + d.version() + "); review it again.");
        guard(key, sc, d.value());
        if (fourEyes && d.createdBy().equals(actor)) {
            throw new PlatformException.Forbidden("Four-eyes rule: a different user must activate a draft you created.");
        }
        Optional<ConfigItem> prev = store.active(key, sc);
        prev.ifPresent(p -> store.setStatus(key, sc, p.version(), ConfigItem.SUPERSEDED, p.activatedBy(), p.activatedAt()));
        var now = clock.instant();
        store.setStatus(key, sc, d.version(), ConfigItem.ACTIVE, actor, now);
        ConfigItem active = new ConfigItem(key, sc, d.version(), ConfigItem.ACTIVE, d.value(), d.comment(), d.createdBy(), d.createdAt(), actor, now);
        AuditEvent ev = AuditEvent.of(actor, "config", "ACTIVATED", "config_item", key + "@" + sc).withAfter(snap(active));
        audit.record(prev.map(p -> ev.withBefore(snap(p))).orElse(ev));
        return active;
    }

    // ---- transport (signed bundle) ----------------------------------------------------------------------------------

    /** Exports every ACTIVE item as a bundle signed with HMAC-SHA256 over its canonical JSON. */
    public Map<String, Object> exportBundle(String actor) {
        byte[] key = requireTransportKey();
        List<Object> items = new ArrayList<>();
        store.current().stream().filter(i -> ConfigItem.ACTIVE.equals(i.status()))
                .sorted((a, b) -> (a.key() + "@" + a.scope()).compareTo(b.key() + "@" + b.scope()))
                .forEach(i -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("key", i.key()); m.put("scope", i.scope()); m.put("value", i.value());
                    items.add(m);
                });
        Map<String, Object> bundle = new LinkedHashMap<>();
        bundle.put("format", BUNDLE_FORMAT);
        bundle.put("exportedAt", clock.instant().toString());
        bundle.put("items", items);
        bundle.put("signature", sign(key, items));
        audit.record(AuditEvent.of(actor, "config", "BUNDLE_EXPORTED", "config_bundle", null).withDetail(items.size() + " items"));
        return bundle;
    }

    /** Verifies the signature, then stores each differing item as a DRAFT (activation still needs a human). */
    @Transactional
    public int importBundle(Map<String, Object> bundle, String actor) {
        byte[] key = requireTransportKey();
        if (bundle == null || !BUNDLE_FORMAT.equals(bundle.get("format")) || !(bundle.get("items") instanceof List<?> items)
                || !(bundle.get("signature") instanceof String sig)) {
            throw new PlatformException.Invalid("Not a configuration bundle.");
        }
        if (!MessageDigest.isEqual(sign(key, items).getBytes(StandardCharsets.UTF_8), sig.getBytes(StandardCharsets.UTF_8))) {
            audit.record(AuditEvent.of(actor, "config", "BUNDLE_REJECTED", "config_bundle", null).withDetail("bad signature"));
            throw new PlatformException.Invalid("Bundle signature is invalid; it was altered or signed with a different key.");
        }
        int drafts = 0;
        for (Object o : items) {
            if (!(o instanceof Map<?, ?> m) || !(m.get("key") instanceof String k) || !(m.get("scope") instanceof String s)) {
                throw new PlatformException.Invalid("Bundle contains a malformed item.");
            }
            Object value = m.get("value");
            Optional<ConfigItem> act = store.active(k, s);
            if (act.isPresent() && canonical(act.get().value()).equals(canonical(value))) continue;
            saveDraft(k, s, value, "Imported from transport bundle", actor);
            drafts++;
        }
        audit.record(AuditEvent.of(actor, "config", "BUNDLE_IMPORTED", "config_bundle", null).withDetail(drafts + " drafts created"));
        return drafts;
    }

    /**
     * Compares a signed bundle (for example from the test system) with the ACTIVE configuration here and changes nothing (PLATFORM-082): items only in the bundle, items only here
     * and items whose value differs. The signature is verified first, so a tampered bundle is refused and never shown.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> diffBundle(Map<String, Object> bundle) {
        byte[] key = requireTransportKey();
        if (bundle == null || !BUNDLE_FORMAT.equals(bundle.get("format")) || !(bundle.get("items") instanceof List<?> items) || !(bundle.get("signature") instanceof String sig)) throw new PlatformException.Invalid("Not a configuration bundle.");
        if (!MessageDigest.isEqual(sign(key, items).getBytes(StandardCharsets.UTF_8), sig.getBytes(StandardCharsets.UTF_8))) throw new PlatformException.Invalid("Bundle signature is invalid; it was altered or signed with a different key.");
        Map<String, Object> there = new TreeMap<>(), here = new TreeMap<>();
        for (Object o : items) {
            if (!(o instanceof Map<?, ?> m) || !(m.get("key") instanceof String k) || !(m.get("scope") instanceof String sc)) throw new PlatformException.Invalid("Bundle contains a malformed item.");
            there.put(k + "@" + sc, m.get("value"));
        }
        store.current().stream().filter(i -> ConfigItem.ACTIVE.equals(i.status())).forEach(i -> here.put(i.key() + "@" + i.scope(), i.value()));
        List<Object> added = new ArrayList<>(), removed = new ArrayList<>(), changed = new ArrayList<>();
        int same = 0;
        for (Map.Entry<String, Object> e : there.entrySet()) {
            if (!here.containsKey(e.getKey())) added.add(Map.of("item", e.getKey(), "bundle", String.valueOf(canonical(e.getValue()))));
            else if (!canonical(here.get(e.getKey())).equals(canonical(e.getValue()))) changed.add(Map.of("item", e.getKey(), "here", canonical(here.get(e.getKey())), "bundle", canonical(e.getValue())));
            else same++;
        }
        for (Map.Entry<String, Object> e : here.entrySet()) if (!there.containsKey(e.getKey())) removed.add(Map.of("item", e.getKey(), "here", canonical(e.getValue())));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("onlyInBundle", added); out.put("onlyHere", removed); out.put("different", changed); out.put("same", same);
        out.put("exportedAt", bundle.get("exportedAt"));
        return out;
    }

    private byte[] requireTransportKey() {
        if (transportKey == null) throw new PlatformException.Conflict("Configuration transport is not enabled: set alphavyne.config.transport-key (32+ characters).");
        return transportKey;
    }

    private static String sign(byte[] key, Object items) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(canonical(items).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** JSON with object keys sorted recursively, so the signature does not depend on key order. */
    static String canonical(Object v) { return Json.write(sorted(v)); }

    private static Object sorted(Object v) {
        if (v instanceof Map<?, ?> m) {
            Map<String, Object> t = new TreeMap<>();
            m.forEach((k, x) -> t.put(String.valueOf(k), sorted(x)));
            return t;
        }
        if (v instanceof Collection<?> c) return c.stream().map(ConfigService::sorted).toList();
        return v;
    }

    // ---- validation ----------------------------------------------------------------------------------------------------

    private ConfigKeySpec requireSpec(String key) {
        ConfigKeySpec s = specs.get(key);
        if (s == null) throw new PlatformException.NotFound("Unknown configuration key: " + key);
        return s;
    }

    private static String normScope(String scope) {
        String s = scope == null || scope.isBlank() ? "*" : scope.trim();
        if (!SCOPE.matcher(s).matches()) throw new PlatformException.Invalid("Scope must be * or a company code.");
        return s;
    }

    static List<String> validateValue(ConfigKeySpec spec, Object v) {
        boolean ok = switch (spec.type()) {
            case STRING -> v instanceof String s && !s.isBlank();
            case NUMBER -> v instanceof Number;
            case BOOLEAN -> v instanceof Boolean;
            case STRING_LIST -> v instanceof Collection<?> c && c.stream().allMatch(x -> x instanceof String);
        };
        return ok ? List.of() : List.of("Value for " + spec.key() + " must be of type " + spec.type() + ".");
    }

    private static Map<String, Object> snap(ConfigItem i) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("version", i.version()); m.put("status", i.status()); m.put("value", i.value());
        return m;
    }
}
