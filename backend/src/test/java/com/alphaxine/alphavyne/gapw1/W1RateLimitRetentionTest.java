package com.alphaxine.alphavyne.gapw1;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.ratelimit.RateLimitStore;
import com.alphaxine.alphavyne.platform.common.ratelimit.SlidingWindow;
import com.alphaxine.alphavyne.platform.iam.internal.AccessStore;
import com.alphaxine.alphavyne.platform.iam.internal.IamRetention;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryAccessStore;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Wave 1: shared limiter delegation of the common SlidingWindow (130/133) and the iam retention targets. */
public class W1RateLimitRetentionTest {
    @Test void sharedStoreAnswersOrFallsBackOrFailsClosed() {
        SlidingWindow w = new SlidingWindow(Clock.systemUTC(), "t");
        List<String> seen = new ArrayList<>();
        try {
            SlidingWindow.useShared((b, k, l, ms, now) -> { seen.add(b + "|" + k); return null; });
            assertTrue(w.allow("a", 1, 60_000), "null means: the shared limiter is off, count locally");
            assertFalse(w.allow("a", 1, 60_000));
            assertEquals(List.of("t|a", "t|a"), seen);
            SlidingWindow.useShared((b, k, l, ms, now) -> false);
            assertFalse(w.allow("fresh", 5, 60_000), "the shared answer wins");
            SlidingWindow.useShared((b, k, l, ms, now) -> { throw new IllegalStateException("db down"); });
            assertFalse(w.allow("fresh2", 5, 60_000), "an unreachable store refuses (fail closed)");
        } finally { SlidingWindow.useShared(null); }
    }

    @Test void iamRetentionTargetsPurgeEndedSessionsAndClosedCampaigns() {
        InMemoryAccessStore st = new InMemoryAccessStore();
        Instant t0 = Instant.parse("2026-01-01T00:00:00Z");
        st.insertSession(new AccessStore.Session("s1", "u1", t0, t0, t0.plusSeconds(60), null, null, null));
        st.insertSession(new AccessStore.Session("s2", "u1", t0, t0, t0.plusSeconds(999_999_999), null, null, null));
        AccessStore.Campaign c = st.insertCampaign(new AccessStore.Campaign(0, "Q1", "OPEN", null, "admin", t0, null, null));
        st.closeCampaign(c.id(), "admin", t0.plusSeconds(10));
        Instant cutoff = t0.plusSeconds(100_000);
        var sessions = new IamRetention.Sessions(st);
        var camps = new IamRetention.Campaigns(st);
        assertEquals(1, sessions.eligible(cutoff));
        assertEquals(1, sessions.purge(cutoff));
        assertEquals(1, st.sessions(false, t0, 10).size(), "the open session stays");
        assertEquals(1, camps.eligible(cutoff));
        assertEquals(1, camps.purge(cutoff));
        assertTrue(st.campaigns().isEmpty());
        assertEquals("iam.recert.retention_days", camps.configKey());
    }
}
