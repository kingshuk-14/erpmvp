package com.alphaxine.alphavyne.platform.records.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.RecordExportGuard;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;

/**
 * Incremental feed of a document kind for BI tools and data warehouses (PLATFORM-104): the rows the caller may read (the engine applies permission, organisation scope and field masking),
 * oldest change first, with a cursor so that the next call continues where the last stopped. A service account with a read role is the intended caller. There is no read replica: the feed
 * reads the primary database (A-2006). Kinds whose owner refuses export (HR) are refused here too. Off until records.feed.enabled.
 */
@Service
public class RecordFeedService {
    public static final String ENABLED = "records.feed.enabled", MAX_ROWS = "records.feed.max_rows";
    private final DocEngine engine;
    private final ConfigApi config;
    private final AuditLog audit;
    private final List<RecordExportGuard> guards;

    public RecordFeedService(DocEngine engine, ConfigApi config, AuditLog audit, List<RecordExportGuard> guards) { this.engine = engine; this.config = config; this.audit = audit; this.guards = guards; }

    public boolean enabled() { return config.bool(ENABLED, "*"); }

    /** @param cursor "" for the first call, else the {@code next} of the previous answer ({@code <updatedAt>|<id>}) */
    public Map<String, Object> feed(String module, String kind, String cursor, Integer limit, Principal by) {
        if (!enabled()) throw new PlatformException.Forbidden("The data feed is switched off (records.feed.enabled).");
        for (RecordExportGuard g : guards) { var why = g.refuse(module, kind, by); if (why.isPresent()) throw new PlatformException.Forbidden(why.get()); }
        long cap = Math.max(1, config.number(MAX_ROWS, "*"));
        int n = (int) Math.min(cap, limit == null || limit < 1 ? cap : limit);
        String since = "", afterId = "0";
        if (cursor != null && !cursor.isBlank()) {
            int i = cursor.lastIndexOf('|');
            if (i < 1) throw new PlatformException.BadRequest("The cursor is not one this feed returned.");
            since = cursor.substring(0, i); afterId = cursor.substring(i + 1);
            try { java.time.Instant.parse(since); Long.parseLong(afterId); } catch (RuntimeException e) { throw new PlatformException.BadRequest("The cursor is not one this feed returned."); }
        }
        List<Doc> docs = engine.list(module, kind, RecordStore.Query.of(kind).limit(100_000), by);
        final String s = since; final long a = Long.parseLong(afterId);
        List<Doc> after = new ArrayList<>();
        for (Doc d : docs) {
            int c = s.isEmpty() ? 1 : d.updatedAt().compareTo(java.time.Instant.parse(s));
            if (c > 0 || (c == 0 && d.id() > a)) after.add(d);
        }
        after.sort(Comparator.comparing(Doc::updatedAt).thenComparingLong(Doc::id));
        boolean more = after.size() > n;
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc d : after.subList(0, Math.min(n, after.size()))) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("number", d.number()); r.put("status", d.status()); r.put("companyCode", d.companyCode()); r.put("docDate", d.docDate() == null ? null : d.docDate().toString());
            r.put("partnerId", d.partnerId()); r.put("currency", d.currency()); r.put("amount", d.amount()); r.put("updatedAt", d.updatedAt().toString()); r.put("rowId", d.id()); r.put("data", d.data());
            rows.add(r);
        }
        String next = rows.isEmpty() ? (cursor == null ? "" : cursor) : rows.get(rows.size() - 1).get("updatedAt") + "|" + rows.get(rows.size() - 1).get("rowId");
        audit.record(AuditEvent.of(by.username(), "records", "FEED_READ", module + "." + kind, next).withDetail(rows.size() + " rows"));
        return Map.of("rows", rows, "next", next, "more", more);
    }

    @Component public static class Keys implements ConfigKeyProvider {
        @Override public List<ConfigKeySpec> keys() {
            return List.of(new ConfigKeySpec(ENABLED, ValueType.BOOLEAN, "Data feed for BI tools (GET /api/records/feed/{module}/{kind}, incremental, cursor based) for callers who may read the kind. Off: refused (A-2006)", false),
                    new ConfigKeySpec(MAX_ROWS, ValueType.NUMBER, "Most rows one feed call returns", 2000L));
        }
    }
}
