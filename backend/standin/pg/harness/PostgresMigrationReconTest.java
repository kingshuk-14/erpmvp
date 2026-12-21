package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.AssetEnv;
import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiMigrationPermissions;
import com.alphaxine.alphavyne.fi.api.OpeningBalanceRequest;
import com.alphaxine.alphavyne.fi.internal.migration.JdbcMigrationReconStore;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconService;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconService.RunRequest;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconService.RunView;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconService.SignRequest;
import com.alphaxine.alphavyne.fi.internal.service.AssetService;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.fi.internal.service.FxConverter;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.service.PostingService;
import com.alphaxine.alphavyne.fi.internal.store.JdbcDeterminationStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcLedgerStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcSubledgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkService;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingService;
import com.alphaxine.alphavyne.platform.records.internal.JdbcRecordStores;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** WP-15: the MIGRATION entry type, the reconciliation store (fi.migration_recon) and its sign-off constraints on a REAL PostgreSQL (V13, V14). */
class PostgresMigrationReconTest {
    int steps = 0;
    PgBackend pg;

    void step(String name, Runnable r) {
        try { r.run(); } catch (Throwable t) { System.out.println("FAIL  " + name + " :: " + t); throw t; }
        steps++;
        System.out.println("PASS  " + name);
    }

    <T> T tx(Supplier<T> s) {
        pg.begin();
        try { T v = s.get(); pg.commit(); return v; } catch (RuntimeException e) { pg.rollback(); throw e; }
    }

    void tx(Runnable r) { tx(() -> { r.run(); return null; }); }

    @Test void reconciliationWorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " migration reconciliation checks against real PostgreSQL");
    }

    void scenario() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate();
        Clock clock = Clock.fixed(Instant.parse("2026-11-19T09:30:00.123456789Z"), ZoneOffset.UTC);
        RecordingAudit audit = new RecordingAudit();
        var mdStore = (com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.masterdata.internal.JdbcMasterDataStore", jdbc);
        var numStore = (com.alphaxine.alphavyne.platform.numbering.internal.NumberRangeStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.numbering.internal.JdbcNumberRangeStore", jdbc);
        var linkStore = (com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.documents.internal.JdbcDocumentLinkStore", jdbc);
        NumberingService numbering = new NumberingService(numStore, audit);
        MasterDataService md = new MasterDataService(mdStore, numbering, audit, clock);
        DocumentLinkService links = new DocumentLinkService(linkStore, clock);
        JdbcRecordStores records = new JdbcRecordStores(jdbc);
        JdbcLedgerStore store = new JdbcLedgerStore(jdbc);
        JdbcSubledgerStore subStore = new JdbcSubledgerStore(jdbc);
        JdbcDeterminationStore detStore = new JdbcDeterminationStore(jdbc);
        FiEnv.FakeOrg org = new FiEnv.FakeOrg();
        LedgerService ledger = new LedgerService(store, subStore, new FxConverter(md, md), md, clock);
        CompanyService companies = new CompanyService(store, ledger, org, md);
        DeterminationService det = new DeterminationService(detStore, store, audit, clock);
        PostingService posting = new PostingService(detStore, det, ledger, store, links, clock);
        tx(() -> ledger.bootstrapIfEmpty());
        tx(() -> det.seedDefaultsIfEmpty("system"));
        org.companies.put("1000", "INR");
        tx(() -> companies.enable(new CompanyService.EnableRequest("1000", null, null, 2026, null, null), "test"));
        AssetService assets = new AssetService(records, posting, links, org, new AssetEnv.FakeConfig());
        MigrationReconService recon = new MigrationReconService(new JdbcMigrationReconStore(jdbc), store, subStore, assets, md, audit, clock);
        Principal runner = TestEnv.principal("ruth.runner", Set.of(FiMigrationPermissions.RECON_READ, FiMigrationPermissions.RECON_RUN), Map.of());
        Principal ctl1 = TestEnv.principal("carl.controller", Set.of(FiMigrationPermissions.RECON_READ, FiMigrationPermissions.RECON_SIGNOFF), Map.of());
        Principal ctl2 = TestEnv.principal("cora.controller", Set.of(FiMigrationPermissions.RECON_READ, FiMigrationPermissions.RECON_SIGNOFF), Map.of());

        step("PostingApi.postOpening writes a journal entry of type MIGRATION (prefix MG), which the V13 CHECK accepts", () -> {
            var res = tx(() -> posting.postOpening(new OpeningBalanceRequest("1000", LocalDate.parse("2026-04-01"), "fi", "OPENING_BALANCE", "W15-1", "Opening", null,
                    List.of(new OpeningBalanceRequest.Line("160200", 500050, 0, null, null, "Bank", null), new OpeningBalanceRequest.Line("310100", 0, 500050, null, null, "Capital", null)), "mig")));
            assertTrue(res.documentNumber().startsWith("MG"), res.documentNumber());
            assertEquals("MIGRATION", pg.one("SELECT type FROM fi.journal_entry WHERE number = '" + res.documentNumber() + "'"));
        });

        String tb = "legacyAccount,account,name,debit,credit\n1,160200,Bank,5000.50,\n2,310100,Capital,,5000.50\n";
        RunView[] first = new RunView[1];
        step("a reconciliation against the real ledger balances has no difference; the report round-trips through JSONB with a valid hash", () -> {
            first[0] = tx(() -> recon.run(new RunRequest("1000", "2026-04-30", tb, null, null), runner));
            assertEquals(0, first[0].differences(), first[0].report().toString());
            RunView again = tx(() -> recon.get(first[0].id(), ctl1));
            assertTrue(again.hashValid(), "the hash survives the JSONB round trip");
            assertEquals(first[0].reportHash(), again.reportHash());
            assertEquals("OPEN", again.status());
        });

        step("the database refuses a change of the report, a delete, and a sign-off by the person who ran it", () -> {
            assertThrows(RuntimeException.class, () -> pg.run("UPDATE fi.migration_recon SET differences = 5 WHERE id = " + first[0].id()));
            assertThrows(RuntimeException.class, () -> pg.run("DELETE FROM fi.migration_recon WHERE id = " + first[0].id()));
            assertThrows(RuntimeException.class, () -> pg.run("UPDATE fi.migration_recon SET status = 'SIGNED_OFF', signed_by = created_by, signed_at = now() WHERE id = " + first[0].id()));
            assertEquals("OPEN", pg.one("SELECT status FROM fi.migration_recon WHERE id = " + first[0].id()));
        });

        step("the service refuses the runner and a wrong hash; the controller signs; a second sign-off supersedes the first and a difference needs a note", () -> {
            assertThrows(PlatformException.Forbidden.class, () -> tx(() -> recon.signOff(first[0].id(), new SignRequest(first[0].reportHash(), null), runner)));
            assertThrows(PlatformException.Conflict.class, () -> tx(() -> recon.signOff(first[0].id(), new SignRequest("f".repeat(64), null), ctl1)));
            RunView signed = tx(() -> recon.signOff(first[0].id(), new SignRequest(first[0].reportHash(), null), ctl1));
            assertEquals("SIGNED_OFF", signed.status());
            RunView bad = tx(() -> recon.run(new RunRequest("1000", "2026-04-30", tb.replace("5000.50,\n2", "5000.60,\n2"), null, null), runner));
            assertTrue(bad.differences() > 0);
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> recon.signOff(bad.id(), new SignRequest(bad.reportHash(), "no"), ctl2)));
            RunView second = tx(() -> recon.signOff(bad.id(), new SignRequest(bad.reportHash(), "Bank difference explained by the cheque in transit"), ctl2));
            assertEquals("SIGNED_OFF", second.status());
            assertEquals("SUPERSEDED", tx(() -> recon.get(first[0].id(), ctl1)).status());
            assertEquals(String.valueOf(bad.id()), String.valueOf(tx(() -> recon.currentSignOff("1000", ctl1)).id()));
            assertEquals("1", pg.one("SELECT count(*) FROM fi.migration_recon WHERE company_code = '1000' AND status = 'SIGNED_OFF'"));
        });

        step("the CHECKs refuse a signed row without a signer, a difference signed without a note, and an unknown status", () -> {
            assertThrows(RuntimeException.class, () -> pg.run("INSERT INTO fi.migration_recon (company_code, cut_over_date, status, differences, report, report_hash, created_by, created_at) VALUES ('1000', '2026-04-30', 'SIGNED_OFF', 0, '{}', repeat('a', 64), 'x', now())"));
            assertThrows(RuntimeException.class, () -> pg.run("INSERT INTO fi.migration_recon (company_code, cut_over_date, status, differences, report, report_hash, created_by, created_at, signed_by, signed_at) VALUES ('2000', '2026-04-30', 'SUPERSEDED', 3, '{}', repeat('a', 64), 'x', now(), 'y', now())"));
            assertThrows(RuntimeException.class, () -> pg.run("INSERT INTO fi.migration_recon (company_code, cut_over_date, status, differences, report, report_hash, created_by, created_at) VALUES ('1000', '2026-04-30', 'WAITING', 0, '{}', repeat('a', 64), 'x', now())"));
        });

        step("rejects and differences download as CSV from the stored report", () -> {
            RunView v = tx(() -> recon.run(new RunRequest("1000", "2026-04-30", tb + "3,160200,Neg,-1.00,\n", null, null), runner));
            assertTrue(tx(() -> recon.csv(v.id(), "rejects", ctl1)).csv().contains("unsigned"));
            assertTrue(tx(() -> recon.csv(v.id(), "differences", ctl1)).csv().startsWith("section,key"));
        });
    }
}
