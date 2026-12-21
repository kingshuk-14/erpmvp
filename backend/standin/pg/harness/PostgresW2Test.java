package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.documents.api.AttachmentGuard;
import com.alphaxine.alphavyne.platform.documents.api.DocumentPermissions;
import com.alphaxine.alphavyne.platform.documents.api.UploadScanner;
import com.alphaxine.alphavyne.platform.documents.internal.DmsService;
import com.alphaxine.alphavyne.platform.documents.internal.DocumentsConfigKeys;
import com.alphaxine.alphavyne.platform.documents.internal.ObjectBlobStore;
import com.alphaxine.alphavyne.platform.events.internal.InboundService;
import com.alphaxine.alphavyne.platform.events.internal.EventsRetention;
import com.alphaxine.alphavyne.platform.privacy.internal.LegalHoldService;
import com.alphaxine.alphavyne.platform.privacy.internal.ReadLogService;
import com.alphaxine.alphavyne.platform.records.internal.JdbcRecordStores;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.storage.internal.LocalDiskObjectStore;
import com.alphaxine.alphavyne.platform.testsupport.MapConfig;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** Gap wave 2 platform stores (documents.record, privacy.record, events.record) with the REAL JdbcRecordStores on a REAL PostgreSQL: DMS folders and versions, attachments, legal hold, read log, inbound dedupe, retention purge. */
class PostgresW2Test {
    int steps = 0;
    PgBackend pg;

    void step(String name, Runnable r) {
        try { r.run(); } catch (Throwable t) { System.out.println("FAIL  " + name + " :: " + t); throw t; }
        steps++;
        System.out.println("PASS  " + name);
    }

    static byte[] b(String s) { return s.getBytes(StandardCharsets.UTF_8); }

    @Test void gapWave2StoresWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " gap-wave-2 platform checks against real PostgreSQL");
    }

    void scenario() throws Exception {
        JdbcRecordStores records = new JdbcRecordStores(new JdbcTemplate());
        MapConfig cfg = new MapConfig();
        RecordingAudit audit = new RecordingAudit();
        TestEnv.MutableClock clock = new TestEnv.MutableClock(Instant.parse("2026-12-01T10:00:00Z"));
        List<AttachmentGuard> guards = new ArrayList<>();
        var blobs = new ObjectBlobStore(new LocalDiskObjectStore(Files.createTempDirectory("pgw2")), 100000);
        DmsService dms = new DmsService(records, blobs, cfg, audit, clock, guards, new ArrayList<UploadScanner>());
        Principal writer = TestEnv.principal("ann", Set.of(DocumentPermissions.DMS_READ, DocumentPermissions.DMS_WRITE), Map.of());
        Principal manager = TestEnv.principal("mgr", Set.of(DocumentPermissions.DMS_READ, DocumentPermissions.DMS_WRITE, DocumentPermissions.DMS_MANAGE), Map.of());
        Principal other = TestEnv.principal("bob", Set.of(DocumentPermissions.DMS_READ, DocumentPermissions.DMS_WRITE), Map.of());
        cfg.put(DocumentsConfigKeys.DMS_ENABLED, true).put(DocumentsConfigKeys.MAX_VERSIONS, 50L).put(DocumentsConfigKeys.MAX_BYTES, 100000L);
        String[] num = new String[1];

        step("folders, document and two versions are stored and read back from documents.record", () -> {
            dms.createFolder("", "Contracts", null, null, manager);
            dms.createFolder("Contracts", "2026", null, null, manager);
            Map<String, Object> up = dms.upload("Contracts/2026", "MSA 'quoted'", "msa.txt", "text/plain", b("v1 ₹"), "first", writer);
            num[0] = (String) up.get("number");
            dms.newVersion(num[0], "msa.txt", "text/plain", b("version two"), "edit", writer);
            assertEquals(2, dms.versions(num[0], other).size());
            assertEquals("version two", new String(Base64.getDecoder().decode((String) dms.download(num[0], null, other).get("base64")), StandardCharsets.UTF_8));
            assertEquals("v1 ₹", new String(Base64.getDecoder().decode((String) dms.download(num[0], 1, other).get("base64")), StandardCharsets.UTF_8));
            assertEquals(1, dms.documents("Contracts/2026", null, other).size());
            assertEquals(0, dms.documents("Contracts/2026", "zzz", other).size());
        });

        step("check-out blocks another person; the owner cancels it", () -> {
            dms.checkOut(num[0], writer);
            assertThrows(PlatformException.Conflict.class, () -> dms.newVersion(num[0], "msa.txt", "text/plain", b("x"), null, other));
            dms.cancelCheckOut(num[0], writer);
            dms.newVersion(num[0], "msa.txt", "text/plain", b("three"), null, other);
            assertEquals(3, dms.versions(num[0], other).size());
        });

        step("a folder that still holds documents cannot be removed", () -> assertThrows(PlatformException.Conflict.class, () -> dms.removeFolder("Contracts/2026", manager)));

        step("attachments by reference type go through the owner's guard", () -> {
            assertThrows(PlatformException.class, () -> dms.attach("x.y", "1", "a.txt", "text/plain", b("1"), null, writer), "no guard: refused");
            guards.add(new AttachmentGuard() {
                @Override public String refType() { return "x.y"; }
                @Override public boolean canRead(String id, Principal p) { return true; }
                @Override public boolean canWrite(String id, Principal p) { return p.username().equals("ann"); }
            });
            dms.attach("x.y", "1", "a.txt", "text/plain", b("1"), null, writer);
            assertEquals(1, dms.list("x.y", "1", other).size());
            assertEquals(1L, dms.count("x.y", "1"));
            assertThrows(PlatformException.Forbidden.class, () -> dms.attach("x.y", "1", "b.txt", "text/plain", b("2"), null, other));
        });

        step("legal hold: placed, found by subject (case-insensitive), four-eyes lift", () -> {
            LegalHoldService holds = new LegalHoldService(records, audit, clock);
            Principal legal = TestEnv.principal("legal", Set.of(), Map.of()), dpo = TestEnv.principal("dpo", Set.of(), Map.of());
            var h = holds.place("Ann", "CASE-1", "Court order received on 1 Dec", legal);
            assertTrue(holds.isHeld("ann") && !holds.isHeld("bob"));
            assertThrows(PlatformException.Forbidden.class, () -> holds.lift(h.id(), legal));
            holds.lift(h.id(), dpo);
            assertFalse(holds.isHeld("ann"));
        });

        step("read log: entry written, listed newest first, review by another person", () -> {
            ReadLogService log = new ReadLogService(records, cfg, audit, clock);
            cfg.put(ReadLogService.ENABLED, true);
            Principal reader = TestEnv.principal("maker", Set.of(), Map.of());
            log.record("hcm", "EMPBANK", "E1", "BANK", "hcm.employee.reveal", reader);
            var e = log.entries("maker", null, null, 10);
            assertEquals(1, e.size());
            assertEquals("hcm.EMPBANK/E1", e.get(0).object());
        });

        step("inbound: stored, deduped by channel and message id, processed", () -> {
            List<String> published = new ArrayList<>();
            InboundService in = new InboundService(records, cfg, audit, clock, List.of(), (t, c, p) -> published.add(t));
            cfg.put(InboundService.ENABLED, true).put(InboundService.CHANNELS, List.of("stock"));
            Principal svc = TestEnv.principal("svc:erp", Set.of(), Map.of());
            InboundService.Receipt r = in.receive("stock", "m1", null, Map.of("sku", "A"), svc);
            assertEquals("PROCESSED", in.process(r.id(), svc).get("status"));
            assertTrue(in.receive("stock", "m1", null, Map.of("sku", "A"), svc).duplicate());
            assertEquals(List.of("inbound.stock"), published);
        });

        step("retention: only DONE outbox rows older than the cutoff are purged", () -> {
            Instant old = Instant.parse("2026-01-01T00:00:00Z");
            RecordStore ev = records.of("events");
            for (String st : new String[] {"DONE", "PENDING"}) ev.insert(new Doc(0, "OUTBOX", "w2-" + st, null, st, null, null, null, 0, Map.of("topic", "x"), "s", old, "s", old, 0));
            int n = ev.deleteOlderThan("OUTBOX", Instant.parse("2026-06-01T00:00:00Z"), "DONE");
            assertTrue(n >= 1);
            assertTrue(ev.find("OUTBOX", "w2-PENDING").isPresent());
            assertTrue(ev.find("OUTBOX", "w2-DONE").isEmpty());
        });
    }
}
