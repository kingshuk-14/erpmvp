package com.alphaxine.alphavyne.platform.ops.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.ErrorSink;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.ops.api.AppLog;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Application log with severity and object, grouped server errors and a record of refusals (PLATFORM-065, 068, 011, 069). Stored in the ops record table as kinds APPLOG, ERRGROUP and DENIAL.
 * Everything is off until ops.log.enabled. This class never throws into the caller: a log must not change what a request does. Personal data does not belong in a message; the text of a server
 * error is clipped and carries the exception class and the first application frame only, never the request body.
 */
@Service
public class AppLogService implements AppLog, ErrorSink {
    public static final String APPLOG = "APPLOG", ERRGROUP = "ERRGROUP", DENIAL = "DENIAL", MODULE = "ops";
    static final Pattern MISSING = Pattern.compile("include ([a-z][a-z0-9_]*\\.[a-z][a-z0-9_]*\\.[a-z][a-z0-9_]*)");
    private final RecordStores stores;
    private final ConfigApi config;
    private final AuditLog audit;
    private final Clock clock;

    public AppLogService(RecordStores stores, ConfigApi config, AuditLog audit, Clock clock) {
        this.stores = stores; this.config = config; this.audit = audit; this.clock = clock;
        com.alphaxine.alphavyne.platform.common.SlowStatements.register(this);
    }

    private RecordStore store() { return stores.of(MODULE); }

    private Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.MICROS); }

    public boolean enabled() { return config.bool(OpsConfigKeys.LOG_ENABLED, "*"); }

    private static String clip(String s, int n) { return s == null ? "" : s.length() > n ? s.substring(0, n) : s; }

    private static String user() {
        try { return com.alphaxine.alphavyne.platform.security.CurrentUser.require().username(); } catch (RuntimeException e) { return "(none)"; }
    }

    // ---- writing -----------------------------------------------------------------------------------------------------------------

    @Override
    public void log(Level level, String source, String object, String message) {
        if (!enabled()) return;
        try {
            Instant at = now();
            Map<String, Object> d = Data.mapOf("source", clip(source, 40), "object", clip(object, 120), "message", clip(message, 1000), "user", user());
            String id = com.alphaxine.alphavyne.platform.common.http.CorrelationId.current();
            if (id != null) d.put("requestId", id);
            store().insert(new Doc(0, APPLOG, UUID.randomUUID().toString(), null, level == null ? "INFO" : level.name(), null, null, null, 0, d, "system", at, "system", at, 0));
        } catch (RuntimeException ignored) { /* never fail the caller */ }
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public void unexpected(String requestId, String message, Throwable cause) {
        if (!enabled()) return;
        try {
            Instant at = now();
            String cls = cause == null ? "Unknown" : cause.getClass().getName();
            String frame = "";
            if (cause != null) for (StackTraceElement e : cause.getStackTrace()) if (e.getClassName().startsWith("com.alphaxine.alphavyne")) { frame = e.getClassName() + "." + e.getMethodName() + ":" + e.getLineNumber(); break; }
            String fp = fingerprint(cls + "|" + frame);
            Doc g = store().getOrCreateForUpdate(new Doc(0, ERRGROUP, fp, null, "OPEN", null, null, null, 0,
                    Data.mapOf("count", 0L, "exception", cls, "frame", frame, "sample", clip(message, 300), "firstAt", at.toString()), "system", at, "system", at, 0));
            Map<String, Object> d = new LinkedHashMap<>(g.data());
            d.put("count", Data.lng(d, "count") + 1); d.put("lastAt", at.toString()); d.put("lastUser", user());
            if (requestId != null) d.put("lastRequestId", requestId);
            store().update(new Doc(g.id(), ERRGROUP, fp, null, "ACKED".equals(g.status()) ? "OPEN" : g.status(), null, null, null, 0, d, g.createdBy(), g.createdAt(), "system", at, g.version()));   // a new occurrence reopens an acknowledged group
            log(Level.ERROR, "http", "error group " + fp, cls + (frame.isEmpty() ? "" : " at " + frame));
        } catch (RuntimeException ignored) { /* never fail the caller */ }
    }

    @Override
    public void denied(String requestId, String message) {
        if (!enabled()) return;
        try {
            Instant at = now();
            Matcher m = MISSING.matcher(message == null ? "" : message);
            Map<String, Object> d = Data.mapOf("user", user(), "message", clip(message, 300));
            if (m.find()) d.put("permission", m.group(1));
            if (requestId != null) d.put("requestId", requestId);
            store().insert(new Doc(0, DENIAL, UUID.randomUUID().toString(), null, "DENIED", null, null, null, 0, d, "system", at, "system", at, 0));
        } catch (RuntimeException ignored) { /* never fail the caller */ }
    }

    @Override
    public void slow(String statement, long millis) {
        if (!enabled()) return;
        long limit = config.number(OpsConfigKeys.SLOW_MS, "*");
        if (limit <= 0 || millis < limit) return;
        log(Level.WARN, "database", "slow statement", clip(statement, 200) + " took " + millis + " ms");
    }

    static String fingerprint(String s) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8)), 0, 8); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    // ---- reading -----------------------------------------------------------------------------------------------------------------

    public record Entry(String id, String at, String level, String source, String object, String message, String user, String requestId) {}

    private static Entry entry(Doc d) {
        return new Entry(d.number(), d.createdAt().toString(), d.status(), Data.str(d.data(), "source"), Data.str(d.data(), "object"), Data.str(d.data(), "message"), Data.str(d.data(), "user"), Data.str(d.data(), "requestId"));
    }

    public List<Entry> entries(String level, String source, String text, int limit) {
        List<Entry> out = new ArrayList<>();
        String lv = level == null || level.isBlank() ? null : level.trim().toUpperCase(java.util.Locale.ROOT);
        for (Doc d : store().list(RecordStore.Query.of(APPLOG).status(lv).text(text).limit(Math.max(1, Math.min(limit, 1000))))) {
            if (source != null && !source.isBlank() && !source.trim().equals(Data.str(d.data(), "source"))) continue;
            out.add(entry(d));
        }
        return out;
    }

    public record Group(String id, String status, long count, String exception, String frame, String sample, String firstAt, String lastAt, String lastRequestId, String ackedBy) {}

    public List<Group> groups(boolean openOnly) {
        List<Group> out = new ArrayList<>();
        for (Doc d : store().list(RecordStore.Query.of(ERRGROUP).status(openOnly ? "OPEN" : null).limit(500))) {
            Map<String, Object> x = d.data();
            out.add(new Group(d.number(), d.status(), Data.lng(x, "count"), Data.str(x, "exception"), Data.str(x, "frame"), Data.str(x, "sample"), Data.str(x, "firstAt"), Data.str(x, "lastAt"), Data.str(x, "lastRequestId"), Data.str(x, "ackedBy")));
        }
        return out;
    }

    @org.springframework.transaction.annotation.Transactional
    public void acknowledge(String id, Principal by) {
        Doc g = store().findForUpdate(ERRGROUP, id).orElseThrow(() -> new PlatformException.NotFound("Error group not found."));
        Map<String, Object> d = new LinkedHashMap<>(g.data());
        d.put("ackedBy", by.username()); d.put("ackedAt", now().toString());
        store().update(new Doc(g.id(), ERRGROUP, id, null, "ACKED", null, null, null, 0, d, g.createdBy(), g.createdAt(), by.username(), now(), g.version()));
        audit.record(AuditEvent.of(by.username(), "ops", "ERROR_GROUP_ACKED", "error_group", id));
    }

    public record Denial(String id, String at, String user, String permission, String message, String requestId) {}

    public List<Denial> denials(String user, int limit) {
        List<Denial> out = new ArrayList<>();
        for (Doc d : store().list(RecordStore.Query.of(DENIAL).limit(Math.max(1, Math.min(limit, 1000))))) {
            if (user != null && !user.isBlank() && !user.trim().equals(Data.str(d.data(), "user"))) continue;
            out.add(new Denial(d.number(), d.createdAt().toString(), Data.str(d.data(), "user"), Data.str(d.data(), "permission"), Data.str(d.data(), "message"), Data.str(d.data(), "requestId")));
        }
        return out;
    }

    /** Everything recorded under one support reference (the id shown in an error message): log lines, the grouped error it fell into and the refusals. */
    public Map<String, Object> trace(String requestId) {
        if (requestId == null || requestId.isBlank()) throw new PlatformException.BadRequest("A reference is needed.");
        String id = requestId.trim();
        Map<String, Object> out = new LinkedHashMap<>();
        List<Entry> lines = new ArrayList<>();
        for (Doc d : store().list(RecordStore.Query.of(APPLOG).data("requestId", id).limit(200))) lines.add(entry(d));
        List<Denial> den = new ArrayList<>();
        for (Doc d : store().list(RecordStore.Query.of(DENIAL).data("requestId", id).limit(50))) den.add(new Denial(d.number(), d.createdAt().toString(), Data.str(d.data(), "user"), Data.str(d.data(), "permission"), Data.str(d.data(), "message"), id));
        out.put("requestId", id); out.put("log", lines); out.put("denials", den);
        out.put("errorGroups", groups(false).stream().filter(g -> id.equals(g.lastRequestId())).toList());
        return out;
    }
}
