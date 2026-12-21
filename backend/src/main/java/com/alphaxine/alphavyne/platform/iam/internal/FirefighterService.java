package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.audit.api.AuditReader;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Emergency (firefighter) access (PLATFORM-010): a person asks for one of the roles listed in iam.firefighter.roles for a limited time and states the reason; a DIFFERENT person approves;
 * for the approved minutes the permissions of that role are added to the person's own on every request, and they vanish by themselves when the time is over (nothing is edited on the
 * user, so there is nothing to forget to take back). Everything is audited; afterwards a third person reviews the grant and can see what the audit trail holds for the period.
 * Off until iam.firefighter.enabled. The ADMIN role can never be requested. No self-approval (a policy switch for that is not built, A-2003).
 */
@Service
public class FirefighterService {
    public static final String KIND = "FFGRANT", MODULE = "iam", ENABLED = "iam.firefighter.enabled", ROLES = "iam.firefighter.roles", MAX_MINUTES = "iam.firefighter.max_minutes", MIN_REASON = "iam.firefighter.min_reason_chars";
    private final RecordStores stores;
    private final IamStore iam;
    private final ConfigApi config;
    private final AuditLog audit;
    private final Clock clock;
    private final AuditReader reader;

    public FirefighterService(RecordStores stores, IamStore iam, ConfigApi config, AuditLog audit, Clock clock, AuditReader reader, IamService service) {
        this.stores = stores; this.iam = iam; this.config = config; this.audit = audit; this.clock = clock; this.reader = reader;
        service.setFirefighter(this);
    }

    private RecordStore store() { return stores.of(MODULE); }
    private Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.MICROS); }
    public boolean enabled() { return config.bool(ENABLED, "*"); }
    private void requireOn() { if (!enabled()) throw new PlatformException.Conflict("Emergency access is switched off (iam.firefighter.enabled)."); }

    public record View(String id, String requester, String role, String reason, long minutes, String status, String approver, String startsAt, String expiresAt, String reviewer, String reviewNote, String requestedAt) {}

    private View view(Doc d) {
        Map<String, Object> m = d.data();
        String st = d.status();
        if ("ACTIVE".equals(st) && !Instant.parse(Data.str(m, "expiresAt")).isAfter(now())) st = "EXPIRED";
        return new View(d.number(), Data.str(m, "requester"), Data.str(m, "role"), Data.str(m, "reason"), Data.lng(m, "minutes"), st, Data.str(m, "approver"), Data.str(m, "startsAt"), Data.str(m, "expiresAt"),
                Data.str(m, "reviewer"), Data.str(m, "reviewNote"), d.createdAt().toString());
    }

    /** The extra permissions this user has right now (empty unless a grant is ACTIVE and not over). Called on every request while the feature is on. */
    public Set<String> extraPermissions(String userId) {
        if (!enabled()) return Set.of();
        Set<String> out = new LinkedHashSet<>();
        Map<String, Set<String>> eff = null;
        for (Doc d : store().list(RecordStore.Query.of(KIND).status("ACTIVE").data("userId", userId).limit(50))) {
            Instant exp = Instant.parse(Data.str(d.data(), "expiresAt"));
            if (!exp.isAfter(now())) continue;
            String role = Data.str(d.data(), "role");
            if (!config.stringList(ROLES, "*").contains(role) || role.equals("ADMIN")) continue;     // withdrawn from the list: no more power
            if (eff == null) eff = iam.effectiveRolePermissions();
            out.addAll(eff.getOrDefault(role, Set.of()));
        }
        return out;
    }

    @Transactional
    public View request(String role, long minutes, String reason, Principal by) {
        requireOn();
        if (role == null || role.equals("ADMIN") || !config.stringList(ROLES, "*").contains(role)) throw new PlatformException.Invalid("Role " + role + " cannot be requested for emergency access.");
        if (iam.role(role).isEmpty()) throw new PlatformException.Invalid("No role " + role + ".");
        long max = Math.max(1, config.number(MAX_MINUTES, "*"));
        if (minutes < 5 || minutes > max) throw new PlatformException.Invalid("Ask for 5 to " + max + " minutes.");
        long minChars = Math.max(10, config.number(MIN_REASON, "*"));
        if (reason == null || reason.trim().length() < minChars) throw new PlatformException.Invalid("State the reason in at least " + minChars + " characters (incident, ticket).");
        for (Doc d : store().list(RecordStore.Query.of(KIND).data("requester", by.username()).limit(200))) {
            if ("REQUESTED".equals(d.status()) || ("ACTIVE".equals(d.status()) && view(d).status().equals("ACTIVE"))) throw new PlatformException.Conflict("You already have an open emergency request or access.");
        }
        Instant at = now();
        Doc d = store().insert(new Doc(0, KIND, "FF-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(), null, "REQUESTED", null, null, null, 0,
                Data.mapOf("requester", by.username(), "userId", by.userId(), "role", role, "minutes", minutes, "reason", reason.trim(), "approver", "", "startsAt", "", "expiresAt", "", "reviewer", "", "reviewNote", ""), by.username(), at, by.username(), at, 0));
        audit.record(AuditEvent.of(by.username(), MODULE, "FIREFIGHTER_REQUESTED", "firefighter", d.number()).withDetail(role + " for " + minutes + " minutes: " + reason.trim()));
        return view(d);
    }

    @Transactional
    public View approve(String id, Principal by) {
        requireOn();
        Doc d = store().findForUpdate(KIND, id).orElseThrow(() -> new PlatformException.NotFound("No request " + id + "."));
        if (!"REQUESTED".equals(d.status())) throw new PlatformException.Conflict("The request is " + d.status() + ".");
        if (Data.str(d.data(), "requester").equals(by.username())) throw new PlatformException.Forbidden("You cannot approve your own emergency access.");
        Instant at = now();
        Instant exp = at.plus(Data.lng(d.data(), "minutes"), ChronoUnit.MINUTES);
        Doc u = d.put("approver", by.username()).put("startsAt", at.toString()).put("expiresAt", exp.toString()).withStatus("ACTIVE");
        store().update(u);
        audit.record(AuditEvent.of(by.username(), MODULE, "FIREFIGHTER_GRANTED", "firefighter", id).withDetail(Data.str(d.data(), "requester") + " holds " + Data.str(d.data(), "role") + " until " + exp));
        return view(u);
    }

    @Transactional
    public View reject(String id, Principal by) {
        requireOn();
        Doc d = store().findForUpdate(KIND, id).orElseThrow(() -> new PlatformException.NotFound("No request " + id + "."));
        if (!"REQUESTED".equals(d.status())) throw new PlatformException.Conflict("The request is " + d.status() + ".");
        Doc u = d.put("approver", by.username()).withStatus("REJECTED");
        store().update(u);
        audit.record(AuditEvent.of(by.username(), MODULE, "FIREFIGHTER_REJECTED", "firefighter", id));
        return view(u);
    }

    /** Ends an active grant early, or withdraws an open request. The holder or an approver may do it. */
    @Transactional
    public View end(String id, Principal by) {
        requireOn();
        Doc d = store().findForUpdate(KIND, id).orElseThrow(() -> new PlatformException.NotFound("No request " + id + "."));
        boolean own = Data.str(d.data(), "requester").equals(by.username());
        if (!own && !by.has(com.alphaxine.alphavyne.platform.iam.api.IamW2Permissions.FF_APPROVE)) throw new PlatformException.Forbidden("Only the holder or an approver can end it.");
        if (!"ACTIVE".equals(d.status()) && !"REQUESTED".equals(d.status())) throw new PlatformException.Conflict("The request is " + d.status() + ".");
        Doc u = d.put("endedAt", now().toString()).put("expiresAt", "ACTIVE".equals(d.status()) ? now().toString() : "").withStatus("ACTIVE".equals(d.status()) ? "ENDED" : "WITHDRAWN");
        store().update(u);
        audit.record(AuditEvent.of(by.username(), MODULE, "FIREFIGHTER_ENDED", "firefighter", id).withDetail(own ? "by the holder" : "by an approver"));
        return view(u);
    }

    /** A third person confirms the use. Not the requester and not the approver. Allowed once the access is over. */
    @Transactional
    public View review(String id, boolean ok, String note, Principal by) {
        requireOn();
        Doc d = store().findForUpdate(KIND, id).orElseThrow(() -> new PlatformException.NotFound("No request " + id + "."));
        View v = view(d);
        if (!(v.status().equals("EXPIRED") || v.status().equals("ENDED"))) throw new PlatformException.Conflict("Review follows the end of the access (status is " + v.status() + ").");
        if (by.username().equals(v.requester()) || by.username().equals(v.approver())) throw new PlatformException.Forbidden("The reviewer must be neither the person who used the access nor the one who approved it.");
        Doc u = d.put("reviewer", by.username()).put("reviewNote", note == null ? "" : note).withStatus(ok ? "REVIEWED" : "QUESTIONED");
        store().update(u);
        audit.record(AuditEvent.of(by.username(), MODULE, ok ? "FIREFIGHTER_REVIEWED" : "FIREFIGHTER_QUESTIONED", "firefighter", id).withDetail(note));
        return view(u);
    }

    @Transactional(readOnly = true)
    public List<View> list(String requester, String status) {
        List<View> out = new ArrayList<>();
        RecordStore.Query q = RecordStore.Query.of(KIND).limit(1000);
        if (requester != null && !requester.isBlank()) q = q.data("requester", requester);
        for (Doc d : store().list(q)) {
            View v = view(d);
            if (status == null || status.isBlank() || v.status().equals(status)) out.add(v);
        }
        out.sort(Comparator.comparing(View::requestedAt).reversed());
        return out;
    }

    public record Activity(String at, String module, String action, String objectType, String objectId, String detail) {}

    /** What the audit trail recorded for the person between the start and the end of the grant (the newest 100000 audit events are searched). */
    @Transactional(readOnly = true)
    public List<Activity> activity(String id) {
        Doc d = store().find(KIND, id).orElseThrow(() -> new PlatformException.NotFound("No request " + id + "."));
        View v = view(d);
        if (v.startsAt() == null || v.startsAt().isBlank()) return List.of();
        Instant from = Instant.parse(v.startsAt());
        String endText = Data.str(d.data(), "endedAt");
        Instant to = endText != null && !endText.isBlank() ? Instant.parse(endText) : Instant.parse(v.expiresAt());
        List<Activity> out = new ArrayList<>();
        for (AuditReader.Entry e : reader.read(null, null, null, 100000)) {
            if (!v.requester().equals(e.actor()) || e.at().isBefore(from) || e.at().isAfter(to)) continue;
            out.add(new Activity(e.at().toString(), e.module(), e.action(), e.objectType(), e.objectId(), e.detail()));
        }
        return out;
    }

    @Component public static class Keys implements ConfigKeyProvider {
        @Override public List<ConfigKeySpec> keys() {
            return List.of(new ConfigKeySpec(ENABLED, ValueType.BOOLEAN, "Emergency (firefighter) access: a person asks for a listed role for a few minutes with a reason, another person approves, the extra permissions end by themselves, a third person reviews. Off: nothing is granted (A-2003)", false),
                    new ConfigKeySpec(ROLES, ValueType.STRING_LIST, "Role codes that may be requested as emergency access (never ADMIN). Empty = none. The roles are ordinary roles defined in the Admin Console", List.of()),
                    new ConfigKeySpec(MAX_MINUTES, ValueType.NUMBER, "Longest emergency access in minutes", 60L),
                    new ConfigKeySpec(MIN_REASON, ValueType.NUMBER, "Shortest accepted reason, in characters (at least 10)", 20L));
        }
    }
}
