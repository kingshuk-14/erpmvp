package com.alphaxine.alphavyne.gapw1;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.AssetEnv;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.privacy.RetentionTarget;
import com.alphaxine.alphavyne.platform.ops.api.AppLog;
import com.alphaxine.alphavyne.platform.ops.internal.AppLogService;
import com.alphaxine.alphavyne.platform.ops.internal.OpsConfigKeys;
import com.alphaxine.alphavyne.platform.ops.internal.OpsRetention;
import com.alphaxine.alphavyne.platform.privacy.api.PrivacyRetention;
import com.alphaxine.alphavyne.platform.privacy.internal.RetentionService;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryRecordStores;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** PLATFORM-065/066/068/069/072 (application log, error groups, refusals) and PLATFORM-122 (retention run): the switches default off and nothing is deleted while they are off. */
class W1OpsPrivacyTest {
    final InMemoryRecordStores records = new InMemoryRecordStores();
    final AssetEnv.FakeConfig cfg = new AssetEnv.FakeConfig();
    final RecordingAudit audit = new RecordingAudit();
    final TestEnv.MutableClock clock = new TestEnv.MutableClock(Instant.parse("2026-11-19T10:00:00Z"));
    final AppLogService log = new AppLogService(records, cfg, audit, clock);

    @Test void nothingIsRecordedWhileTheLogIsOff() {
        log.log(AppLog.Level.INFO, "x", "o", "hello");
        log.unexpected("r1", "boom", new IllegalStateException("x"));
        log.denied("r2", "Your roles do not include fi.journal.post");
        assertTrue(log.entries(null, null, null, 50).isEmpty() && log.groups(false).isEmpty() && log.denials(null, 50).isEmpty());
    }

    @Test void errorsAreGroupedAcknowledgedAndReopened() {
        cfg.values.put(OpsConfigKeys.LOG_ENABLED, true);
        for (int i = 0; i < 3; i++) log.unexpected("req-" + i, "boom", new IllegalStateException("x"));
        List<AppLogService.Group> g = log.groups(true);
        assertEquals(1, g.size());
        assertEquals(3, g.get(0).count());
        assertEquals("req-2", g.get(0).lastRequestId());
        log.acknowledge(g.get(0).id(), TestEnv.principal("ops", java.util.Set.of(), java.util.Map.of()));
        assertTrue(log.groups(true).isEmpty());
        log.unexpected("req-9", "boom", new IllegalStateException("x"));
        assertEquals(1, log.groups(true).size(), "a new occurrence reopens the group");
    }

    @Test void refusalsAndTraceByReference() {
        cfg.values.put(OpsConfigKeys.LOG_ENABLED, true);
        log.denied("ref-1", "Your roles do not include fi.journal.post");
        var d = log.denials(null, 10);
        assertEquals(1, d.size());
        assertEquals("fi.journal.post", d.get(0).permission());
        assertEquals(1, ((List<?>) log.trace("ref-1").get("denials")).size());
        assertThrows(PlatformException.BadRequest.class, () -> log.trace(" "));
    }

    @Test void retentionPurgesOnlyOldRowsAndOnlyWhenSwitchedOn() {
        cfg.values.put(OpsConfigKeys.LOG_ENABLED, true);
        cfg.values.put(OpsConfigKeys.LOG_DAYS, 30L);
        log.log(AppLog.Level.INFO, "x", "o", "old");
        clock.advance(Duration.ofDays(40));
        log.log(AppLog.Level.INFO, "x", "o", "new");
        List<RetentionTarget> targets = List.of(new OpsRetention.AppLogs(records));
        RetentionService r = new RetentionService(targets, cfg, audit, clock);
        assertEquals(1, r.preview().get(0).eligible());
        assertThrows(PlatformException.Conflict.class, () -> r.run("admin"));          // off by default: nothing deleted
        assertEquals(2, log.entries(null, null, null, 50).size());
        cfg.values.put(PrivacyRetention.RETENTION_ENABLED, true);
        assertEquals(1, r.run("admin").get(0).purged());
        assertEquals(1, log.entries(null, null, null, 50).size());
        assertEquals("new", log.entries(null, null, null, 50).get(0).message());
        assertTrue(audit.count("RETENTION_RUN") == 1);
        cfg.values.put(OpsConfigKeys.LOG_DAYS, 0L);
        assertFalse(r.preview().get(0).eligible() > 0, "0 days = keep forever");
    }
}
