package com.alphaxine.alphavyne.platform.records.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Admin Console reference data: the configuration records each module declares through its {@link RefKind}s. */
@Service
public class ReferenceService {
    static final Pattern CODE = Pattern.compile("[A-Z0-9][A-Z0-9_\\-]{0,19}");
    private final List<DocTypeProvider> providers;
    private final RecordStores stores;
    private final DocEngineImpl engine;
    private final AuditLog audit;
    private final Clock clock;

    public ReferenceService(List<DocTypeProvider> providers, RecordStores stores, DocEngineImpl engine, AuditLog audit, Clock clock) {
        this.providers = providers;
        this.stores = stores;
        this.engine = engine;
        this.audit = audit;
        this.clock = clock;
    }

    public List<RefKind> kinds() {
        List<RefKind> out = new ArrayList<>();
        for (DocTypeProvider p : providers) out.addAll(p.refKinds());
        return out;
    }

    public RefKind kind(String module, String kind) {
        return kinds().stream().filter(k -> k.module().equals(module) && k.kind().equals(kind)).findFirst()
                .orElseThrow(() -> new PlatformException.NotFound("Unknown configuration kind " + module + "." + kind + "."));
    }

    private RecordStore store(RefKind k) { return stores.of(k.module()); }

    @Transactional(readOnly = true)
    public List<Doc> list(String module, String kind, Principal by) {
        RefKind k = kind(module, kind);
        if (!by.has(k.readPermission())) throw new PlatformException.Forbidden("Your roles do not include " + k.readPermission() + ".");
        return store(k).list(RecordStore.Query.of(k.storeKind()).limit(1000)).stream().sorted(java.util.Comparator.comparing(Doc::number)).toList();
    }

    /** Active codes and names of a configuration kind for pick lists in document forms: any signed-in user (code and name only, no other fields). */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> lookup(String module, String kind) {
        RefKind k = kind(module, kind);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc d : store(k).list(RecordStore.Query.of(k.storeKind()).status("ACTIVE").limit(1000)).stream().sorted(java.util.Comparator.comparing(Doc::number)).toList()) {
            out.add(Map.of("code", d.number(), "name", String.valueOf(d.data().getOrDefault("name", d.number()))));
        }
        return out;
    }

    public record Change(String code, Boolean active, Map<String, Object> fields) {}

    @Transactional
    public Doc create(String module, String kind, Change c, Principal by) {
        RefKind k = kind(module, kind);
        need(by, k);
        List<String> errors = new ArrayList<>();
        String code = c.code() == null ? "" : c.code().trim().toUpperCase(java.util.Locale.ROOT);
        if (!CODE.matcher(code).matches()) errors.add("Code must be 1-20 characters: A-Z, 0-9, _ and -.");
        Map<String, Object> data = engine.cleanFields(module, k.fields(), c.fields(), errors);
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        Doc d = store(k).insert(new Doc(0, k.storeKind(), code, null, c.active() == null || c.active() ? "ACTIVE" : "INACTIVE", null, null, null, 0, data,
                by.username(), at, by.username(), at, 0));
        audit.record(AuditEvent.of(by.username(), module, "REFERENCE_CREATED", k.storeKind(), code).withAfter(snap(d)));
        return d;
    }

    @Transactional
    public Doc update(String module, String kind, String code, Change c, Principal by) {
        RefKind k = kind(module, kind);
        need(by, k);
        Doc cur = store(k).findForUpdate(k.storeKind(), code).orElseThrow(() -> new PlatformException.NotFound(k.label() + " " + code + " not found."));
        List<String> errors = new ArrayList<>();
        Map<String, Object> data = c.fields() == null ? cur.data() : engine.cleanFields(module, k.fields(), c.fields(), errors);
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        String status = c.active() == null ? cur.status() : c.active() ? "ACTIVE" : "INACTIVE";
        Doc n = new Doc(cur.id(), cur.kind(), cur.number(), null, status, null, null, null, 0, data, cur.createdBy(), cur.createdAt(), by.username(),
                Instant.now(clock).truncatedTo(ChronoUnit.MICROS), cur.version());
        if (!store(k).update(n)) throw new PlatformException.Conflict("Changed by someone else; reload and retry.");
        Doc saved = store(k).find(k.storeKind(), code).orElseThrow();
        audit.record(AuditEvent.of(by.username(), module, "REFERENCE_UPDATED", k.storeKind(), code).withBefore(snap(cur)).withAfter(snap(saved)));
        return saved;
    }

    private static void need(Principal by, RefKind k) {
        if (!by.has(k.updatePermission())) throw new PlatformException.Forbidden("Your roles do not include " + k.updatePermission() + ".");
    }

    private static Map<String, Object> snap(Doc d) {
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("status", d.status());
        return m;
    }
}
