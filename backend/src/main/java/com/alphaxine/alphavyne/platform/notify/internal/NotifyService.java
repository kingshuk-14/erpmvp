package com.alphaxine.alphavyne.platform.notify.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.mail.api.MailApi;
import com.alphaxine.alphavyne.platform.mail.api.MailDocTypes;
import com.alphaxine.alphavyne.platform.mail.api.MailRequest;
import com.alphaxine.alphavyne.platform.mail.api.MailResult;
import com.alphaxine.alphavyne.platform.notify.api.NotifyApi;
import com.alphaxine.alphavyne.platform.notify.api.NotifyTypes;
import com.alphaxine.alphavyne.platform.notify.api.RecipientResolver;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Notification framework (PLATFORM-116, 118): templates with placeholders and languages, rules from events to recipients, an in-app inbox per user and optional e-mail through the
 * mail channel. Everything is off until notify.enabled. A notification is never a business step: delivery problems are recorded on the notification and never fail the event or the caller.
 */
@Service
public class NotifyService implements NotifyApi {
    private static final Logger log = LoggerFactory.getLogger(NotifyService.class);
    public static final String NOTIFICATION = "NOTIFICATION", UNREAD = "UNREAD", READ = "READ";
    private final RecordStores stores;
    private final ConfigApi config;
    private final MailApi mail;
    private final AuditLog audit;
    private final Clock clock;
    private final List<RecipientResolver> resolvers;

    public NotifyService(RecordStores stores, ConfigApi config, MailApi mail, AuditLog audit, Clock clock, List<RecipientResolver> resolvers) {
        this.stores = stores; this.config = config; this.mail = mail; this.audit = audit; this.clock = clock; this.resolvers = resolvers;
    }

    private RecordStore store() { return stores.of(NotifyTypes.MODULE); }

    private Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.MICROS); }

    @Override public boolean enabled() { return config.bool(NotifyConfigKeys.ENABLED, null); }

    // ---- templates -------------------------------------------------------------------------------------------------------------------

    /** The active template of a family in the wanted language, else in the default language, else none (a message without a template is not sent). */
    Doc template(String family, String language) {
        List<Doc> all = store().list(RecordStore.Query.of("ref." + NotifyTypes.TEMPLATE).status("ACTIVE").limit(2000));
        String def = lower(config.string(NotifyConfigKeys.LANGUAGE, null));
        Doc fallback = null;
        for (Doc t : all) {
            if (!family.equals(Data.str(t.data(), "family"))) continue;
            String l = lower(Data.str(t.data(), "language"));
            if (language != null && l.equals(lower(language))) return t;
            if (l.equals(def)) fallback = t;
        }
        return fallback;
    }

    private static String lower(String s) { return s == null ? "" : s.trim().toLowerCase(Locale.ROOT); }

    // ---- sending ---------------------------------------------------------------------------------------------------------------------

    @Override
    @Transactional
    public Result send(Message m) { return deliver(m, true, true); }

    private Result deliver(Message m, boolean inApp, boolean wantMail) {
        if (!enabled()) return Result.OFF;
        if (m.user() == null && m.email() == null) return new Result(false, "NOT_REQUESTED", "No recipient.");
        Doc t = template(m.family(), m.language());
        if (t == null) { log.warn("Notification family {} has no active template; nothing sent", m.family()); return new Result(false, "NOT_REQUESTED", "No active template for family " + m.family() + "."); }
        Map<String, Object> vars = m.vars() == null ? Map.of() : m.vars();
        String subject = Placeholders.render(Data.str(t.data(), "subject"), vars), body = Placeholders.render(Data.str(t.data(), "body"), vars);
        boolean created = false;
        String mailStatus = "NOT_REQUESTED", detail = "";
        String key = (m.dedupKey() == null ? UUID.randomUUID().toString() : m.dedupKey()) + "|" + (m.user() == null ? m.email() : m.user());
        if (inApp && m.user() != null) {
            Map<String, Object> d = Data.mapOf("user", m.user(), "subject", subject, "body", body, "family", m.family(), "relatedKind", nz(m.relatedKind()), "relatedNumber", nz(m.relatedNumber()), "emailStatus", "NOT_REQUESTED");
            Instant at = now();
            try {
                store().insert(new Doc(0, NOTIFICATION, UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString(), null, UNREAD, null, null, null, 0, d, "system", at, "system", at, 0));
                created = true;
            } catch (PlatformException.Conflict dup) { return new Result(false, "NOT_REQUESTED", "Already delivered (same key)."); }
        }
        if (wantMail && m.email() != null && !m.email().isBlank()) {
            if (!config.bool(NotifyConfigKeys.EMAIL, null)) { mailStatus = "NOT_REQUESTED"; detail = "notify.email.enabled is off."; }
            else {
                String kind = m.mailKind() == null || !MailDocTypes.known(m.mailKind()) ? MailDocTypes.HR_NOTICE : m.mailKind();
                MailResult r = mail.send(MailRequest.internal(kind, List.of(m.email()), subject, body, nz(m.relatedKind()), nz(m.relatedNumber()), "notify|" + key));
                mailStatus = r.status(); detail = r.detail() == null ? "" : r.detail();
            }
            if (created) {
                String id = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
                Doc cur = store().find(NOTIFICATION, id).orElse(null);
                if (cur != null) store().update(new Doc(cur.id(), NOTIFICATION, id, null, cur.status(), null, null, null, 0, cur.put("emailStatus", mailStatus).data(), cur.createdBy(), cur.createdAt(), "system", now(), cur.version()));
            }
        }
        return new Result(created, mailStatus, detail);
    }

    private static String nz(String s) { return s == null ? "" : s; }

    private static String str(Object o) { return o == null ? null : String.valueOf(o); }

    // ---- rules -----------------------------------------------------------------------------------------------------------------------

    /** Called by the event subscriber for every outbox event. Never throws. */
    public int onEvent(String topic, String company, Map<String, Object> payload) {
        if (!enabled()) return 0;
        int sent = 0;
        try {
            Doc doc = null; boolean loaded = false;
            for (Doc rule : store().list(RecordStore.Query.of("ref." + NotifyTypes.RULE).status("ACTIVE").limit(1000))) {
                if (!topicMatches(Data.str(rule.data(), "topic"), topic)) continue;
                if (!loaded) { doc = load(topic, payload); loaded = true; }
                Map<String, Object> vars = vars(topic, company, payload, doc);
                String wf = Data.str(rule.data(), "whenField");
                if (wf != null && !wf.isBlank() && !String.valueOf(vars.getOrDefault(wf, vars.getOrDefault("data." + wf, ""))).equals(Data.str(rule.data(), "whenValue") == null ? "" : Data.str(rule.data(), "whenValue"))) continue;
                for (RecipientResolver.Recipient rc : recipients(rule, topic, payload, doc)) {
                    String channel = Data.str(rule.data(), "channel");
                    boolean inApp = !"EMAIL".equals(channel), wantMail = !"IN_APP".equals(channel);
                    Map<String, Object> v = new LinkedHashMap<>(vars); v.put("recipient", rc.username() == null ? "" : rc.username());
                    Result res = deliver(new Message(Data.str(rule.data(), "family"), rc.username(), rc.email(), rc.language(), v, str(vars.get("kind")), str(vars.get("number")),
                            rule.number() + "|" + topic + "|" + str(vars.get("number")) + "|" + str(vars.get("status")) + "|" + str(payload.get("dedup")), Data.str(rule.data(), "mailKind")), inApp, wantMail);
                    if (res.inApp() || "SENT".equals(res.email())) sent++;
                }
            }
        } catch (RuntimeException e) { log.warn("Notification rules failed for event {}: {}", topic, e.toString()); }
        return sent;
    }

    static boolean topicMatches(String pattern, String topic) {
        if (pattern == null || pattern.isBlank()) return false;
        String p = pattern.trim();
        return p.endsWith("*") ? topic.startsWith(p.substring(0, p.length() - 1)) : p.equals(topic);
    }

    private Doc load(String topic, Map<String, Object> payload) {
        String[] t = topic.split("\\.");
        String number = Data.str(payload, "number");
        if (t.length < 3 || number == null) return null;
        try { return stores.of(t[0]).find(t[1].toUpperCase(Locale.ROOT), number).orElse(null); }
        catch (RuntimeException e) { return null; }
    }

    private Map<String, Object> vars(String topic, String company, Map<String, Object> payload, Doc doc) {
        Map<String, Object> v = new LinkedHashMap<>();
        String[] t = topic.split("\\.");
        v.put("topic", topic); v.put("module", t.length > 0 ? t[0] : ""); v.put("kind", t.length > 1 ? t[1].toUpperCase(Locale.ROOT) : ""); v.put("action", t.length > 2 ? t[2] : "");
        v.put("number", Data.str(payload, "number")); v.put("status", Data.str(payload, "status")); v.put("amount", payload.get("amount")); v.put("currency", payload.get("currency")); v.put("companyCode", company);
        Map<String, Object> ev = new LinkedHashMap<>(payload);   // extra payload fields are placeholders as {{event.weekStart}}
        v.put("event", ev);
        if (doc != null) { Map<String, Object> data = new LinkedHashMap<>(doc.data()); data.remove("lines"); v.put("data", data); v.put("createdBy", doc.createdBy()); }
        return v;
    }

    private List<RecipientResolver.Recipient> recipients(Doc rule, String topic, Map<String, Object> payload, Doc doc) {
        String type = Data.str(rule.data(), "recipientType"), val = Data.str(rule.data(), "recipientValue");
        List<RecipientResolver.Recipient> out = new ArrayList<>();
        switch (type == null ? "" : type) {
            case "USER" -> { if (val != null) out.add(new RecipientResolver.Recipient(val.trim(), null, null)); }
            case "EMAIL" -> { if (val != null) out.add(new RecipientResolver.Recipient(null, val.trim(), null)); }
            case "CREATOR" -> { if (doc != null) out.add(new RecipientResolver.Recipient(doc.createdBy(), null, null)); }
            case "RELATION" -> {
                for (RecipientResolver r : resolvers) if (r.relation().equals(val) && doc != null) {
                    String[] t = topic.split("\\.");
                    out.addAll(r.resolve(new RecipientResolver.Context(t[0], doc.kind(), doc.number(), doc.data(), doc.createdBy())));
                }
            }
            default -> { }
        }
        return out;
    }

    // ---- inbox -----------------------------------------------------------------------------------------------------------------------

    public record View(String id, String subject, String body, String status, String relatedKind, String relatedNumber, String createdAt, String emailStatus) {}

    private static View view(Doc d) {
        return new View(d.number(), Data.str(d.data(), "subject"), Data.str(d.data(), "body"), d.status(), Data.str(d.data(), "relatedKind"), Data.str(d.data(), "relatedNumber"), d.createdAt().toString(), Data.str(d.data(), "emailStatus"));
    }

    @Transactional(readOnly = true)
    public List<View> mine(Principal by, boolean unreadOnly) {
        List<View> out = new ArrayList<>();
        for (Doc d : store().list(RecordStore.Query.of(NOTIFICATION).data("user", by.username()).limit(200))) if (!unreadOnly || UNREAD.equals(d.status())) out.add(view(d));
        return out;
    }

    @Transactional(readOnly = true)
    public long unread(Principal by) { return store().list(RecordStore.Query.of(NOTIFICATION).data("user", by.username()).status(UNREAD).limit(1000)).size(); }

    @Transactional
    public int markRead(Principal by, String id) {
        Doc d = store().findForUpdate(NOTIFICATION, id).orElseThrow(() -> new PlatformException.NotFound("Notification not found."));
        if (!by.username().equals(Data.str(d.data(), "user"))) throw new PlatformException.NotFound("Notification not found.");   // another person's notification is not revealed
        if (READ.equals(d.status())) return 0;
        store().update(new Doc(d.id(), NOTIFICATION, d.number(), null, READ, null, null, null, 0, d.data(), d.createdBy(), d.createdAt(), by.username(), now(), d.version()));
        return 1;
    }

    @Transactional
    public int markAllRead(Principal by) {
        int n = 0;
        for (Doc d : store().list(RecordStore.Query.of(NOTIFICATION).data("user", by.username()).status(UNREAD).limit(1000))) n += markRead(by, d.number());
        return n;
    }

    /** Template preview for the admin: renders a family with sample values and lists the placeholders without a value. */
    public Map<String, Object> preview(String family, String language, Map<String, Object> sample, Principal by) {
        Doc t = template(family, language);
        if (t == null) throw new PlatformException.NotFound("No active template for family " + family + ".");
        Map<String, Object> s = sample == null ? Map.of() : sample;
        java.util.Set<String> used = new java.util.TreeSet<>(Placeholders.used(Data.str(t.data(), "subject")));
        used.addAll(Placeholders.used(Data.str(t.data(), "body")));
        Map<String, String> flat = Placeholders.flatten(s);
        List<String> missing = new ArrayList<>();
        for (String u : used) if (!flat.containsKey(u)) missing.add(u);
        audit.record(AuditEvent.of(by.username(), "notify", "TEMPLATE_PREVIEW", "NOTIFY_TEMPLATE", t.number()));
        return Data.mapOf("template", t.number(), "subject", Placeholders.render(Data.str(t.data(), "subject"), s), "body", Placeholders.render(Data.str(t.data(), "body"), s), "missingPlaceholders", missing);
    }

    @Transactional(readOnly = true)
    public List<View> log(int limit) {
        List<View> out = new ArrayList<>();
        for (Doc d : store().list(RecordStore.Query.of(NOTIFICATION).limit(Math.max(1, Math.min(limit, 500))))) out.add(view(d));
        return out;
    }
}
