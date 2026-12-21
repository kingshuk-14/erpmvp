package com.alphaxine.alphavyne.platform.audit.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.audit.api.AuditReader;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditService implements AuditLog, AuditReader {
    static final int MAX_LIMIT = 500;
    public static final int EXPORT_MAX = 10_000;

    private final AuditStore store;
    private final Clock clock;

    public AuditService(AuditStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void record(AuditEvent e) {
        if (e == null || blank(e.actor()) || blank(e.module()) || blank(e.action())) {
            // An unattributable audit record is worse than a failed request: fail loudly.
            throw new PlatformException.Invalid("Audit event needs actor, module and action.");
        }
        store.insert(new AuditStore.Row(0, clock.instant(), e.actor(), e.module(), e.action(), e.objectType(),
                e.objectId(), e.before(), e.after(), e.detail()));
    }

    public List<AuditStore.Row> query(String module, String actor, String objectType, String objectId, Integer limit) { return query(module, actor, objectType, objectId, null, null, null, limit); }

    /** As above with an action prefix (for example LOGIN) and a day range: from inclusive, to inclusive (whole days, UTC). */
    public List<AuditStore.Row> query(String module, String actor, String objectType, String objectId, String action, String from, String to, Integer limit) {
        int l = limit == null ? 100 : Math.max(1, Math.min(limit, MAX_LIMIT));
        return store.query(new AuditStore.Filter(nz(module), nz(actor), nz(objectType), nz(objectId), l, nz(action), day(from, false), day(to, true)));
    }

    private static java.time.Instant day(String s, boolean endInclusive) {
        if (nz(s) == null) return null;
        try { java.time.LocalDate d = java.time.LocalDate.parse(s.trim()); return (endInclusive ? d.plusDays(1) : d).atStartOfDay(java.time.ZoneOffset.UTC).toInstant(); }
        catch (java.time.format.DateTimeParseException e) { throw new PlatformException.Invalid("Dates are written yyyy-mm-dd."); }
    }

    /** CSV of the filtered trail, newest first, at most the configured number of rows. The export itself is audited (who, filter, rows). */
    public String exportCsv(String actorOfExport, String module, String actor, String objectType, String objectId, String action, String from, String to, int maxRows) {
        int cap = Math.max(1, Math.min(maxRows, 100_000));
        List<AuditStore.Row> rows = store.query(new AuditStore.Filter(nz(module), nz(actor), nz(objectType), nz(objectId), cap, nz(action), day(from, false), day(to, true)));
        StringBuilder sb = new StringBuilder("id,at,actor,module,action,objectType,objectId,detail\n");
        for (AuditStore.Row r : rows) sb.append(r.id()).append(',').append(r.at()).append(',').append(csv(r.actor())).append(',').append(csv(r.module())).append(',').append(csv(r.action())).append(',').append(csv(r.objectType())).append(',').append(csv(r.objectId())).append(',').append(csv(r.detail())).append('\n');
        record(new AuditEvent(actorOfExport, "audit", "AUDIT_EXPORTED", "audit", "export", null, null, "filter module=" + module + " actor=" + actor + " action=" + action + " from=" + from + " to=" + to + "; " + rows.size() + " rows"));
        return sb.toString();
    }

    /** Spreadsheet formulas are neutralised: a cell that starts with = + - or @ gets a leading quote. */
    static String csv(String v) {
        if (v == null) return "";
        String s = v.replace("\r", " ").replace("\n", " ");
        if (!s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        return '"' + s.replace("\"", "\"\"") + '"';
    }

    static final java.util.List<String> SECURITY_WORDS = java.util.List.of("LOGIN", "LOCK", "PASSWORD", "ROLE", "SESSION", "SOD", "SCOPE", "GROUP", "RECERT", "MFA", "LOGOUT", "REVOKE", "FIREFIGHTER", "SERVICE", "SCIM");

    public static boolean isSecurityAction(String action) {
        String a = action == null ? "" : action.toUpperCase(java.util.Locale.ROOT);
        return SECURITY_WORDS.stream().anyMatch(a::contains);
    }

    /** Security review (PLATFORM-121): identity and access events of the last N days grouped by day and kind, the failed sign-ins per user, and the newest events. Counts only what the audit trail holds. */
    public java.util.Map<String, Object> securitySummary(int days) {
        int d = Math.max(1, Math.min(days, 90));
        java.time.Instant from = java.time.LocalDate.now(clock).minusDays(d - 1L).atStartOfDay(java.time.ZoneOffset.UTC).toInstant();
        List<AuditStore.Row> rows = store.query(new AuditStore.Filter("iam", null, null, null, 20000, null, from, null));
        java.util.Map<String, java.util.Map<String, Long>> perDay = new java.util.TreeMap<>();
        java.util.Map<String, Long> failedByUser = new java.util.TreeMap<>(), totals = new java.util.TreeMap<>();
        List<AuditStore.Row> recent = new java.util.ArrayList<>();
        for (AuditStore.Row r : rows) {
            if (!isSecurityAction(r.action())) continue;
            String day = r.at().atZone(java.time.ZoneOffset.UTC).toLocalDate().toString();
            perDay.computeIfAbsent(day, k -> new java.util.TreeMap<>()).merge(r.action(), 1L, Long::sum);
            totals.merge(r.action(), 1L, Long::sum);
            if (r.action().toUpperCase(java.util.Locale.ROOT).contains("FAIL")) failedByUser.merge(r.actor(), 1L, Long::sum);
            if (recent.size() < 50) recent.add(r);
        }
        return java.util.Map.of("days", d, "from", from.toString(), "totals", totals, "perDay", perDay, "failedByUser", failedByUser, "recent", recent, "truncated", rows.size() >= 20000);
    }

    /**
     * Pull feed for a SIEM (PLATFORM-121): rows with an id above {@code afterId}, oldest first, for one module (default iam = sign-ins, role and user changes, sessions, reviews), at most {@code limit}.
     * The caller keeps {@code next} and asks again from there; nothing is pushed anywhere (where alerts go is decision A-1209).
     */
    public java.util.Map<String, Object> feed(String module, Long afterId, Integer limit) {
        int l = Math.max(1, Math.min(limit == null ? 500 : limit, 5000));
        long after = afterId == null ? 0 : afterId;
        List<AuditStore.Row> rows = new java.util.ArrayList<>();
        for (AuditStore.Row r : store.query(new AuditStore.Filter(nz(module) == null ? "iam" : module, null, null, null, 100_000))) if (r.id() > after) rows.add(r);
        rows.sort(java.util.Comparator.comparingLong(AuditStore.Row::id));
        if (rows.size() > l) rows = new java.util.ArrayList<>(rows.subList(0, l));
        long next = rows.isEmpty() ? after : rows.get(rows.size() - 1).id();
        return java.util.Map.of("events", rows, "next", next, "count", rows.size());
    }

    @Override
    public List<AuditReader.Entry> read(String module, String objectType, String objectId, int limit) {
        int l = Math.max(1, Math.min(limit, 100_000));
        List<AuditReader.Entry> out = new java.util.ArrayList<>();
        for (AuditStore.Row r : store.query(new AuditStore.Filter(nz(module), null, nz(objectType), nz(objectId), l))) out.add(new AuditReader.Entry(r.id(), r.at(), r.actor(), r.module(), r.action(), r.objectType(), r.objectId(), r.before(), r.after(), r.detail()));
        out.sort(java.util.Comparator.comparing(AuditReader.Entry::at).thenComparingLong(AuditReader.Entry::id));
        return out;
    }

    private static boolean blank(String s) { return s == null || s.isBlank(); }

    private static String nz(String s) { return s == null || s.isBlank() ? null : s; }
}
