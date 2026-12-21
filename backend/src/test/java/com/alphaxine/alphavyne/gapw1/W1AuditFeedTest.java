package com.alphaxine.alphavyne.gapw1;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.internal.AuditService;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryAuditStore;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** PLATFORM-121: the SIEM pull feed returns each event once, oldest first, and a cursor continues where the last call stopped. */
class W1AuditFeedTest {
    final AuditService svc = new AuditService(new InMemoryAuditStore(), new TestEnv.MutableClock(Instant.parse("2026-11-19T10:00:00Z")));

    @SuppressWarnings("unchecked")
    @Test void cursorContinuesWithoutRepeatsAndOtherModulesAreLeftOut() {
        for (int i = 0; i < 5; i++) svc.record(AuditEvent.of("u", "iam", "LOGIN", "user", "u" + i));
        svc.record(AuditEvent.of("u", "fi", "POSTED", "journal", "J1"));
        Map<String, Object> a = svc.feed(null, null, 3);
        assertEquals(3, a.get("count"));
        long next = (Long) a.get("next");
        Map<String, Object> b = svc.feed("iam", next, 10);
        assertEquals(2, b.get("count"));
        List<com.alphaxine.alphavyne.platform.audit.internal.AuditStore.Row> rows = (List<com.alphaxine.alphavyne.platform.audit.internal.AuditStore.Row>) b.get("events");
        assertEquals("u4", rows.get(1).objectId());
        assertEquals(0, svc.feed("iam", (Long) b.get("next"), 10).get("count"));
        assertEquals(1, svc.feed("fi", null, 10).get("count"));
    }
}
