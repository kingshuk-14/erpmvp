package com.alphaxine.alphavyne.platform.privacy.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.privacy.api.LegalHolds;
import com.alphaxine.alphavyne.platform.privacy.api.PrivacyTypes;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Legal hold (PLATFORM-072): a named person (or everyone) is held with a case reference; erasure ({@link PrivacyService#erase}), the retention run (a hold on everyone) and the HR erasure action refuse while
 * the hold is active. Placing and lifting a hold are different people (four eyes) and audited. A hold is a decision of the legal owner, not of the system (A-2008): none ships.
 */
@Service
public class LegalHoldService implements LegalHolds {
    public static final String HOLD = "LEGALHOLD", ALL = "*";
    private final RecordStores stores;
    private final AuditLog audit;
    private final Clock clock;

    public LegalHoldService(RecordStores stores, AuditLog audit, Clock clock) { this.stores = stores; this.audit = audit; this.clock = clock; }

    private RecordStore store() { return stores.of(PrivacyTypes.MODULE); }

    @Override @Transactional(readOnly = true)
    public boolean isHeld(String subject) { return refusal(subject) != null; }

    @Override @Transactional(readOnly = true)
    public String refusal(String subject) {
        String s = subject == null ? "" : subject.trim().toLowerCase(Locale.ROOT);
        for (Doc d : store().list(RecordStore.Query.of(HOLD).status("ACTIVE").limit(1000))) {
            String who = Data.str(d.data(), "subject");
            if (who.equals(ALL) || who.equals(s)) return "A legal hold (" + Data.str(d.data(), "caseRef") + ") covers this data; nothing was erased.";
        }
        return null;
    }

    public record View(String id, String subject, String caseRef, String reason, String status, String placedBy, String placedAt, String liftedBy) {}

    private static View view(Doc d) {
        return new View(d.number(), Data.str(d.data(), "subject"), Data.str(d.data(), "caseRef"), Data.str(d.data(), "reason"), d.status(), d.createdBy(), d.createdAt().toString(), Data.str(d.data(), "liftedBy"));
    }

    @Transactional
    public View place(String subject, String caseRef, String reason, Principal by) {
        String s = subject == null ? "" : subject.trim().toLowerCase(Locale.ROOT);
        if (s.length() < 3 && !s.equals(ALL)) throw new PlatformException.Invalid("Give the login, e-mail or employee number (at least 3 characters), or * for everyone.");
        if (caseRef == null || caseRef.trim().length() < 3) throw new PlatformException.Invalid("A case reference is required.");
        if (reason == null || reason.trim().length() < 10) throw new PlatformException.Invalid("State the reason (at least 10 characters).");
        Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        Doc d = store().insert(new Doc(0, HOLD, "LH-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(), null, "ACTIVE", null, null, null, 0,
                Data.mapOf("subject", s, "caseRef", caseRef.trim(), "reason", reason.trim(), "liftedBy", ""), by.username(), at, by.username(), at, 0));
        audit.record(AuditEvent.of(by.username(), "privacy", "LEGAL_HOLD_PLACED", "legal_hold", d.number()).withDetail("case " + caseRef.trim() + (s.equals(ALL) ? ", everyone" : "")));
        return view(d);
    }

    @Transactional
    public View lift(String id, Principal by) {
        Doc d = store().findForUpdate(HOLD, id).orElseThrow(() -> new PlatformException.NotFound("No hold " + id + "."));
        if (!"ACTIVE".equals(d.status())) throw new PlatformException.Conflict("The hold is already lifted.");
        if (d.createdBy().equals(by.username())) throw new PlatformException.Forbidden("A hold is lifted by someone other than the person who placed it.");
        Doc u = d.put("liftedBy", by.username()).withStatus("LIFTED");
        store().update(u);
        audit.record(AuditEvent.of(by.username(), "privacy", "LEGAL_HOLD_LIFTED", "legal_hold", id));
        return view(u);
    }

    @Transactional(readOnly = true)
    public List<View> list(String status) {
        List<View> out = new ArrayList<>();
        RecordStore.Query q = RecordStore.Query.of(HOLD).limit(1000);
        for (Doc d : store().list(status == null || status.isBlank() ? q : q.status(status))) out.add(view(d));
        out.sort(Comparator.comparing(View::placedAt).reversed());
        return out;
    }

    public Map<String, Object> summary() { return Map.of("active", list("ACTIVE").size()); }
}
