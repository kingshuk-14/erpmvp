package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Shared plumbing of the sourcing services: record store, numbering, clock, audit, configuration and the system-written documents (alerts, snapshots). */
@Component
public class SrcCore {
    private final RecordStores stores;
    private final NumberingApi numbering;
    private final ConfigApi config;
    private final AuditLog audit;
    private final DocumentLinks links;
    private final MasterDataDirectory master;
    private final Clock clock;

    public SrcCore(RecordStores stores, NumberingApi numbering, ConfigApi config, AuditLog audit, DocumentLinks links, MasterDataDirectory master, Clock clock) {
        this.stores = stores;
        this.numbering = numbering;
        this.config = config;
        this.audit = audit;
        this.links = links;
        this.master = master;
        this.clock = clock;
    }

    public String next(String rangeKey) { return numbering.next(rangeKey, "*", 0); }

    public RecordStore store() { return stores.of("src"); }

    public ConfigApi config() { return config; }

    public DocumentLinks links() { return links; }

    public MasterDataDirectory master() { return master; }

    public Clock clock() { return clock; }

    public LocalDate today() { return LocalDate.now(clock); }

    public Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.MICROS); }

    public static LocalDate date(String s) {
        try { return LocalDate.parse(s); } catch (DateTimeParseException | NullPointerException e) { throw new PlatformException.Invalid("Dates look like 2026-11-30."); }
    }

    public List<Doc> all(String kind) { return store().list(RecordStore.Query.of(kind).limit(100000)); }

    public List<Doc> all(String kind, String status) { return store().list(RecordStore.Query.of(kind).status(status).limit(100000)); }

    public List<Doc> byField(String kind, String key, String value) { return store().list(RecordStore.Query.of(kind).data(key, value).limit(100000)); }

    public Optional<Doc> ref(String refKind, String code) { return code == null ? Optional.empty() : store().find("ref." + refKind, code).filter(r -> "ACTIVE".equals(r.status())); }

    public List<Doc> refs(String refKind) { return store().list(RecordStore.Query.of("ref." + refKind).status("ACTIVE").limit(5000)); }

    public Optional<Doc> profile(String vendor) { return byField(SrcDocTypes.SUPPROFILE, "vendor", vendor).stream().findFirst(); }

    /** A document written by the system itself (hooks, flows, portal): numbered from the type's range, audited, never passes through the engine. */
    public Doc insert(String kind, String status, String company, String partner, String currency, long amount, Map<String, Object> data, String actor) {
        Instant at = now();
        Doc d = store().insert(new Doc(0, kind, numbering.next("SRC_" + kind, "*", 0), company, status, partner, null, currency, amount, data, actor, at, actor, at, 0));
        audit.record(AuditEvent.of(actor, "src", kind + "_CREATED", "SRC_" + kind, d.number()));
        return d;
    }

    public Doc insert(String kind, String status, Map<String, Object> data, String actor) { return insert(kind, status, null, null, null, 0, data, actor); }

    public Doc save(Doc d, String actor) {
        Doc u = new Doc(d.id(), d.kind(), d.number(), d.companyCode(), d.status(), d.partnerId(), d.docDate(), d.currency(), d.amount(), d.data(), d.createdBy(), d.createdAt(), actor, now(), d.version());
        if (!store().update(u)) throw new PlatformException.Conflict(d.kind() + " " + d.number() + " was changed by someone else; reload and retry.");
        audit.record(AuditEvent.of(actor, "src", d.kind() + "_UPDATED", "SRC_" + d.kind(), d.number()));
        return store().find(d.kind(), d.number()).orElseThrow();
    }

    public void audit(String actor, String action, String kind, String number, String detail) { audit.record(AuditEvent.of(actor, "src", action, "SRC_" + kind, number).withDetail(detail)); }

    /** An alert for the buyers; the same type + reference + message is raised once (re-running a sweep does not repeat it). */
    public Optional<Doc> alert(String type, String vendor, String reference, String message, String actor) {
        for (Doc a : byField(SrcDocTypes.SRCALERT, "reference", reference == null ? "" : reference)) {
            if (type.equals(Data.str(a.data(), "type")) && message.equals(Data.str(a.data(), "message"))) return Optional.empty();
        }
        Map<String, Object> data = Data.mapOf("type", type, "reference", reference == null ? "" : reference, "message", message);
        if (vendor != null) data.put("vendor", vendor);
        return Optional.of(insert(SrcDocTypes.SRCALERT, "OPEN", null, vendor, null, 0, data, actor));
    }

    public static String s(Map<String, Object> m, String k) { return Data.str(m, k); }

    public static long bp(long num, long den) { return den <= 0 ? 0 : (num * 10_000 + den / 2) / den; }

    public static List<String> csv(String v) {
        List<String> out = new ArrayList<>();
        if (v != null) for (String p : v.split(",")) if (!p.isBlank()) out.add(p.trim());
        return out;
    }

    /** The first N characters, so a long user text cannot flood an alert or an audit line. */
    public static String cut(String v, int n) { return v == null ? "" : v.length() <= n ? v : v.substring(0, n) + "..."; }
}
