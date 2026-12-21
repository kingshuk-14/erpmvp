package com.alphaxine.alphavyne.platform.records.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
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
public class ReferenceService implements ReferenceApi {
    static final Pattern CODE = Pattern.compile("[A-Z0-9][A-Z0-9_\\-]{0,19}");
    private final List<DocTypeProvider> providers;
    private final RecordStores stores;
    private final DocEngineImpl engine;
    private final AuditLog audit;
    private final Clock clock;
    private final List<RefValidator> validators;

    public ReferenceService(List<DocTypeProvider> providers, RecordStores stores, DocEngineImpl engine, AuditLog audit, Clock clock) { this(providers, stores, engine, audit, clock, List.of()); }

    @org.springframework.beans.factory.annotation.Autowired
    public ReferenceService(List<DocTypeProvider> providers, RecordStores stores, DocEngineImpl engine, AuditLog audit, Clock clock, List<RefValidator> validators) {
        this.validators = validators == null ? List.of() : validators;
        this.providers = providers;
        this.stores = stores;
        this.engine = engine;
        this.audit = audit;
        this.clock = clock;
    }

    @Override
    public java.util.Optional<Doc> find(String module, String kind, String code) { return store(kind(module, kind)).find(kind(module, kind).storeKind(), code); }

    private List<String> runValidators(RefKind k, String code, Map<String, Object> data, Map<String, Object> previous, boolean creating, boolean active, Principal by, String source) {
        List<String> out = new ArrayList<>();
        for (RefValidator v : validators) if (v.module().equals(k.module()) && v.kind().equals(k.kind())) out.addAll(v.validate(new RefValidator.Ctx(code, data, previous, creating, active, by, source)));
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> check(String module, String kind, String code, Map<String, Object> fields, boolean creating, Principal by, String source) {
        RefKind k = kind(module, kind);
        List<String> errors = new ArrayList<>();
        String c = code == null ? "" : code.trim().toUpperCase(java.util.Locale.ROOT);
        if (!CODE.matcher(c).matches()) errors.add("Code must be 1-20 characters: A-Z, 0-9, _ and -.");
        Map<String, Object> data = engine.cleanFields(module, k.fields(), fields, errors);
        if (errors.isEmpty()) errors.addAll(runValidators(k, c, data, creating ? null : find(module, kind, c).map(Doc::data).orElse(null), creating, true, by, source));
        return errors;
    }

    @Override
    @Transactional
    public Doc create(String module, String kind, String code, Map<String, Object> fields, boolean active, Principal by, String source) { return create(module, kind, new Change(code, active, fields), by, source); }

    @Override
    @Transactional
    public Doc update(String module, String kind, String code, Map<String, Object> fields, Boolean active, Principal by, String source) { return update(module, kind, code, new Change(code, active, fields), by, source); }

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
    public Doc create(String module, String kind, Change c, Principal by) { return create(module, kind, c, by, null); }

    @Transactional
    public Doc create(String module, String kind, Change c, Principal by, String source) {
        RefKind k = kind(module, kind);
        need(by, k);
        List<String> errors = new ArrayList<>();
        String code = c.code() == null ? "" : c.code().trim().toUpperCase(java.util.Locale.ROOT);
        if (!CODE.matcher(code).matches()) errors.add("Code must be 1-20 characters: A-Z, 0-9, _ and -.");
        Map<String, Object> data = engine.cleanFields(module, k.fields(), c.fields(), errors);
        if (errors.isEmpty()) errors.addAll(runValidators(k, code, data, null, true, c.active() == null || c.active(), by, source));
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        Doc d = store(k).insert(new Doc(0, k.storeKind(), code, null, c.active() == null || c.active() ? "ACTIVE" : "INACTIVE", null, null, null, 0, data,
                by.username(), at, by.username(), at, 0));
        audit.record(AuditEvent.of(by.username(), module, "REFERENCE_CREATED", k.storeKind(), code).withAfter(snap(d)).withDetail(source));
        return d;
    }

    @Transactional
    public Doc update(String module, String kind, String code, Change c, Principal by) { return update(module, kind, code, c, by, null); }

    @Transactional
    public Doc update(String module, String kind, String code, Change c, Principal by, String source) {
        RefKind k = kind(module, kind);
        need(by, k);
        Doc cur = store(k).findForUpdate(k.storeKind(), code).orElseThrow(() -> new PlatformException.NotFound(k.label() + " " + code + " not found."));
        List<String> errors = new ArrayList<>();
        Map<String, Object> data = c.fields() == null ? cur.data() : engine.cleanFields(module, k.fields(), c.fields(), errors);
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        String status = c.active() == null ? cur.status() : c.active() ? "ACTIVE" : "INACTIVE";
        if (errors.isEmpty()) errors.addAll(runValidators(k, cur.number(), data, cur.data(), false, "ACTIVE".equals(status), by, source));
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Doc n = new Doc(cur.id(), cur.kind(), cur.number(), null, status, null, null, null, 0, data, cur.createdBy(), cur.createdAt(), by.username(),
                Instant.now(clock).truncatedTo(ChronoUnit.MICROS), cur.version());
        if (!store(k).update(n)) throw new PlatformException.Conflict("Changed by someone else; reload and retry.");
        Doc saved = store(k).find(k.storeKind(), code).orElseThrow();
        audit.record(AuditEvent.of(by.username(), module, "REFERENCE_UPDATED", k.storeKind(), code).withBefore(snap(cur)).withAfter(snap(saved)).withDetail(source));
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
