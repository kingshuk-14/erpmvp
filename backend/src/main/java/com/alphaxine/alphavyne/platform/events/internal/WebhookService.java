package com.alphaxine.alphavyne.platform.events.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.platform.events.api.EventContext;
import com.alphaxine.alphavyne.platform.events.api.EventSubscriber;
import com.alphaxine.alphavyne.platform.secrets.api.SecretRefs;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Webhooks to external systems (PLATFORM-111). A subscription names a URL, topic patterns and a SECRET REFERENCE (never the secret). Every outbox event that matches becomes one delivery row
 * (kept so that it can be retried and replayed); a job sends the pending ones as an HMAC-SHA256 signed POST with exponential back-off and parks a delivery as DEAD after
 * events.webhooks.max_attempts. Nothing leaves the system unless events.webhooks.enabled is on, the topic matches events.webhooks.topics_allowed and the host is in events.webhooks.allowed_hosts
 * (https only, no redirects). A-2004 asks which events may leave the network.
 */
@Service
public class WebhookService implements EventSubscriber {
    public static final String SUB = "WEBHOOK_SUB", DELIVERY = "WEBHOOK_DELIVERY", MODULE = "events";
    public static final String ENABLED = "events.webhooks.enabled", HOSTS = "events.webhooks.allowed_hosts", TOPICS = "events.webhooks.topics_allowed", MAX_ATTEMPTS = "events.webhooks.max_attempts",
            ALLOW_HTTP = "events.webhooks.allow_http";
    private final RecordStores stores;
    private final ConfigApi config;
    private final AuditLog audit;
    private final Clock clock;
    private final SecretRefs secrets;
    private final WebhookSender sender;

    public WebhookService(RecordStores stores, ConfigApi config, AuditLog audit, Clock clock, SecretRefs secrets, WebhookSender sender) {
        this.stores = stores; this.config = config; this.audit = audit; this.clock = clock; this.secrets = secrets; this.sender = sender;
    }

    private RecordStore store() { return stores.of(MODULE); }
    private Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.MICROS); }
    public boolean enabled() { return config.bool(ENABLED, "*"); }

    /** What the sender needs for one request. */
    public record Request(String url, String body, Map<String, String> headers) {}

    // ---- patterns ----------------------------------------------------------------------------------------------------------------

    static boolean matches(String pattern, String topic) {
        if (pattern == null || pattern.isBlank()) return false;
        if (pattern.equals("*")) return true;
        return pattern.endsWith("*") ? topic.startsWith(pattern.substring(0, pattern.length() - 1)) : pattern.equals(topic);
    }

    /** Is every topic that the pattern could match inside an allowed pattern? */
    private boolean covered(String t) {
        for (String a : config.stringList(TOPICS, "*")) {
            a = a.trim();
            if (a.equals("*") || a.equals(t)) return true;
            if (a.endsWith("*") && t.startsWith(a.substring(0, a.length() - 1))) return true;
        }
        return false;
    }

    private boolean topicAllowed(String topic) { for (String p : config.stringList(TOPICS, "*")) if (matches(p.trim(), topic)) return true; return false; }

    // ---- subscriptions -----------------------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    @Transactional
    public Map<String, Object> subscribe(String code, String name, String url, List<String> topics, String secretRef, String companyCode, Principal by) {
        if (!enabled()) throw new PlatformException.Conflict("Webhooks are switched off (events.webhooks.enabled).");
        if (code == null || !code.matches("[A-Z][A-Z0-9_]{1,29}")) throw new PlatformException.Invalid("The code is 2 to 30 upper-case letters, digits or _ .");
        checkUrl(url);
        if (topics == null || topics.isEmpty()) throw new PlatformException.Invalid("Name at least one topic (a trailing * matches a prefix).");
        for (String t : topics) {
            if (t == null || !t.matches("[a-z][a-z0-9_.]*\\*?|\\*")) throw new PlatformException.Invalid("Bad topic pattern " + t + ".");
            if (!covered(t)) throw new PlatformException.Invalid("Topic " + t + " is not allowed to leave the system (events.webhooks.topics_allowed).");
        }
        if (!SecretRefs.isReference(secretRef)) throw new PlatformException.Invalid("The signing secret is given as a reference such as env:WEBHOOK_ERP_SECRET, never as the secret itself.");
        if (secrets.resolve(secretRef).filter(v -> v.length() >= 16).isEmpty()) throw new PlatformException.Invalid("The signing secret cannot be resolved or is shorter than 16 characters.");
        Instant at = now();
        Doc d = store().insert(new Doc(0, SUB, code, companyCode == null || companyCode.isBlank() ? null : companyCode, "ACTIVE", null, null, null, 0,
                Data.mapOf("name", name == null ? code : name, "url", url, "topics", new ArrayList<>(topics), "secretRef", secretRef), by.username(), at, by.username(), at, 0));
        audit.record(AuditEvent.of(by.username(), MODULE, "WEBHOOK_CREATED", "webhook", code).withDetail(host(url) + " " + topics));
        return subView(d);
    }

    void checkUrl(String url) {
        URI u;
        try { u = URI.create(url == null ? "" : url.trim()); } catch (IllegalArgumentException e) { throw new PlatformException.Invalid("The URL is not valid."); }
        boolean https = "https".equalsIgnoreCase(u.getScheme());
        if (!https && !("http".equalsIgnoreCase(u.getScheme()) && config.bool(ALLOW_HTTP, "*"))) throw new PlatformException.Invalid("Only https URLs are allowed.");
        if (u.getHost() == null || u.getUserInfo() != null) throw new PlatformException.Invalid("The URL needs a host and no user name or password.");
        if (!hostAllowed(u.getHost())) throw new PlatformException.Invalid("Host " + u.getHost() + " is not in events.webhooks.allowed_hosts.");
    }

    boolean hostAllowed(String host) { for (String h : config.stringList(HOSTS, "*")) if (h.trim().equalsIgnoreCase(host)) return true; return false; }

    private static String host(String url) { try { return URI.create(url).getHost(); } catch (RuntimeException e) { return "?"; } }

    private Map<String, Object> subView(Doc d) {
        return Data.mapOf("code", d.number(), "name", Data.str(d.data(), "name"), "url", Data.str(d.data(), "url"), "topics", d.data().get("topics"), "active", "ACTIVE".equals(d.status()), "companyCode", d.companyCode());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> subscriptions() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc d : store().list(RecordStore.Query.of(SUB).limit(500))) {
            Map<String, Object> m = new LinkedHashMap<>(subView(d));
            long pending = 0, dead = 0;
            for (Doc x : store().list(RecordStore.Query.of(DELIVERY).data("sub", d.number()).limit(1000))) { if ("PENDING".equals(x.status())) pending++; if ("DEAD".equals(x.status())) dead++; }
            m.put("pending", pending); m.put("dead", dead);
            out.add(m);
        }
        out.sort(Comparator.comparing(m -> String.valueOf(m.get("code"))));
        return out;
    }

    @Transactional
    public Map<String, Object> setActive(String code, boolean active, Principal by) {
        Doc d = store().findForUpdate(SUB, code).orElseThrow(() -> new PlatformException.NotFound("No subscription " + code + "."));
        Doc u = d.withStatus(active ? "ACTIVE" : "INACTIVE");
        store().update(u);
        audit.record(AuditEvent.of(by.username(), MODULE, active ? "WEBHOOK_ENABLED" : "WEBHOOK_DISABLED", "webhook", code));
        return subView(u);
    }

    // ---- EventSubscriber: one delivery per matching subscription ----------------------------------------------------------------------

    @Override public String name() { return "webhooks"; }

    @Override public boolean accepts(String topic) { return enabled() && topicAllowed(topic); }

    @Override
    public void handle(String topic, String companyCode, Map<String, Object> payload) {
        if (!enabled() || !topicAllowed(topic)) return;
        String eventId = EventContext.eventId() == null ? UUID.randomUUID().toString() : EventContext.eventId();
        for (Doc s : store().list(RecordStore.Query.of(SUB).status("ACTIVE").limit(500))) {
            if (s.companyCode() != null && !s.companyCode().equals(companyCode)) continue;
            @SuppressWarnings("unchecked") List<String> topics = (List<String>) s.data().getOrDefault("topics", List.of());
            if (topics.stream().noneMatch(p -> matches(p, topic))) continue;
            String number = s.number() + "~" + eventId;
            if (store().find(DELIVERY, number).isPresent()) continue;          // at-least-once: the same event twice makes one delivery
            Map<String, Object> envelope = Data.mapOf("id", eventId, "topic", topic, "companyCode", companyCode, "occurredAt", now().toString(), "payload", payload == null ? Map.of() : payload);
            Instant at = now();
            store().insert(new Doc(0, DELIVERY, number, companyCode, "PENDING", null, null, null, 0,
                    Data.mapOf("sub", s.number(), "topic", topic, "eventId", eventId, "body", Json.write(envelope), "attempts", 0L, "nextAt", at.toString(), "error", "", "httpStatus", 0L), "system", at, "system", at, 0));
        }
    }

    // ---- delivery ---------------------------------------------------------------------------------------------------------------

    public static String sign(String secret, long timestamp, String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal((timestamp + "." + body).getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    public record Run(int sent, int failed, int dead) {}

    /** Sends the deliveries that are due. Each is its own attempt: one failing receiver never blocks the others. */
    @Transactional
    public Run deliverDue(int maxRequested) {
        if (!enabled()) return new Run(0, 0, 0);
        int max = Math.min(maxRequested, 25);       // the sends happen inside one transaction: keep a run short
        int sent = 0, failed = 0, dead = 0;
        long limit = Math.max(1, config.number(MAX_ATTEMPTS, "*"));
        List<Doc> due = new ArrayList<>(store().list(RecordStore.Query.of(DELIVERY).status("PENDING").limit(Math.max(1, max))));
        due.sort(Comparator.comparingLong(Doc::id));
        for (Doc d : due) {
            if (Instant.parse(Data.str(d.data(), "nextAt")).isAfter(now())) continue;
            String error = null;
            int code = 0;
            try {
                Doc s = store().find(SUB, Data.str(d.data(), "sub")).filter(x -> "ACTIVE".equals(x.status())).orElseThrow(() -> new IllegalStateException("subscription is off or gone"));
                String url = Data.str(s.data(), "url");
                checkUrl(url);                                                  // the allow-list is checked again at send time
                String secret = secrets.resolve(Data.str(s.data(), "secretRef")).filter(v -> v.length() >= 16).orElseThrow(() -> new IllegalStateException("signing secret cannot be resolved"));
                long ts = now().getEpochSecond();
                String body = Data.str(d.data(), "body");
                Map<String, String> h = new LinkedHashMap<>();
                h.put("Content-Type", "application/json");
                h.put("X-AlphaVyne-Event", Data.str(d.data(), "topic"));
                h.put("X-AlphaVyne-Delivery", d.number());
                h.put("X-AlphaVyne-Signature", "t=" + ts + ",v1=" + sign(secret, ts, body));
                code = sender.post(new Request(url, body, h), hostAllowed(host(url)));
                if (code < 200 || code >= 300) error = "receiver answered HTTP " + code;
            } catch (RuntimeException e) { error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); }
            Doc cur = store().findForUpdate(DELIVERY, d.number()).orElse(null);
            if (cur == null || !"PENDING".equals(cur.status())) continue;
            long attempts = Data.lng(cur.data(), "attempts") + 1;
            Map<String, Object> data = new LinkedHashMap<>(cur.data());
            data.put("attempts", attempts); data.put("httpStatus", (long) code); data.put("error", error == null ? "" : error.substring(0, Math.min(300, error.length())));
            String status = "DONE";
            if (error == null) sent++;
            else if (attempts >= limit) { status = "DEAD"; dead++; }
            else { status = "PENDING"; failed++; data.put("nextAt", now().plus(Math.min(360, 1L << Math.min(attempts, 9)), ChronoUnit.MINUTES).toString()); }
            store().update(new Doc(cur.id(), DELIVERY, cur.number(), cur.companyCode(), status, null, null, null, 0, data, cur.createdBy(), cur.createdAt(), "system", now(), cur.version()));
        }
        return new Run(sent, failed, dead);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> deliveries(String status, String sub, int limit) {
        RecordStore.Query q = RecordStore.Query.of(DELIVERY).limit(Math.max(1, Math.min(limit, 1000)));
        if (status != null && !status.isBlank()) q = q.status(status);
        if (sub != null && !sub.isBlank()) q = q.data("sub", sub);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc d : store().list(q)) out.add(Data.mapOf("id", d.number(), "sub", Data.str(d.data(), "sub"), "topic", Data.str(d.data(), "topic"), "status", d.status(), "attempts", Data.lng(d.data(), "attempts"),
                "httpStatus", Data.lng(d.data(), "httpStatus"), "error", Data.str(d.data(), "error"), "nextAt", Data.str(d.data(), "nextAt"), "createdAt", d.createdAt().toString()));
        out.sort(Comparator.comparing((Map<String, Object> m) -> String.valueOf(m.get("createdAt"))).reversed());
        return out;
    }

    /** Puts a DEAD or DONE delivery back to PENDING (retry or replay), with the same body and delivery id so the receiver can recognise it. */
    @Transactional
    public Map<String, Object> requeue(String id, Principal by) {
        Doc d = store().findForUpdate(DELIVERY, id).orElseThrow(() -> new PlatformException.NotFound("No delivery " + id + "."));
        if ("PENDING".equals(d.status())) throw new PlatformException.Conflict("Already waiting to be sent.");
        Map<String, Object> data = new LinkedHashMap<>(d.data());
        data.put("attempts", 0L); data.put("nextAt", now().toString()); data.put("error", "");
        store().update(new Doc(d.id(), DELIVERY, d.number(), d.companyCode(), "PENDING", null, null, null, 0, data, d.createdBy(), d.createdAt(), by.username(), now(), d.version()));
        audit.record(AuditEvent.of(by.username(), MODULE, "WEBHOOK_REQUEUED", "webhook_delivery", id));
        return Data.mapOf("requeued", id);
    }

    /** A test delivery with a harmless payload, to check the receiver and the signature. */
    @Transactional
    public Map<String, Object> test(String code, Principal by) {
        if (!enabled()) throw new PlatformException.Conflict("Webhooks are switched off (events.webhooks.enabled).");
        Doc s = store().find(SUB, code).orElseThrow(() -> new PlatformException.NotFound("No subscription " + code + "."));
        String eventId = UUID.randomUUID().toString();
        Instant at = now();
        Map<String, Object> envelope = Data.mapOf("id", eventId, "topic", "events.webhook.test", "companyCode", null, "occurredAt", at.toString(), "payload", Map.of("message", "test delivery"));
        store().insert(new Doc(0, DELIVERY, code + "~" + eventId, null, "PENDING", null, null, null, 0,
                Data.mapOf("sub", code, "topic", "events.webhook.test", "eventId", eventId, "body", Json.write(envelope), "attempts", 0L, "nextAt", at.toString(), "error", "", "httpStatus", 0L), by.username(), at, by.username(), at, 0));
        audit.record(AuditEvent.of(by.username(), MODULE, "WEBHOOK_TEST", "webhook", s.number()));
        return Data.mapOf("queued", code + "~" + eventId);
    }

    @Component public static class Keys implements ConfigKeyProvider {
        @Override public List<ConfigKeySpec> keys() {
            return List.of(new ConfigKeySpec(ENABLED, ValueType.BOOLEAN, "Webhooks: send matching events to external systems as signed POST requests. Off: nothing leaves the system (A-2004)", false),
                    new ConfigKeySpec(HOSTS, ValueType.STRING_LIST, "Host names a webhook may call (exact match). Empty = none", List.of()),
                    new ConfigKeySpec(TOPICS, ValueType.STRING_LIST, "Event topics that may leave the system (a trailing * matches a prefix, for example mm.po.*). Empty = none. Events can carry personal data: list only what the receiver needs", List.of()),
                    new ConfigKeySpec(MAX_ATTEMPTS, ValueType.NUMBER, "Attempts per delivery before it is parked as DEAD (waiting times 2, 4, 8 ... minutes, at most 6 hours)", 8L),
                    new ConfigKeySpec(ALLOW_HTTP, ValueType.BOOLEAN, "Allow plain http URLs (for a receiver inside the network only; the host must still be in the allow-list)", false));
        }
    }
}
