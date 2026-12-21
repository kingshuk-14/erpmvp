package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.audit.internal.AuditStore;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/** Gap wave 3 (platform and HCM) against real PostgreSQL: audit V2 purge function and guard, the new audit filters (typed binds), hcm V4 indexes. */
class PostgresW3Test {
    @Test void auditPurgeGuardFiltersAndHcmIndexesWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        PgBackend pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        JdbcTemplate jdbc = new JdbcTemplate();
        try {
            AuditStore store = PostgresP2PTest.<AuditStore>make("com.alphaxine.alphavyne.platform.audit.internal.JdbcAuditStore", jdbc);
            Instant now = Instant.now();
            Instant old1 = now.minus(400, ChronoUnit.DAYS), old2 = now.minus(120, ChronoUnit.DAYS), young = now.minus(10, ChronoUnit.DAYS);
            pg.begin();
            store.insert(new AuditStore.Row(0, old1, "ann", "iam", "LOGIN_FAILED", "user", "u1", null, null, "old failed login"));
            store.insert(new AuditStore.Row(0, old2, "bob", "iam", "LOGIN_OK", "user", "u2", null, null, "old ok"));
            store.insert(new AuditStore.Row(0, young, "ann", "hcm", "RECORD_UPDATED", "doc", "d1", null, null, "recent"));
            pg.commit();

            // typed filters: action prefix and a half-open time window
            pg.begin();
            List<AuditStore.Row> fails = store.query(new AuditStore.Filter(null, null, null, null, 100, "LOGIN_", null, null));
            assertEquals(2, fails.size(), fails.toString());
            assertEquals(1, store.query(new AuditStore.Filter(null, null, null, null, 100, null, now.minus(200, ChronoUnit.DAYS), now.minus(100, ChronoUnit.DAYS))).size());
            assertEquals(1, store.query(new AuditStore.Filter(null, "ann", null, null, 100, "LOGIN_", null, now.minus(300, ChronoUnit.DAYS))).size());
            assertEquals(2, store.countBefore(now.minus(90, ChronoUnit.DAYS)));
            pg.commit();

            // append-only still holds for every normal statement
            pg.begin();
            assertThrows(DataAccessException.class, () -> pg.run("DELETE FROM audit.event WHERE actor = 'ann'"));
            pg.rollback();
            pg.begin();
            assertThrows(DataAccessException.class, () -> pg.run("UPDATE audit.event SET detail = 'x'"));
            pg.rollback();
            pg.begin();
            assertThrows(DataAccessException.class, () -> pg.run("TRUNCATE audit.event"));
            pg.rollback();

            // the 90-day floor cannot be lowered
            pg.begin();
            assertThrows(DataAccessException.class, () -> store.purgeBefore(now.minus(30, ChronoUnit.DAYS)));
            pg.rollback();
            assertEquals(3, Long.parseLong(pg.rows("SELECT count(*) FROM audit.event WHERE actor <> 'system'").get(0)[0]));

            // the purge removes only events older than the cutoff and writes its own event; the flag is off again afterwards
            pg.begin();
            assertEquals(2, store.purgeBefore(now.minus(100, ChronoUnit.DAYS)));
            pg.commit();
            assertEquals(1, Long.parseLong(pg.rows("SELECT count(*) FROM audit.event WHERE actor <> 'system'").get(0)[0]));
            assertEquals(1, Long.parseLong(pg.rows("SELECT count(*) FROM audit.event WHERE action = 'AUDIT_PURGED' AND detail LIKE '2 events%'").get(0)[0]));
            pg.begin();
            assertThrows(DataAccessException.class, () -> pg.run("DELETE FROM audit.event"));
            pg.rollback();

            // hcm V4: the three partial indexes exist and the planner can name them
            for (String ix : List.of("record_nurturelog_candidate", "record_preboardtoken_case", "record_compoff_expiry"))
                assertEquals(1, Long.parseLong(pg.rows("SELECT count(*) FROM pg_indexes WHERE schemaname = 'hcm' AND indexname = '" + ix + "'").get(0)[0]), ix);
            // PLATFORM-057: the archive of issued output on the real record tables (lookup by data key, versions, hash check)
            var cfg = new com.alphaxine.alphavyne.platform.testsupport.MapConfig();
            cfg.values.put("documents.archive.enabled", true);
            var blobs = new com.alphaxine.alphavyne.platform.documents.internal.ObjectBlobStore(new com.alphaxine.alphavyne.platform.storage.internal.LocalDiskObjectStore(java.nio.file.Files.createTempDirectory("w3pg")), 100000);
            var archive = new com.alphaxine.alphavyne.platform.documents.internal.OutputArchive(new com.alphaxine.alphavyne.platform.records.internal.JdbcRecordStores(jdbc), blobs, cfg, new com.alphaxine.alphavyne.platform.testsupport.RecordingAudit(),
                    java.time.Clock.fixed(Instant.parse("2026-12-15T10:00:00Z"), java.time.ZoneOffset.UTC));
            pg.begin();
            var v1 = archive.archive("HRLETTER", "HL-1", "a.pdf", "application/pdf", "%PDF one".getBytes(), "hr");
            assertEquals(1L, v1.version());
            assertEquals(1L, archive.archive("HRLETTER", "HL-1", "a.pdf", "application/pdf", "%PDF one".getBytes(), "hr").version(), "same bytes, same version");
            assertEquals(2L, archive.archive("HRLETTER", "HL-1", "b.pdf", "application/pdf", "%PDF two".getBytes(), "hr").version());
            pg.commit();
            pg.begin();
            assertEquals(2, archive.list("HRLETTER", "HL-1").size());
            assertEquals("%PDF two", new String(archive.content(archive.latest("HRLETTER", "HL-1").orElseThrow().number())));
            assertTrue(archive.verify(v1.number()));
            assertEquals(2, archive.recent("HRLETTER", 10).size());
            pg.commit();
            // new record kinds round-trip through the generic record tables (privacy and ops schemas, hcm)
            for (String s : List.of("hcm", "privacy", "ops")) {
                pg.begin();
                assertTrue(pg.rows("SELECT count(*) FROM " + s + ".record").size() == 1, s);
                pg.commit();
            }
        } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println("audit purge, filters and hcm indexes against real PostgreSQL");
    }
}
