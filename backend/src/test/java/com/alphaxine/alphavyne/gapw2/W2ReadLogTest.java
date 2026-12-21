package com.alphaxine.alphavyne.gapw2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.privacy.api.PrivacyTypes;
import com.alphaxine.alphavyne.platform.privacy.internal.ReadLogService;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryRecordStores;
import com.alphaxine.alphavyne.platform.testsupport.MapConfig;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** PLATFORM-043 / HCM-025: read-access log. */
class W2ReadLogTest {
    final InMemoryRecordStores records = new InMemoryRecordStores();
    final MapConfig cfg = new MapConfig();
    final TestEnv.MutableClock clock = new TestEnv.MutableClock(Instant.parse("2026-12-01T10:00:00Z"));
    final ReadLogService log = new ReadLogService(records, cfg, new RecordingAudit(), clock);
    final Principal ann = TestEnv.principal("ann", Set.of(), Map.of());
    final Principal bob = TestEnv.principal("bob", Set.of(), Map.of());

    @Test void nothingIsRecordedWhileOff() {
        cfg.put(ReadLogService.KINDS, List.of("hcm.EMPLOYEE|PERSONAL"));
        log.read("hcm", "EMPLOYEE", "E1", "1000", 1, ann);
        assertTrue(log.entries(null, null, null, 50).isEmpty());
    }

    @Test void onlyWatchedKindsAreLoggedAndRepeatsAreOneRow() {
        cfg.put(ReadLogService.ENABLED, true).put(ReadLogService.DEDUPE, 60L).put(ReadLogService.LISTS, true).put(ReadLogService.KINDS, List.of("hcm.EMPLOYEE|PERSONAL"));
        log.read("hcm", "EMPLOYEE", "E1", "1000", 1, ann);
        log.read("hcm", "EMPLOYEE", "E1", "1000", 1, ann);               // inside the window
        log.read("hcm", "LEAVE", "L1", "1000", 1, ann);                   // not watched
        log.read("hcm", "EMPLOYEE", null, "1000", 40, ann);               // list
        assertEquals(2, log.entries(null, null, null, 50).size());
        clock.advance(Duration.ofMinutes(61));
        log.read("hcm", "EMPLOYEE", "E1", "1000", 1, ann);
        assertEquals(3, log.entries("ann", null, null, 50).size());
        assertEquals(0, log.entries("bob", null, null, 50).size());
        assertEquals(40, log.entries(null, "hcm.EMPLOYEE/*", null, 50).get(0).rows());
    }

    @Test void inventoryTagsCanSelectKinds() {
        cfg.put(ReadLogService.ENABLED, true).put(ReadLogService.FROM_INVENTORY, true);
        log.read("fi", "VENDORBANK", "V1", null, 1, ann);
        assertTrue(log.entries(null, null, null, 10).isEmpty());
        records.of(PrivacyTypes.MODULE).insert(new Doc(0, "ref." + PrivacyTypes.PII_FIELD, "t1", null, "ACTIVE", null, null, null, 0,
                Map.of("module", "fi", "docKind", "VENDORBANK", "field", "account", "dataClass", "FINANCIAL"), "x", clock.instant(), "x", clock.instant(), 0));
        log.read("fi", "VENDORBANK", "V1", null, 1, ann);
        assertEquals("FINANCIAL", log.entries(null, null, null, 10).get(0).dataClass());
    }

    @Test void explicitRecordAndHeavyReadersAndReview() {
        cfg.put(ReadLogService.ENABLED, true).put(ReadLogService.DEDUPE, 0L).put(ReadLogService.HEAVY, 3L);
        for (int i = 0; i < 3; i++) log.record("hcm", "EMPLOYEE", "E" + i, "BANK", "hcm.reveal", ann);
        log.record("hcm", "EMPLOYEE", "E9", "BANK", "hcm.reveal", bob);
        var r = log.summary(30);
        assertEquals("ann", r.get(0).actor());
        assertTrue(r.get(0).heavy() && !r.get(1).heavy());
        String id = log.entries("ann", null, null, 10).get(0).id();
        assertThrows(PlatformException.Forbidden.class, () -> log.review(id, true, null, ann));
        log.review(id, true, "ok", bob);
        assertEquals("REVIEWED", log.entries("ann", null, "REVIEWED", 10).get(0).status());
    }

    @Test void retentionTargetOnlyDeletesOldRows() {
        cfg.put(ReadLogService.ENABLED, true).put(ReadLogService.DEDUPE, 0L);
        log.record("hcm", "EMPLOYEE", "E1", "BANK", "x", ann);
        clock.advance(Duration.ofDays(400));
        log.record("hcm", "EMPLOYEE", "E2", "BANK", "x", ann);
        var t = new ReadLogService.Retention(records);
        assertEquals(1, t.eligible(clock.instant().minus(Duration.ofDays(365))));
        assertEquals(1, t.purge(clock.instant().minus(Duration.ofDays(365))));
        assertEquals(1, log.entries(null, null, null, 10).size());
    }
}
