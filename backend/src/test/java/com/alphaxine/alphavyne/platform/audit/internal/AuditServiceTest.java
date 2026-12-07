package com.alphaxine.alphavyne.platform.audit.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryAuditStore;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AuditServiceTest {
    private final AuditService svc = new AuditService(new InMemoryAuditStore(), new TestEnv.MutableClock(Instant.parse("2026-11-19T10:00:00Z")));

    @Test void recordsWhoWhatWhenAndBeforeAfter() {
        svc.record(AuditEvent.of("alice", "org", "UNIT_UPDATED", "plant", "1010").withBefore(Map.of("name", "A")).withAfter(Map.of("name", "B")).withDetail("rename"));
        AuditStore.Row r = svc.query(null, null, null, null, null).get(0);
        assertEquals("alice", r.actor());
        assertEquals("2026-11-19T10:00:00Z", r.at().toString());
        assertEquals(Map.of("name", "A"), r.before());
        assertEquals(Map.of("name", "B"), r.after());
        assertEquals(1L, r.id());
    }

    @Test void anUnattributableEventIsRefused() {
        for (AuditEvent bad : new AuditEvent[] {null, AuditEvent.of(null, "m", "a", null, null), AuditEvent.of("u", " ", "a", null, null), AuditEvent.of("u", "m", "", null, null)}) {
            assertThrows(PlatformException.Invalid.class, () -> svc.record(bad));
        }
    }

    @Test void filtersAndCapsTheLimit() {
        for (int i = 0; i < 600; i++) svc.record(AuditEvent.of(i % 2 == 0 ? "a" : "b", i % 3 == 0 ? "fi" : "org", "X", "t", String.valueOf(i)));
        assertEquals(100, svc.query(null, null, null, null, null).size());       // default
        assertEquals(500, svc.query(null, null, null, null, 100000).size());     // capped
        assertEquals(1, svc.query(null, null, null, null, -5).size());
        assertEquals("599", svc.query(null, null, null, null, 1).get(0).objectId());   // newest first
        assertEquals(200, svc.query("fi", null, null, null, 1000).size());
        assertEquals(1, svc.query(null, null, "t", "7", null).size());
        assertEquals(0, svc.query("nope", null, null, null, null).size());
    }
}
