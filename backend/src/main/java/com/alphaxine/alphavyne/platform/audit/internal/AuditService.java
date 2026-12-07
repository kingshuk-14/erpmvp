package com.alphaxine.alphavyne.platform.audit.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.audit.api.AuditReader;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditService implements AuditLog, AuditReader {
    static final int MAX_LIMIT = 500;

    private final AuditStore store;
    private final Clock clock;

    public AuditService(AuditStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void record(AuditEvent e) {
        if (e == null || blank(e.actor()) || blank(e.module()) || blank(e.action())) {
            // An unattributable audit record is worse than a failed request: fail loudly.
            throw new PlatformException.Invalid("Audit event needs actor, module and action.");
        }
        store.insert(new AuditStore.Row(0, clock.instant(), e.actor(), e.module(), e.action(), e.objectType(),
                e.objectId(), e.before(), e.after(), e.detail()));
    }

    public List<AuditStore.Row> query(String module, String actor, String objectType, String objectId, Integer limit) {
        int l = limit == null ? 100 : Math.max(1, Math.min(limit, MAX_LIMIT));
        return store.query(new AuditStore.Filter(nz(module), nz(actor), nz(objectType), nz(objectId), l));
    }

    @Override
    public List<AuditReader.Entry> read(String module, String objectType, String objectId, int limit) {
        int l = Math.max(1, Math.min(limit, 100_000));
        List<AuditReader.Entry> out = new java.util.ArrayList<>();
        for (AuditStore.Row r : store.query(new AuditStore.Filter(nz(module), null, nz(objectType), nz(objectId), l))) out.add(new AuditReader.Entry(r.id(), r.at(), r.actor(), r.module(), r.action(), r.objectType(), r.objectId(), r.before(), r.after(), r.detail()));
        out.sort(java.util.Comparator.comparing(AuditReader.Entry::at).thenComparingLong(AuditReader.Entry::id));
        return out;
    }

    private static boolean blank(String s) { return s == null || s.isBlank(); }

    private static String nz(String s) { return s == null || s.isBlank() ? null : s; }
}
