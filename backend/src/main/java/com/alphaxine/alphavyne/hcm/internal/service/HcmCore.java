package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.hcm.api.HrOutboundAdapter;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Shared plumbing of the HCM services: record store, numbering, clock, audit, employee look-ups and the reporting tree. */
@Component
public class HcmCore {
    public static final String ALL_PERMISSION = "hcm.scope.all";
    private final RecordStores stores;
    private final NumberingApi numbering;
    private final ConfigApi config;
    private final AuditLog audit;
    private final Clock clock;
    private final List<HrOutboundAdapter> adapters;

    public HcmCore(RecordStores stores, NumberingApi numbering, ConfigApi config, AuditLog audit, Clock clock, List<HrOutboundAdapter> adapters) {
        this.adapters = adapters;
        this.stores = stores;
        this.numbering = numbering;
        this.config = config;
        this.audit = audit;
        this.clock = clock;
    }

    public RecordStore store() { return stores.of("hcm"); }

    /** Records a hand-off to an external service (OUTBOUND document) and offers it to the first adapter that serves the channel. Never throws: a failing adapter leaves the request FAILED with its message. */
    public Doc dispatch(String channel, String subject, String body, String target, String relatedKind, String relatedNumber, String actor) {
        Map<String, Object> data = Data.mapOf("channel", channel, "subject", subject, "body", body == null ? "" : body, "target", target == null ? "" : target, "relatedKind", relatedKind == null ? "" : relatedKind, "relatedNumber", relatedNumber == null ? "" : relatedNumber);
        Doc out = insert(HcmDocTypes.OUTBOUND, "RECORDED", null, data, actor);
        return save(attempt(out), actor);
    }

    /** Offers an OUTBOUND document to the adapters and returns it with the outcome (delivery NOT_TRANSMITTED, SENT or FAILED, and the adapter's message) filled in; the caller stores it. */
    public Doc attempt(Doc out) {
        Map<String, Object> f = out.data();
        String status = "NOT_TRANSMITTED", result = "No adapter serves channel " + Data.str(f, "channel") + ".";
        HrOutboundAdapter a = adapters.stream().filter(x -> x.supports(Data.str(f, "channel"))).findFirst().orElse(null);
        if (a != null) {
            try {
                HrOutboundAdapter.Result r = a.deliver(new HrOutboundAdapter.Message(Data.str(f, "channel"), Data.str(f, "subject"), Data.str(f, "body"), Data.str(f, "target"), Data.str(f, "relatedKind"), Data.str(f, "relatedNumber")));
                status = r.transmitted() ? "SENT" : "NOT_TRANSMITTED";
                result = (r.detail() == null ? "" : r.detail()) + (r.reference() == null ? "" : " [reference " + r.reference() + "]");
            } catch (RuntimeException e) { status = "FAILED"; result = String.valueOf(e.getMessage()); }
        }
        return out.put("delivery", status).put("result", result);
    }

    public Clock clock() { return clock; }

    public ConfigApi config() { return config; }

    public LocalDate today() { return LocalDate.now(clock); }

    public Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.MICROS); }

    public static LocalDate date(String s) {
        try { return LocalDate.parse(s); } catch (DateTimeParseException | NullPointerException e) { throw new PlatformException.Invalid("Dates look like 2026-11-30."); }
    }

    public Doc employee(String number) { return store().find(HcmDocTypes.EMPLOYEE, number).orElseThrow(() -> new PlatformException.Invalid("Employee " + number + " does not exist.")); }

    public Doc activeEmployee(String number) {
        Doc e = employee(number);
        if (!"ACTIVE".equals(e.status())) throw new PlatformException.Invalid("Employee " + number + " has left the company.");
        return e;
    }

    public Optional<Doc> employeeOf(String login) {
        if (login == null) return Optional.empty();
        return store().list(RecordStore.Query.of(HcmDocTypes.EMPLOYEE).data("userName", login).limit(5)).stream().filter(e -> "ACTIVE".equals(e.status())).findFirst();
    }

    public Optional<Doc> employeeOf(Principal by) { return employeeOf(by.username()); }

    public boolean isAll(Principal by) { return by.has(ALL_PERMISSION); }

    public List<Doc> all(String kind) { return store().list(RecordStore.Query.of(kind).limit(50000)); }

    public List<Doc> all(String kind, String status) { return store().list(RecordStore.Query.of(kind).status(status).limit(50000)); }

    public List<Doc> byField(String kind, String key, String value) { return store().list(RecordStore.Query.of(kind).data(key, value).limit(50000)); }

    public Optional<Doc> ref(String refKind, String code) { return store().find("ref." + refKind, code).filter(r -> "ACTIVE".equals(r.status())); }

    public List<Doc> refs(String refKind) { return store().list(RecordStore.Query.of("ref." + refKind).status("ACTIVE").limit(2000)); }

    /** A document written by the system itself (hooks, flows): numbered from the type's range, audited, never passes through the engine. */
    public Doc insert(String kind, String status, String company, Map<String, Object> data, String actor) { return insert(kind, status, company, null, 0, data, actor); }

    public Doc insert(String kind, String status, String company, String currency, long amount, Map<String, Object> data, String actor) {
        Instant at = now();
        Doc d = store().insert(new Doc(0, kind, numbering.next("HCM_" + kind, "*", 0), company, status, null, null, currency, amount, data, actor, at, actor, at, 0));
        audit.record(AuditEvent.of(actor, "hcm", kind + "_CREATED", "HCM_" + kind, d.number()));
        return d;
    }

    public Doc save(Doc d, String actor) {
        Doc u = new Doc(d.id(), d.kind(), d.number(), d.companyCode(), d.status(), d.partnerId(), d.docDate(), d.currency(), d.amount(), d.data(), d.createdBy(), d.createdAt(), actor, now(), d.version());
        if (!store().update(u)) throw new PlatformException.Conflict(d.kind() + " " + d.number() + " was changed by someone else; reload and retry.");
        audit.record(AuditEvent.of(actor, "hcm", d.kind() + "_UPDATED", "HCM_" + d.kind(), d.number()));
        return store().find(d.kind(), d.number()).orElseThrow();
    }

    public void audit(String actor, String action, String kind, String number, String detail) { audit.record(AuditEvent.of(actor, "hcm", action, "HCM_" + kind, number).withDetail(detail)); }

    /** Comma-separated values, trimmed, blanks dropped (empty for null). */
    public static List<String> csv(String v) {
        List<String> out = new ArrayList<>();
        if (v != null) for (String x : v.split(",")) if (!x.isBlank()) out.add(x.trim());
        return out;
    }

    /** The person plus everyone below them in the reporting line (active employees). */
    public Set<String> teamOf(String employeeNumber) {
        Set<String> out = new HashSet<>();
        List<Doc> active = all(HcmDocTypes.EMPLOYEE, "ACTIVE");
        Map<String, List<String>> kids = new LinkedHashMap<>();
        for (Doc e : active) { String m = Data.str(e.data(), "manager"); if (m != null) kids.computeIfAbsent(m, k -> new ArrayList<>()).add(e.number()); }
        List<String> queue = new ArrayList<>(List.of(employeeNumber));
        while (!queue.isEmpty()) {
            String c = queue.remove(queue.size() - 1);
            for (String k : kids.getOrDefault(c, List.of())) if (out.add(k)) queue.add(k);
        }
        return out;
    }

    public long incumbents(String positionCode, String exceptEmployee) {
        return store().list(RecordStore.Query.of(HcmDocTypes.EMPLOYEE).status("ACTIVE").data("positionCode", positionCode).limit(50000)).stream().filter(e -> !e.number().equals(exceptEmployee)).count();
    }

    public static String s(Map<String, Object> m, String k) { return Data.str(m, k); }

    public static String nz(String v) { return v == null ? "" : v; }

    /** Percent with one decimal from a numerator and denominator, or "n/a". */
    public static String pct(long num, long den) {
        if (den == 0) return "n/a";
        return java.math.BigDecimal.valueOf(num * 100).divide(java.math.BigDecimal.valueOf(den), 1, java.math.RoundingMode.HALF_UP).toPlainString();
    }
}
