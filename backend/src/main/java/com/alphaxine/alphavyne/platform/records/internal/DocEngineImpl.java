package com.alphaxine.alphavyne.platform.records.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.events.api.EventPublisher;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.workflow.api.ApprovalApi;
import com.alphaxine.alphavyne.platform.workflow.api.ApprovalListener;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The generic document engine (see {@link DocEngine}). Also receives approval decisions and carries the action out. */
@Service
public class DocEngineImpl implements DocEngine, ApprovalListener {
    public static final String IN_APPROVAL = "IN_APPROVAL";
    static final String LINES = "lines";
    static final String CUSTOM = "custom";

    private final List<DocTypeProvider> providers;
    private final List<DocHook> hooks;
    private final RecordStores stores;
    private final NumberingApi numbering;
    private final DocumentLinks links;
    private final AuditLog audit;
    private final ApprovalApi approvals;
    private final EventPublisher events;
    private final MasterDataDirectory master;
    private final OrgDirectory org;
    private final Clock clock;
    private final List<com.alphaxine.alphavyne.platform.records.api.CustomFieldPolicy> customPolicies;
    private List<com.alphaxine.alphavyne.platform.records.api.RecordRules> rules = List.of();

    /** Cross-cutting configured rules (masking, own rows, formats, external numbers, module activation, duplicates); none in a plain unit test. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setRules(List<com.alphaxine.alphavyne.platform.records.api.RecordRules> r) { this.rules = r == null ? List.of() : r; }

    private List<com.alphaxine.alphavyne.platform.records.api.ReadAccessSink> readSinks = List.of();

    /** Read-access log (PLATFORM-043): told about every read; none in a plain unit test. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setReadSinks(List<com.alphaxine.alphavyne.platform.records.api.ReadAccessSink> s) { this.readSinks = s == null ? List.of() : s; }

    private void reads(DocType t, String number, String company, int rows, Principal by) {
        for (var s : readSinks) { try { s.read(t.module(), t.kind(), number, company, rows, by); } catch (RuntimeException e) { /* a log must not change what a read does */ } }
    }

    private java.util.Set<String> masked(DocType t, Principal by) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        for (var r : rules) out.addAll(r.maskedFields(t.module(), t.kind(), by));
        return out;
    }

    private java.util.Set<String> masked(DocType t, Doc d, Principal by) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        for (var r : rules) out.addAll(r.maskedFields(t.module(), t.kind(), d, by));
        return out;
    }

    /** A copy of the document with the fields the caller may not see replaced by ***; the stored document is untouched. */
    private Doc mask(DocType t, Doc d, Principal by) {
        if (d == null || rules.isEmpty()) return d;
        java.util.Set<String> m = masked(t, d, by);
        if (m.isEmpty()) return d;
        if (m.contains("amount")) d = d.withAmount(0);
        Map<String, Object> data = new LinkedHashMap<>(d.data());
        for (String f : m) if (data.get(f) != null) data.put(f, com.alphaxine.alphavyne.platform.records.api.RecordRules.MASK);
        if (data.get(LINES) instanceof List<?> ls) {
            List<Object> out = new ArrayList<>();
            for (Object o : ls) {
                if (o instanceof Map<?, ?> lm) { Map<String, Object> c = new LinkedHashMap<>(); lm.forEach((k, v) -> c.put(String.valueOf(k), m.contains(String.valueOf(k)) && v != null ? com.alphaxine.alphavyne.platform.records.api.RecordRules.MASK : v)); out.add(c); } else out.add(o);
            }
            data.put(LINES, out);
        }
        return d.withData(data);
    }

    private List<String> ruleErrors(DocType t, Map<String, Object> data, Doc existing, Principal by) {
        List<String> out = new ArrayList<>();
        for (var r : rules) out.addAll(r.validate(t.module(), t.kind(), data, existing, by));
        return out;
    }

    public DocEngineImpl(List<DocTypeProvider> providers, List<DocHook> hooks, RecordStores stores, NumberingApi numbering, DocumentLinks links,
                         AuditLog audit, ApprovalApi approvals, EventPublisher events, MasterDataDirectory master, OrgDirectory org, Clock clock) {
        this(providers, hooks, stores, numbering, links, audit, approvals, events, master, org, clock, List.of());
    }

    @org.springframework.beans.factory.annotation.Autowired
    public DocEngineImpl(List<DocTypeProvider> providers, List<DocHook> hooks, RecordStores stores, NumberingApi numbering, DocumentLinks links,
                         AuditLog audit, ApprovalApi approvals, EventPublisher events, MasterDataDirectory master, OrgDirectory org, Clock clock,
                         List<com.alphaxine.alphavyne.platform.records.api.CustomFieldPolicy> customPolicies) {
        this.customPolicies = customPolicies;
        this.providers = providers;
        this.hooks = hooks;
        this.stores = stores;
        this.numbering = numbering;
        this.links = links;
        this.audit = audit;
        this.approvals = approvals;
        this.events = events;
        this.master = master;
        this.org = org;
        this.clock = clock;
    }

    // ---- metadata --------------------------------------------------------------------------------------------------

    @Override
    public List<DocType> types(String module) {
        List<DocType> out = new ArrayList<>();
        for (DocTypeProvider p : providers) for (DocType t : p.docTypes()) if (module == null || t.module().equals(module)) out.add(t);
        return out;
    }

    @Override
    public DocType type(String module, String kind) {
        return types(module).stream().filter(t -> t.kind().equals(kind)).findFirst()
                .orElseThrow(() -> new PlatformException.NotFound("Unknown document type " + module + "." + kind + "."));
    }

    private Optional<DocHook> hook(DocType t) { return hooks.stream().filter(h -> h.module().equals(t.module()) && h.handles(t.kind())).findFirst(); }

    private RecordStore store(DocType t) { return stores.of(t.module()); }

    private Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.MICROS); }

    // ---- permissions and scope ---------------------------------------------------------------------------------------

    private static void need(Principal p, String permission) {
        if (p == null || !p.has(permission)) throw new PlatformException.Forbidden("Your roles do not include " + permission + ".");
    }

    /** Hooks that serve the kind may hide a document from the caller (row-level access, see {@link DocHook#visible}); a hidden document is reported as not found. */
    private boolean visibleTo(DocType t, Doc d, Principal p) {
        for (DocHook h : hooks) if (h.module().equals(t.module()) && h.handles(t.kind()) && !h.visible(d, p)) return false;
        for (var r : rules) if (!r.rowVisible(t.module(), t.kind(), d, p)) return false;
        return true;
    }

    private void hiddenCheck(DocType t, Doc d, Principal p) {
        if (!visibleTo(t, d, p)) throw new PlatformException.NotFound(t.label() + " " + d.number() + " not found.");
    }

    private void scope(DocType t, Doc d, Principal p) {
        if (d.companyCode() != null && !p.canAccess(Principal.SCOPE_COMPANY_CODE, d.companyCode())) {
            throw new PlatformException.Forbidden("You have no access to company code " + d.companyCode() + ".");
        }
        if (t.plantField() != null) {
            String plant = Data.str(d.data(), t.plantField());
            if (plant != null && !p.canAccess(Principal.SCOPE_PLANT, plant)) throw new PlatformException.Forbidden("You have no access to plant " + plant + ".");
        }
    }

    // ---- validation ---------------------------------------------------------------------------------------------------

    private Object coerce(DocType t, Field f, Object v, String where, List<String> errors) {
        String label = where + f.label();
        if (v == null || (v instanceof String s && s.isBlank())) {
            if (f.required()) errors.add(label + " is required.");
            return null;
        }
        try {
            switch (f.type()) {
                case TEXT, TEXTAREA -> {
                    String s = String.valueOf(v).trim();
                    if (s.length() > 2000) errors.add(label + " is too long (max 2000 characters).");
                    return s;
                }
                case NUMBER, MONEY -> {
                    BigDecimal d = Data.dec(v);
                    long l = d.longValueExact();
                    if (f.type() == DocType.Type.MONEY && l < 0) errors.add(label + " must not be negative.");
                    return l;
                }
                case QTY -> {
                    BigDecimal d = Data.dec(v);
                    if (d.signum() < 0) errors.add(label + " must not be negative.");
                    if (d.stripTrailingZeros().scale() > 3) errors.add(label + " may have at most 3 decimals.");
                    BigDecimal n = d.stripTrailingZeros();
                    return n.scale() <= 0 ? (Object) n.longValue() : n;
                }
                case DATE -> { return LocalDate.parse(String.valueOf(v).trim()).toString(); }
                case BOOL -> {
                    if (v instanceof Boolean b) return b;
                    errors.add(label + " must be true or false.");
                    return null;
                }
                case ENUM -> {
                    String s = String.valueOf(v).trim();
                    if (!f.options().contains(s)) errors.add(label + " must be one of " + f.options() + ".");
                    return s;
                }
                case PARTNER -> {
                    String s = String.valueOf(v).trim();
                    String role = f.name().equals(t.partnerField()) ? t.partnerRole() : null;
                    if (!master.businessPartnerExists(s)) errors.add(label + ": business partner " + s + " does not exist or is inactive.");
                    else if (role != null && !master.businessPartnerHasRole(s, role)) errors.add(label + ": business partner " + s + " does not have the role " + role + ".");
                    return s;
                }
                case MATERIAL -> {
                    String s = String.valueOf(v).trim();
                    if (!master.materialExists(s)) errors.add(label + ": material " + s + " does not exist or is inactive.");
                    return s;
                }
                case UOM -> {
                    String s = String.valueOf(v).trim();
                    if (!master.uomExists(s)) errors.add(label + ": unit of measure " + s + " does not exist.");
                    return s;
                }
                case CURRENCY -> {
                    String s = String.valueOf(v).trim();
                    if (!master.currencyExists(s)) errors.add(label + ": currency " + s + " does not exist.");
                    return s;
                }
                case COMPANY -> {
                    String s = String.valueOf(v).trim();
                    if (!org.companyCodeExists(s)) errors.add(label + ": company code " + s + " does not exist.");
                    return s;
                }
                case PLANT -> {
                    String s = String.valueOf(v).trim();
                    if (!org.plantExists(s)) errors.add(label + ": plant " + s + " does not exist.");
                    return s;
                }
                case DOC -> {
                    String s = String.valueOf(v).trim();
                    if (store(t).find(f.ref(), s).isEmpty()) errors.add(label + ": " + f.ref() + " " + s + " does not exist.");
                    return s;
                }
                case REF -> {
                    String s = String.valueOf(v).trim();
                    Optional<Doc> r = store(t).find("ref." + f.ref(), s);
                    if (r.isEmpty() || !"ACTIVE".equals(r.get().status())) errors.add(label + ": " + s + " is not an active " + f.ref() + " (see the Admin Console configuration).");
                    return s;
                }
                default -> { return v; }
            }
        } catch (ArithmeticException | IllegalArgumentException | DateTimeParseException e) {
            errors.add(label + " is not a valid " + f.type().name().toLowerCase() + ".");
            return null;
        }
    }

    /** Validates header + lines against the type and returns the clean data map (declared fields and lines only). */
    private Map<String, Object> clean(DocType t, Map<String, Object> header, List<Map<String, Object>> lines, List<String> errors) {
        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, Object> in = header == null ? Map.of() : header;
        var policies = customPolicies.stream().filter(cp -> cp.serves(t.module(), t.kind())).toList();
        for (String k : in.keySet()) if (t.fields().stream().noneMatch(f -> f.name().equals(k)) && !k.equals(LINES) && !(k.equals(CUSTOM) && !policies.isEmpty())) errors.add("Unknown field '" + k + "'.");
        if (!policies.isEmpty() && in.get(CUSTOM) != null) {
            if (in.get(CUSTOM) instanceof Map<?, ?> raw) {
                Map<String, Object> merged = new LinkedHashMap<>();
                for (var cp : policies) merged.putAll(cp.clean(t.module(), t.kind(), (Map<String, Object>) raw, errors));
                if (!merged.isEmpty()) out.put(CUSTOM, merged);
            } else errors.add("Custom fields must be an object of code and value.");
        } else if (!policies.isEmpty()) {
            Map<String, Object> merged = new LinkedHashMap<>();
            for (var cp : policies) merged.putAll(cp.clean(t.module(), t.kind(), Map.of(), errors));   // required custom fields must be given even when nothing was sent
            if (!merged.isEmpty()) out.put(CUSTOM, merged);
        }
        for (Field f : t.fields()) {
            Object c = coerce(t, f, in.get(f.name()), "", errors);
            if (c != null) out.put(f.name(), c);
        }
        if (!t.lineFields().isEmpty()) {
            List<Map<String, Object>> cl = new ArrayList<>();
            List<Map<String, Object>> src = lines == null ? List.of() : lines;
            if (src.isEmpty() && !t.linesOptional()) errors.add("At least one line is required.");
            int n = 0;
            for (Map<String, Object> line : src) {
                n++;
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("lineNo", (long) n);
                for (String k : line.keySet()) if (t.lineFields().stream().noneMatch(f -> f.name().equals(k)) && !k.equals("lineNo")) errors.add("Line " + n + ": unknown field '" + k + "'.");
                for (Field f : t.lineFields()) {
                    Object c = coerce(t, f, line.get(f.name()), "Line " + n + ": ", errors);
                    if (c != null) o.put(f.name(), c);
                }
                cl.add(o);
            }
            out.put(LINES, cl);
        }
        return out;
    }

    /** Validates a flat set of fields (reference data) with the same rules as document fields. */
    Map<String, Object> cleanFields(String module, List<Field> fields, Map<String, Object> in, List<String> errors) {
        DocType t = DocType.of(module, "REF", "reference data").build();
        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, Object> src = in == null ? Map.of() : in;
        for (String k : src.keySet()) if (fields.stream().noneMatch(f -> f.name().equals(k))) errors.add("Unknown field '" + k + "'.");
        for (Field f : fields) {
            Object c = coerce(t, f, src.get(f.name()), "", errors);
            if (c != null) out.put(f.name(), c);
        }
        return out;
    }

    private Doc build(DocType t, Doc base, Map<String, Object> data, Principal by, String number, boolean creating) {
        Instant at = now();
        String company = t.companyField() == null ? null : Data.str(data, t.companyField());
        String partner = t.partnerField() == null ? null : Data.str(data, t.partnerField());
        String dateStr = t.dateField() == null ? null : Data.str(data, t.dateField());
        LocalDate date = dateStr == null ? null : LocalDate.parse(dateStr);
        String currency = t.currencyField() == null ? null : Data.str(data, t.currencyField());
        long amount = 0;
        String af = t.amountField();
        if (af != null && af.startsWith("sum:")) {
            for (Map<String, Object> l : Data.lines(data)) amount += Data.lng(l, af.substring(4));
        } else if (af != null) {
            amount = Data.lng(data, af);
        }
        if (creating) return new Doc(0, t.kind(), number, company, t.initialStatus(), partner, date, currency, amount, data, by.username(), at, by.username(), at, 0);
        return new Doc(base.id(), t.kind(), base.number(), company, base.status(), partner, date, currency, amount, data, base.createdBy(), base.createdAt(), by.username(), at, base.version());
    }

    // ---- create / update -----------------------------------------------------------------------------------------------

    @Override
    @Transactional
    public Doc create(String module, String kind, Map<String, Object> header, List<Map<String, Object>> lines, Principal by) {
        DocType t = type(module, kind);
        need(by, t.createPermission());
        List<String> errors = new ArrayList<>();
        Map<String, Object> data = clean(t, header, lines, errors);
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Doc probe = build(t, null, data, by, "?", true);
        scope(t, probe, by);
        for (var r : rules) if (!r.moduleActive(t.module(), probe.companyCode())) throw new PlatformException.Conflict("The " + t.module().toUpperCase(java.util.Locale.ROOT) + " module is switched off for company code " + probe.companyCode() + ".");
        List<String> ruleProblems = ruleErrors(t, data, null, by);
        if (!ruleProblems.isEmpty()) throw new PlatformException.Invalid(ruleProblems);
        String external = null;
        for (var r : rules) if (external == null) external = r.externalNumber(t.module(), t.kind(), data);
        if (external != null && store(t).find(kind, external).isPresent()) throw new PlatformException.Conflict("The number " + external + " is already used.");
        String number = external != null ? external : numbering.next(t.numberKey(), "*", 0);
        Doc built = build(t, null, data, by, number, true);
        Doc d = hook(t).map(h -> h.beforeSave(built, by, true)).orElse(built);
        Doc saved = store(t).insert(d);
        audit(by, t, "CREATED", null, saved);
        publish(t, "created", saved);
        return mask(t, saved, by);
    }

    @Override
    public List<String> check(String module, String kind, Map<String, Object> header, List<Map<String, Object>> lines, Principal by) {
        DocType t = type(module, kind);
        List<String> errors = new ArrayList<>();
        if (by == null || !by.has(t.createPermission())) errors.add("Your roles do not include " + t.createPermission() + ".");
        Map<String, Object> data = clean(t, header, lines, errors);
        if (errors.isEmpty() && by != null) {
            try { scope(t, build(t, null, data, by, "?", true), by); }
            catch (PlatformException.Forbidden e) { errors.add(e.getMessage()); }
            errors.addAll(ruleErrors(t, data, null, by));
        }
        return errors;
    }

    @Override
    @Transactional
    public Doc update(String module, String kind, String number, Map<String, Object> header, List<Map<String, Object>> lines, Long version, Principal by) {
        DocType t = type(module, kind);
        need(by, t.createPermission());
        Doc cur = store(t).findForUpdate(kind, number).orElseThrow(() -> new PlatformException.NotFound(t.label() + " " + number + " not found."));
        scope(t, cur, by);
        hiddenCheck(t, cur, by);
        if (!t.editableStatuses().contains(cur.status())) throw new PlatformException.Conflict(t.label() + " " + number + " is " + cur.status() + " and can no longer be edited.");
        if (version != null && version != cur.version()) throw new PlatformException.Conflict("The document was changed by someone else; reload and retry.");
        List<String> errors = new ArrayList<>();
        Map<String, Object> data = clean(t, header, lines, errors);
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        // system-managed keys (set by hooks and workflow) survive an edit
        for (Map.Entry<String, Object> e : cur.data().entrySet()) {
            if (t.fields().stream().noneMatch(f -> f.name().equals(e.getKey())) && !e.getKey().equals(LINES)) data.put(e.getKey(), e.getValue());
        }
        for (String f : masked(t, by)) { if (cur.data().containsKey(f)) data.put(f, cur.data().get(f)); else data.remove(f); }   // a field the caller cannot see is never overwritten by what the screen sent back
        List<String> ruleProblems = ruleErrors(t, data, cur, by);
        if (!ruleProblems.isEmpty()) throw new PlatformException.Invalid(ruleProblems);
        Doc built = build(t, cur, data, by, number, false);
        scope(t, built, by);
        Doc d = hook(t).map(h -> h.beforeSave(built, by, false)).orElse(built);
        save(t, d);
        Doc saved = store(t).find(kind, number).orElseThrow();
        audit(by, t, "UPDATED", cur, saved);
        return mask(t, saved, by);
    }

    private void save(DocType t, Doc d) {
        if (!store(t).update(d)) throw new PlatformException.Conflict(t.label() + " " + d.number() + " was changed by someone else; reload and retry.");
    }

    // ---- transitions ------------------------------------------------------------------------------------------------------

    @Override
    @Transactional
    public Doc transition(String module, String kind, String number, String action, Map<String, Object> params, Principal by) {
        return mask(type(module, kind), doTransition(module, kind, number, action, params, by), by);
    }

    private Doc doTransition(String module, String kind, String number, String action, Map<String, Object> params, Principal by) {
        DocType t = type(module, kind);
        DocType.Transition tr = t.transition(action).orElseThrow(() -> new PlatformException.NotFound(t.label() + " has no action '" + action + "'."));
        need(by, tr.permission());
        Doc cur = store(t).findForUpdate(kind, number).orElseThrow(() -> new PlatformException.NotFound(t.label() + " " + number + " not found."));
        scope(t, cur, by);
        hiddenCheck(t, cur, by);
        if (!tr.from().contains(cur.status())) {
            throw new PlatformException.Conflict("Cannot " + tr.label().toLowerCase() + ": " + t.label() + " " + number + " is " + cur.status() + " (allowed from " + tr.from() + ").");
        }
        List<String> errors = new ArrayList<>();
        Map<String, Object> p = new LinkedHashMap<>();
        Map<String, Object> in = params == null ? Map.of() : params;
        for (String k : in.keySet()) if (tr.params().stream().noneMatch(f -> f.name().equals(k))) errors.add("Unknown parameter '" + k + "'.");
        for (Field f : tr.params()) {
            Object c = coerce(t, f, in.get(f.name()), "", errors);
            if (c != null) p.put(f.name(), c);
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);

        if (tr.approval() || hook(t).map(h -> h.routeThroughApproval(cur, action, by)).orElse(false)) {
            Map<String, Object> ctx = new LinkedHashMap<>();
            ctx.put("action", action);
            ctx.put("params", p);
            ctx.put("previousStatus", cur.status());
            Optional<ApprovalApi.Request> req = approvals.submit(t.key(), number, cur.companyCode(), cur.amount(), cur.currency(), by.username(),
                    tr.label() + " " + t.label() + " " + number, ctx);
            if (req.isPresent()) {
                Map<String, Object> ap = new LinkedHashMap<>();
                ap.put("requestId", req.get().id());
                ap.put("action", action);
                ap.put("previousStatus", cur.status());
                Doc waiting = cur.put("approval", ap).withStatus(IN_APPROVAL);
                waiting = new Doc(waiting.id(), waiting.kind(), waiting.number(), waiting.companyCode(), waiting.status(), waiting.partnerId(), waiting.docDate(),
                        waiting.currency(), waiting.amount(), waiting.data(), waiting.createdBy(), waiting.createdAt(), by.username(), now(), waiting.version());
                save(t, waiting);
                Doc saved = store(t).find(kind, number).orElseThrow();
                audit(by, t, "SUBMITTED_" + action.toUpperCase(java.util.Locale.ROOT), cur, saved);
                publish(t, "submitted", saved);
                return saved;
            }
        }
        return execute(t, tr, cur, p, by);
    }

    private Doc execute(DocType t, DocType.Transition tr, Doc cur, Map<String, Object> params, Principal by) {
        Doc base = cur.data().containsKey("approval") ? cur.withData(without(cur.data(), "approval")) : cur;
        Doc after = hook(t).map(h -> h.onTransition(base, tr.action(), params, by)).orElse(base);
        if (tr.to() != null) after = after.withStatus(tr.to());   // a null target keeps the status (owner reassign, ticket assign)
        after = new Doc(after.id(), after.kind(), after.number(), after.companyCode(), after.status(), after.partnerId(), after.docDate(), after.currency(),
                after.amount(), after.data(), after.createdBy(), after.createdAt(), by.username(), now(), cur.version());
        save(t, after);
        Doc saved = store(t).find(t.kind(), cur.number()).orElseThrow();
        audit(by, t, tr.action().toUpperCase(java.util.Locale.ROOT), cur, saved);
        publish(t, tr.action(), saved);
        return saved;
    }

    private static Map<String, Object> without(Map<String, Object> m, String key) {
        Map<String, Object> d = new LinkedHashMap<>(m);
        d.remove(key);
        return d;
    }

    // ---- approval decisions --------------------------------------------------------------------------------------------------

    @Override
    public boolean handles(String docType) {
        return types(null).stream().anyMatch(t -> t.key().equals(docType));
    }

    @Override
    @Transactional
    public void decided(ApprovalApi.Request r, boolean approved, String comment, Principal decidedBy) {
        String[] k = r.docType().split("\\.", 2);
        DocType t = type(k[0], k[1]);
        Doc cur = store(t).findForUpdate(t.kind(), r.docId()).orElseThrow(() -> new PlatformException.NotFound("Document " + r.docId() + " not found."));
        if (!IN_APPROVAL.equals(cur.status())) throw new PlatformException.Conflict("Document " + r.docId() + " is not waiting for approval.");
        @SuppressWarnings("unchecked")
        Map<String, Object> ap = (Map<String, Object>) cur.data().get("approval");
        String action = String.valueOf(ap.get("action"));
        String previous = String.valueOf(ap.get("previousStatus"));
        if (!approved) {
            Map<String, Object> d = without(cur.data(), "approval");
            d.put("lastRejection", Data.mapOf("action", action, "by", decidedBy.username(), "comment", comment == null ? "" : comment));
            Doc back = new Doc(cur.id(), cur.kind(), cur.number(), cur.companyCode(), previous, cur.partnerId(), cur.docDate(), cur.currency(), cur.amount(), d,
                    cur.createdBy(), cur.createdAt(), decidedBy.username(), now(), cur.version());
            save(t, back);
            audit(decidedBy, t, "REJECTED_" + action.toUpperCase(java.util.Locale.ROOT), cur, back);
            publish(t, "rejected", back);
            return;
        }
        DocType.Transition tr = t.transition(action).orElseThrow();
        @SuppressWarnings("unchecked")
        Map<String, Object> params = r.context() != null && r.context().get("params") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        execute(t, tr, cur, params, decidedBy);
    }

    // ---- reads ---------------------------------------------------------------------------------------------------------------

    @Override
    @Transactional(readOnly = true)
    public Doc get(String module, String kind, String number, Principal by) {
        DocType t = type(module, kind);
        need(by, t.readPermission());
        Doc d = store(t).find(kind, number).orElseThrow(() -> new PlatformException.NotFound(t.label() + " " + number + " not found."));
        scope(t, d, by);
        hiddenCheck(t, d, by);
        reads(t, number, d.companyCode(), 1, by);
        return mask(t, d, by);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Doc> list(String module, String kind, RecordStore.Query q, Principal by) {
        DocType t = type(module, kind);
        need(by, t.readPermission());
        RecordStore.Query query = new RecordStore.Query(kind, q.companyCode(), q.status(), q.partnerId(), q.text(), q.dataKey(), q.dataValue(), q.limit());
        List<Doc> out = new ArrayList<>();
        for (Doc d : store(t).list(query)) {
            try { scope(t, d, by); if (visibleTo(t, d, by)) out.add(mask(t, d, by)); } catch (PlatformException.Forbidden e) { /* outside the caller's org scope: left out */ }
        }
        if (!out.isEmpty()) reads(t, null, q.companyCode(), out.size(), by);
        return out;
    }

    // ---- helpers -------------------------------------------------------------------------------------------------------------

    @Override
    public void follow(Doc from, String toType, String toId, String companyCode, String actor) {
        DocType t = types(null).stream().filter(x -> x.kind().equals(from.kind())).findFirst().orElse(null);
        String fromType = t == null ? from.kind() : t.numberKey();
        links.link(new DocumentRef(fromType, from.number()), new DocumentRef(toType, toId), DocumentLinks.Kind.FOLLOW_ON, companyCode, actor);
    }

    private void audit(Principal by, DocType t, String action, Doc before, Doc after) {
        AuditEvent e = AuditEvent.of(by.username(), t.module(), t.kind() + "_" + action, t.numberKey(), after.number());
        if (before != null) e = e.withBefore(snapshot(before));
        audit.record(e.withAfter(snapshot(after)));
    }

    private static Map<String, Object> snapshot(Doc d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("number", d.number());
        m.put("status", d.status());
        m.put("companyCode", d.companyCode());
        m.put("partnerId", d.partnerId());
        m.put("amount", d.amount());
        m.put("currency", d.currency());
        m.put("version", d.version());
        return m;
    }

    private void publish(DocType t, String what, Doc d) {
        events.publish(t.module() + "." + t.kind().toLowerCase(java.util.Locale.ROOT) + "." + what, d.companyCode(),
                Data.mapOf("number", d.number(), "status", d.status(), "amount", d.amount(), "currency", d.currency(), "partnerId", d.partnerId()));
    }
}
