package com.alphaxine.alphavyne.platform.privacy.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.privacy.KindRetention;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.platform.privacy.api.PrivacyTypes;
import com.alphaxine.alphavyne.platform.privacy.api.ReadAccessLog;
import com.alphaxine.alphavyne.platform.records.api.ReadAccessSink;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-access log (PLATFORM-043, HCM-025): who viewed which sensitive record. Off until privacy.readlog.enabled. A kind is sensitive when it is named in privacy.readlog.kinds
 * (module.KIND|CLASS), or, with privacy.readlog.from_inventory on, when the personal-data inventory tags a field of it as IDENTITY, FINANCIAL or SENSITIVE. A repeated read of the same
 * record by the same person inside privacy.readlog.dedupe_minutes is one row (volume). The log holds no field values. Retention: privacy.readlog.retention_days (placeholder, A-2001).
 */
@Service
public class ReadLogService implements ReadAccessSink, ReadAccessLog, com.alphaxine.alphavyne.platform.privacy.api.ReadAccessReader {
    public static final String READLOG = "READLOG", ENABLED = "privacy.readlog.enabled", KINDS = "privacy.readlog.kinds", FROM_INVENTORY = "privacy.readlog.from_inventory", DEDUPE = "privacy.readlog.dedupe_minutes",
            DAYS = "privacy.readlog.retention_days", LISTS = "privacy.readlog.log_lists", HEAVY = "privacy.readlog.heavy_reader_threshold";
    private static final java.util.Set<String> INVENTORY_CLASSES = java.util.Set.of("IDENTITY", "FINANCIAL", "SENSITIVE");
    private final RecordStores stores;
    private final ConfigApi config;
    private final AuditLog audit;
    private final Clock clock;

    public ReadLogService(RecordStores stores, ConfigApi config, AuditLog audit, Clock clock) { this.stores = stores; this.config = config; this.audit = audit; this.clock = clock; }

    private RecordStore store() { return stores.of(PrivacyTypes.MODULE); }

    public boolean enabled() { return config.bool(ENABLED, "*"); }

    /** The class of data a read of this kind exposes, or null when the kind is not watched. */
    String classOf(String module, String kind) {
        String key = module + "." + kind;
        for (String line : config.stringList(KINDS, "*")) {
            String[] p = line.split("\\|", 2);
            if (p[0].trim().equalsIgnoreCase(key) || p[0].trim().equals("*")) return p.length > 1 && !p[1].isBlank() ? p[1].trim().toUpperCase(Locale.ROOT) : "SENSITIVE";
        }
        if (config.bool(FROM_INVENTORY, "*")) {
            for (Doc d : store().list(RecordStore.Query.of("ref." + PrivacyTypes.PII_FIELD).status("ACTIVE").limit(5000))) {
                if (module.equals(Data.str(d.data(), "module")) && kind.equals(Data.str(d.data(), "docKind")) && INVENTORY_CLASSES.contains(Data.str(d.data(), "dataClass"))) return Data.str(d.data(), "dataClass");
            }
        }
        return null;
    }

    @Override
    public void read(String module, String kind, String number, String companyCode, int rows, Principal by) {
        try {
            if (!enabled() || by == null) return;
            if (number == null && !config.bool(LISTS, "*")) return;
            String cls = classOf(module, kind);
            if (cls == null) return;
            write(module, kind, number, cls, number == null ? "list" : "read", rows, by.username());
        } catch (RuntimeException e) { /* a log must not change what a read does */ }
    }

    @Override
    public void record(String module, String kind, String number, String dataClass, String via, Principal by) {
        try {
            if (!enabled() || by == null) return;
            write(module, kind, number, dataClass == null || dataClass.isBlank() ? "SENSITIVE" : dataClass.toUpperCase(Locale.ROOT), via == null ? "explicit" : via, 1, by.username());
        } catch (RuntimeException e) { /* never throws */ }
    }

    private void write(String module, String kind, String number, String cls, String via, int rows, String actor) {
        Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        String object = module + "." + kind + "/" + (number == null ? "*" : number);
        String key = actor + "|" + object + "|" + via;
        long window = config.number(DEDUPE, "*");
        if (window > 0) {
            for (Doc d : store().list(RecordStore.Query.of(READLOG).data("key", key).limit(20))) {
                if (d.createdAt().isAfter(at.minus(window, ChronoUnit.MINUTES))) return;
            }
        }
        store().insert(new Doc(0, READLOG, UUID.randomUUID().toString(), null, "LOGGED", null, null, null, 0,
                Data.mapOf("key", key, "actor", actor, "module", module, "kind", kind, "object", object, "number", number == null ? "" : number, "dataClass", cls, "via", via, "rows", (long) rows), actor, at, actor, at, 0));
    }

    public record Entry(String id, String at, String actor, String object, String dataClass, String via, long rows, String status, String reviewedBy) {}

    @Transactional(readOnly = true)
    public List<Entry> entries(String actor, String object, String status, int limit) {
        RecordStore.Query q = RecordStore.Query.of(READLOG).limit(Math.max(1, Math.min(limit, 2000)));
        if (actor != null && !actor.isBlank()) q = q.data("actor", actor.trim().toLowerCase(Locale.ROOT));
        if (status != null && !status.isBlank()) q = q.status(status);
        List<Entry> out = new ArrayList<>();
        for (Doc d : store().list(q)) {
            if (object != null && !object.isBlank() && !Data.str(d.data(), "object").toLowerCase(Locale.ROOT).contains(object.toLowerCase(Locale.ROOT))) continue;
            out.add(new Entry(d.number(), d.createdAt().toString(), Data.str(d.data(), "actor"), Data.str(d.data(), "object"), Data.str(d.data(), "dataClass"), Data.str(d.data(), "via"), Data.lng(d.data(), "rows"), d.status(), Data.str(d.data(), "reviewedBy")));
        }
        out.sort(Comparator.comparing(Entry::at).reversed());
        return out;
    }

    @Override @Transactional(readOnly = true)
    public List<Map<String, Object>> entries(String objectPrefix, String actor, int limit) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Entry e : entries(actor, null, null, 2000)) {
            if (objectPrefix != null && !objectPrefix.isBlank() && !e.object().startsWith(objectPrefix)) continue;
            out.add(Data.mapOf("id", e.id(), "at", e.at(), "actor", e.actor(), "object", e.object(), "dataClass", e.dataClass(), "via", e.via(), "rows", e.rows(), "status", e.status()));
            if (out.size() >= limit) break;
        }
        return out;
    }

    public record Reader(String actor, long reads, long records, boolean heavy) {}

    /** Reads per person over the last {@code days} days; heavy = at or above privacy.readlog.heavy_reader_threshold (0 = never flag). The reviewer looks at the heavy readers first. */
    @Transactional(readOnly = true)
    public List<Reader> summary(int days) {
        Instant from = Instant.now(clock).minus(Math.max(1, days), ChronoUnit.DAYS);
        Map<String, long[]> counts = new HashMap<>();
        Map<String, java.util.Set<String>> recs = new HashMap<>();
        for (Doc d : store().list(RecordStore.Query.of(READLOG).limit(5000))) {
            if (d.createdAt().isBefore(from)) continue;
            String a = Data.str(d.data(), "actor");
            counts.computeIfAbsent(a, k -> new long[1])[0]++;
            recs.computeIfAbsent(a, k -> new java.util.HashSet<>()).add(Data.str(d.data(), "object"));
        }
        long heavy = config.number(HEAVY, "*");
        List<Reader> out = new ArrayList<>();
        counts.forEach((a, c) -> out.add(new Reader(a, c[0], recs.get(a).size(), heavy > 0 && c[0] >= heavy)));
        out.sort(Comparator.comparingLong(Reader::reads).reversed());
        return out;
    }

    /** The reviewer confirms that the reads of one entry were legitimate. A person may not review their own reads. */
    @Transactional
    public void review(String id, boolean ok, String note, Principal by) {
        Doc d = store().findForUpdate(READLOG, id).orElseThrow(() -> new PlatformException.NotFound("No such entry."));
        if (Data.str(d.data(), "actor").equals(by.username())) throw new PlatformException.Forbidden("You cannot review your own reads.");
        Doc u = d.put("reviewedBy", by.username()).put("reviewNote", note == null ? "" : note).withStatus(ok ? "REVIEWED" : "QUESTIONED");
        store().update(u);
        audit.record(AuditEvent.of(by.username(), "privacy", ok ? "READLOG_REVIEWED" : "READLOG_QUESTIONED", "readlog", id));
    }

    @Component public static class Retention extends KindRetention {
        public Retention(RecordStores s) { super(s, PrivacyTypes.MODULE, READLOG, null); }
        @Override public String code() { return "PRIVACY_READLOG"; }
        @Override public String description() { return "Read-access log (who viewed which sensitive record)"; }
        @Override public String configKey() { return DAYS; }
    }

    @Component public static class Keys implements ConfigKeyProvider {
        @Override public List<ConfigKeySpec> keys() {
            return List.of(new ConfigKeySpec(ENABLED, ValueType.BOOLEAN, "Read-access log: record who viewed a sensitive record (document, list or an explicit reveal). Off: nothing is recorded and reads behave as before (A-2001)", false),
                    new ConfigKeySpec(KINDS, ValueType.STRING_LIST, "Kinds whose reads are logged, one line each: module.KIND|CLASS, for example hcm.EMPLOYEE|PERSONAL. Nothing ships", List.of()),
                    new ConfigKeySpec(FROM_INVENTORY, ValueType.BOOLEAN, "Also log reads of every kind that has a field tagged IDENTITY, FINANCIAL or SENSITIVE in the personal-data inventory", false),
                    new ConfigKeySpec(DEDUPE, ValueType.NUMBER, "One row for repeated reads of the same record by the same person inside this many minutes (0 = every read is a row)", 60L),
                    new ConfigKeySpec(LISTS, ValueType.BOOLEAN, "Log a list of a watched kind as one row per request with the number of records returned", true),
                    new ConfigKeySpec(DAYS, ValueType.NUMBER, "Retention of the read-access log in days (0 = keep for ever). Placeholder, to be set by the data protection owner (A-2001); only the retention run deletes", 365L),
                    new ConfigKeySpec(HEAVY, ValueType.NUMBER, "A person with at least this many logged reads in the review period is flagged for the reviewer (0 = never flag)", 200L));
        }
    }
}
