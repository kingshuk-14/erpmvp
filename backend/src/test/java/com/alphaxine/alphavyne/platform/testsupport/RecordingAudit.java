package com.alphaxine.alphavyne.platform.testsupport;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.audit.api.AuditReader;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class RecordingAudit implements AuditLog, AuditReader {
    public final List<AuditEvent> events = new ArrayList<>();
    private final List<Instant> times = new ArrayList<>();

    @Override public void record(AuditEvent e) { events.add(e); times.add(Instant.now()); }

    public long count(String action) { return events.stream().filter(e -> e.action().equals(action)).count(); }

    public AuditEvent last() { return events.get(events.size() - 1); }

    @Override
    public List<Entry> read(String module, String objectType, String objectId, int limit) {
        List<Entry> out = new ArrayList<>();
        for (int i = 0; i < events.size() && out.size() < limit; i++) {
            AuditEvent e = events.get(i);
            if (module != null && !module.equals(e.module())) continue;
            if (objectType != null && !objectType.equals(e.objectType())) continue;
            if (objectId != null && !objectId.equals(e.objectId())) continue;
            out.add(new Entry(i + 1L, times.get(i), e.actor(), e.module(), e.action(), e.objectType(), e.objectId(), e.before(), e.after(), e.detail()));
        }
        return out;
    }
}
