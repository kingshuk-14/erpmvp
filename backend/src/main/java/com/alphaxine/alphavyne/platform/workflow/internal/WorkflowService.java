package com.alphaxine.alphavyne.platform.workflow.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import com.alphaxine.alphavyne.platform.workflow.api.ApprovalApi;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Approval chains (configuration: by document type, company, currency and amount range) and approval requests (maker-checker).
 * Chains are data in the {@code workflow} schema; they are switched off, never deleted, and every change is audited.
 */
@Service
public class WorkflowService implements ApprovalApi {
    public static final String CHAIN = "CHAIN", REQUEST = "REQUEST", CHAIN_RANGE = "WF_CHAIN", REQUEST_RANGE = "WF_REQUEST";

    private final RecordStores stores;
    private final NumberingApi numbering;
    private final AuditLog audit;
    private final Clock clock;
    private final Set<String> knownPermissions;

    public WorkflowService(RecordStores stores, NumberingApi numbering, AuditLog audit, Clock clock, List<PermissionProvider> providers) {
        this.stores = stores;
        this.numbering = numbering;
        this.audit = audit;
        this.clock = clock;
        this.knownPermissions = providers.stream().flatMap(p -> p.permissions().stream()).map(PermissionDef::code).collect(Collectors.toSet());
    }

    RecordStore store() { return stores.of("workflow"); }

    private Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.MICROS); }

    // ---- chains -----------------------------------------------------------------------------------------------------------------

    public record StepIn(Integer level, String permission, String label) {}

    public record ChainIn(String docType, String company, String currency, Long minAmount, Long maxAmount, List<StepIn> steps, String description, Boolean active) {}

    public List<Doc> chains() { return store().list(RecordStore.Query.of(CHAIN).limit(1000)); }

    @Transactional
    public Doc createChain(ChainIn in, String actor) {
        List<String> errors = new ArrayList<>();
        Map<String, Object> data = validate(in, null, errors);
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Instant at = now();
        String number = numbering.next(CHAIN_RANGE, "*", 0);
        Doc d = store().insert(new Doc(0, CHAIN, number, null, in.active() == null || in.active() ? "ACTIVE" : "INACTIVE", null, null, null, 0, data, actor, at, actor, at, 0));
        audit.record(AuditEvent.of(actor, "workflow", "CHAIN_CREATED", "approval_chain", number).withAfter(data));
        return d;
    }

    @Transactional
    public Doc updateChain(String number, ChainIn in, String actor) {
        Doc cur = store().findForUpdate(CHAIN, number).orElseThrow(() -> new PlatformException.NotFound("Approval chain " + number + " not found."));
        List<String> errors = new ArrayList<>();
        Map<String, Object> data = validate(in, cur, errors);
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        String status = in.active() == null ? cur.status() : in.active() ? "ACTIVE" : "INACTIVE";
        Doc n = new Doc(cur.id(), CHAIN, number, null, status, null, null, null, 0, data, cur.createdBy(), cur.createdAt(), actor, now(), cur.version());
        if (!store().update(n)) throw new PlatformException.Conflict("Changed by someone else; reload and retry.");
        audit.record(AuditEvent.of(actor, "workflow", "CHAIN_UPDATED", "approval_chain", number).withBefore(cur.data()).withAfter(data));
        return store().find(CHAIN, number).orElseThrow();
    }

    private Map<String, Object> validate(ChainIn in, Doc existing, List<String> errors) {
        Map<String, Object> data = new LinkedHashMap<>();
        String docType = in.docType() == null ? "" : in.docType().trim();
        String company = in.company() == null || in.company().isBlank() ? "*" : in.company().trim();
        String currency = in.currency() == null || in.currency().isBlank() ? "*" : in.currency().trim();
        long min = in.minAmount() == null ? 0 : in.minAmount();
        Long max = in.maxAmount();
        if (!docType.matches("[a-z][a-z0-9_]*\\.[A-Z][A-Z0-9_]*")) errors.add("Document type must look like mm.PO.");
        if (min < 0) errors.add("Minimum amount must not be negative.");
        if (max != null && max < min) errors.add("Maximum amount must not be below the minimum.");
        List<Map<String, Object>> steps = new ArrayList<>();
        List<StepIn> src = in.steps() == null ? List.of() : in.steps();
        if (src.isEmpty()) errors.add("At least one approval step is required.");
        int lvl = 0;
        for (StepIn s : src) {
            lvl++;
            if (s.permission() == null || !knownPermissions.contains(s.permission())) errors.add("Step " + lvl + ": permission " + s.permission() + " is not in the permission catalogue.");
            steps.add(Data.mapOf("level", (long) lvl, "permission", s.permission(), "label", s.label() == null || s.label().isBlank() ? "Level " + lvl : s.label().trim()));
        }
        data.put("docType", docType); data.put("company", company); data.put("currency", currency); data.put("minAmount", min);
        if (max != null) data.put("maxAmount", max);
        data.put("steps", steps);
        data.put("description", in.description() == null ? "" : in.description().trim());
        if (errors.isEmpty() && (in.active() == null || in.active())) {
            for (Doc o : chains()) {
                if (existing != null && o.number().equals(existing.number())) continue;
                if (!"ACTIVE".equals(o.status())) continue;
                if (!docType.equals(Data.str(o.data(), "docType")) || !company.equals(Data.str(o.data(), "company")) || !currency.equals(Data.str(o.data(), "currency"))) continue;
                long omin = Data.lng(o.data(), "minAmount");
                Long omax = o.data().get("maxAmount") == null ? null : Data.lng(o.data(), "maxAmount");
                boolean overlap = (max == null || max >= omin) && (omax == null || omax >= min);
                if (overlap) errors.add("The amount range overlaps active chain " + o.number() + " for the same document type, company and currency.");
            }
        }
        return data;
    }

    // ---- ApprovalApi --------------------------------------------------------------------------------------------------------------

    @Override
    @Transactional
    @SuppressWarnings("unchecked")
    public Optional<Request> submit(String docType, String docId, String companyCode, long amount, String currency, String maker, String title, Map<String, Object> context) {
        Doc best = null;
        int bestScore = -1;
        for (Doc c : store().list(RecordStore.Query.of(CHAIN).status("ACTIVE").limit(1000))) {
            if (!docType.equals(Data.str(c.data(), "docType"))) continue;
            String co = Data.str(c.data(), "company"), cur = Data.str(c.data(), "currency");
            if (!co.equals("*") && !co.equals(companyCode)) continue;
            if (!cur.equals("*") && !cur.equals(currency)) continue;
            if (amount < Data.lng(c.data(), "minAmount")) continue;
            if (c.data().get("maxAmount") != null && amount > Data.lng(c.data(), "maxAmount")) continue;
            int score = (co.equals("*") ? 0 : 2) + (cur.equals("*") ? 0 : 1);
            if (score > bestScore) { best = c; bestScore = score; }
        }
        if (best == null) return Optional.empty();
        if (store().list(RecordStore.Query.of(REQUEST).status("PENDING").data("docId", docId)).stream().anyMatch(r -> docType.equals(Data.str(r.data(), "docType")))) {
            throw new PlatformException.Conflict("An approval request for " + docType + " " + docId + " is already pending.");
        }
        List<Map<String, Object>> steps = (List<Map<String, Object>>) best.data().get("steps");
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("docType", docType); data.put("docId", docId); data.put("title", title); data.put("maker", maker); data.put("chain", best.number());
        data.put("steps", steps); data.put("currentLevel", 1L); data.put("history", new ArrayList<>()); data.put("context", context == null ? Map.of() : context);
        Instant at = now();
        String number = numbering.next(REQUEST_RANGE, "*", 0);
        Doc d = store().insert(new Doc(0, REQUEST, number, companyCode, "PENDING", null, null, currency, amount, data, maker, at, maker, at, 0));
        audit.record(AuditEvent.of(maker, "workflow", "APPROVAL_REQUESTED", "approval_request", number).withDetail(title + " via chain " + best.number()));
        return Optional.of(view(d));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Request> latest(String docType, String docId) {
        return store().list(RecordStore.Query.of(REQUEST).data("docId", docId)).stream().filter(r -> docType.equals(Data.str(r.data(), "docType"))).findFirst().map(WorkflowService::view);
    }

    @SuppressWarnings("unchecked")
    static Request view(Doc d) {
        List<Step> steps = new ArrayList<>();
        for (Map<String, Object> s : (List<Map<String, Object>>) d.data().get("steps")) steps.add(new Step((int) Data.lng(s, "level"), Data.str(s, "permission"), Data.str(s, "label")));
        List<Map<String, Object>> hist = (List<Map<String, Object>>) d.data().getOrDefault("history", List.of());
        Map<String, Object> ctx = (Map<String, Object>) d.data().getOrDefault("context", Map.of());
        return new Request(d.number(), Data.str(d.data(), "docType"), Data.str(d.data(), "docId"), d.companyCode(), d.amount(), d.currency(), Data.str(d.data(), "maker"),
                Data.str(d.data(), "title"), d.status(), (int) Data.lng(d.data(), "currentLevel"), steps, hist, ctx);
    }

    public List<Doc> requests(String status) {
        RecordStore.Query q = RecordStore.Query.of(REQUEST).limit(500);
        return store().list(status == null || status.isBlank() ? q : q.status(status));
    }

    public static Comparator<Doc> byId() { return Comparator.comparingLong(Doc::id); }
}
