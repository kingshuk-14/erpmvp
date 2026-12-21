package com.alphaxine.alphavyne.gapw2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.events.internal.EventsRetention;
import com.alphaxine.alphavyne.platform.privacy.internal.LegalHoldService;
import com.alphaxine.alphavyne.platform.privacy.internal.ReadLogService;
import com.alphaxine.alphavyne.platform.privacy.internal.RetentionService;
import com.alphaxine.alphavyne.platform.records.KitEnv;
import com.alphaxine.alphavyne.platform.records.internal.RecordFeedService;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryRecordStores;
import com.alphaxine.alphavyne.platform.testsupport.MapConfig;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** PLATFORM-104 (data feed), 072 (legal hold), 073 (retention of events), and the read log wired into the document engine. */
class W2PlatformTest {
    static final Principal USER = KitEnv.user("maker", "tst.order.read", "tst.order.create", "tst.order.update");
    final MapConfig cfg = new MapConfig();

    @Test void feedIsOffByDefaultPagesByCursorAndKeepsPermissionsOfTheKind() {
        KitEnv k = new KitEnv();
        for (int i = 0; i < 5; i++) k.engine.create("tst", "ORDER", k.header(), k.lines(100 + i), USER);
        RecordFeedService feed = new RecordFeedService(k.engine, cfg, k.audit, List.of());
        assertThrows(PlatformException.Forbidden.class, () -> feed.feed("tst", "ORDER", null, null, USER));
        cfg.put(RecordFeedService.ENABLED, true).put(RecordFeedService.MAX_ROWS, 2L);
        List<String> seen = new ArrayList<>();
        String cursor = "";
        for (int guard = 0; guard < 10; guard++) {
            @SuppressWarnings("unchecked") Map<String, Object> r = feed.feed("tst", "ORDER", cursor, null, USER);
            @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
            rows.forEach(x -> seen.add((String) x.get("number")));
            cursor = (String) r.get("next");
            if (!(Boolean) r.get("more")) break;
        }
        assertEquals(5, seen.size());
        assertEquals(5, seen.stream().distinct().count());
        assertTrue(((List<?>) feed.feed("tst", "ORDER", cursor, null, USER).get("rows")).isEmpty(), "nothing after the last cursor");
        assertThrows(PlatformException.BadRequest.class, () -> feed.feed("tst", "ORDER", "garbage", null, USER));
        assertThrows(PlatformException.Forbidden.class, () -> feed.feed("tst", "ORDER", "", null, KitEnv.user("nobody")), "the kind's read permission still applies");
        var guard = new com.alphaxine.alphavyne.platform.records.api.RecordExportGuard() {
            @Override public Optional<String> refuse(String module, String kind, Principal by) { return Optional.of("HR data is not fed"); }
        };
        assertThrows(PlatformException.Forbidden.class, () -> new RecordFeedService(k.engine, cfg, k.audit, List.of(guard)).feed("tst", "ORDER", "", null, USER));
    }

    @Test void theEngineTellsTheReadLogWhoReadWhat() {
        KitEnv k = new KitEnv();
        ReadLogService log = new ReadLogService(new InMemoryRecordStores(), cfg, new RecordingAudit(), k.clock);
        k.engine.setReadSinks(List.of(log));
        cfg.put(ReadLogService.ENABLED, true).put(ReadLogService.LISTS, true).put(ReadLogService.KINDS, List.of("tst.ORDER|COMMERCIAL"));
        Doc d = k.engine.create("tst", "ORDER", k.header(), k.lines(100), USER);
        k.engine.get("tst", "ORDER", d.number(), USER);
        k.engine.list("tst", "ORDER", com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of("ORDER"), USER);
        var e = log.entries("maker", null, null, 10);
        assertEquals(2, e.size());
        assertTrue(e.stream().anyMatch(x -> x.object().equals("tst.ORDER/" + d.number())) && e.stream().anyMatch(x -> x.object().equals("tst.ORDER/*")));
    }

    @Test void legalHoldBlocksErasureAndTheRetentionRunAndNeedsAnotherPersonToLift() {
        InMemoryRecordStores records = new InMemoryRecordStores();
        RecordingAudit audit = new RecordingAudit();
        TestEnv.MutableClock clock = new TestEnv.MutableClock(Instant.parse("2026-12-01T10:00:00Z"));
        LegalHoldService holds = new LegalHoldService(records, audit, clock);
        Principal legal = TestEnv.principal("legal", java.util.Set.of(), Map.of()), other = TestEnv.principal("dpo", java.util.Set.of(), Map.of());
        assertThrows(PlatformException.Invalid.class, () -> holds.place("ab", "CASE-1", "Court order received on 1 Dec", legal));
        assertThrows(PlatformException.Invalid.class, () -> holds.place("ann", "", "Court order received on 1 Dec", legal));
        assertTrue(!holds.isHeld("ann"));
        var h = holds.place("Ann", "CASE-1", "Court order received on 1 Dec", legal);
        assertTrue(holds.isHeld("ann") && holds.refusal("ann").contains("CASE-1") && !holds.isHeld("bob"));
        assertThrows(PlatformException.Forbidden.class, () -> holds.lift(h.id(), legal));
        holds.lift(h.id(), other);
        assertTrue(!holds.isHeld("ann"));
        // a hold on everyone stops the retention run
        cfg.put(com.alphaxine.alphavyne.platform.privacy.api.PrivacyRetention.RETENTION_ENABLED, true);
        RetentionService run = new RetentionService(List.of(), cfg, audit, clock);
        run.setHolds(holds);
        run.run("system");
        holds.place("*", "CASE-2", "Regulator inquiry, preserve everything", legal);
        assertThrows(PlatformException.Conflict.class, () -> run.run("system"));
    }

    @Test void eventsRetentionPurgesOnlyFinishedRowsAndOnlyAfterTheirPeriod() {
        InMemoryRecordStores records = new InMemoryRecordStores();
        Instant old = Instant.parse("2026-01-01T00:00:00Z");
        for (String st : new String[] {"DONE", "PENDING", "DEAD"}) records.of("events").insert(new Doc(0, "OUTBOX", "e-" + st, null, st, null, null, null, 0, Map.of("topic", "x"), "s", old, "s", old, 0));
        var t = new EventsRetention.Outbox(records);
        Instant cutoff = Instant.parse("2026-06-01T00:00:00Z");
        assertEquals(1, t.eligible(cutoff));
        assertEquals(1, t.purge(cutoff));
        assertTrue(records.of("events").find("OUTBOX", "e-PENDING").isPresent() && records.of("events").find("OUTBOX", "e-DEAD").isPresent());
    }

    @Test void jobParametersAreBoundedAndOnlyVisibleDuringTheRun() {
        var jp = com.alphaxine.alphavyne.platform.common.jobs.JobParameters.class;
        assertEquals(200, com.alphaxine.alphavyne.platform.common.jobs.JobParameters.bounded("batch", 200, 1, 5000));
        com.alphaxine.alphavyne.platform.common.jobs.JobParameters.set(Map.of("batch", "50"));
        try {
            assertEquals(50, com.alphaxine.alphavyne.platform.common.jobs.JobParameters.bounded("batch", 200, 1, 5000));
            com.alphaxine.alphavyne.platform.common.jobs.JobParameters.set(Map.of("batch", "0"));
            assertThrows(IllegalArgumentException.class, () -> com.alphaxine.alphavyne.platform.common.jobs.JobParameters.bounded("batch", 200, 1, 5000));
            com.alphaxine.alphavyne.platform.common.jobs.JobParameters.set(Map.of("batch", "abc"));
            assertThrows(IllegalArgumentException.class, () -> com.alphaxine.alphavyne.platform.common.jobs.JobParameters.bounded("batch", 200, 1, 5000));
        } finally { com.alphaxine.alphavyne.platform.common.jobs.JobParameters.clear(); }
        assertEquals(200, com.alphaxine.alphavyne.platform.common.jobs.JobParameters.bounded("batch", 200, 1, 5000));
        assertTrue(jp != null);
    }
}
