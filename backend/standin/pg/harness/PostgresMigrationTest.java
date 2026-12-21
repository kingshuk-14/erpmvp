package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.internal.migration.GlAccountImporter;
import com.alphaxine.alphavyne.fi.internal.migration.OpenItemImporter;
import com.alphaxine.alphavyne.fi.internal.migration.OpeningBalanceImporter;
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
import com.alphaxine.alphavyne.platform.masterdata.internal.BusinessPartnerImporter;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.migration.internal.ImportRunner;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.BatchView;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.StageRequest;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingService;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** The data-migration framework and the Finance importers with the REAL stores on a REAL PostgreSQL: SQL, atomic commit and rollback of a failed transaction, idempotency keys, reversal. */
class PostgresMigrationTest {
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

    /** Runs the whole runner inside one transaction per service call, like Spring does for the @Transactional methods. */
    static class TxRunner extends ImportRunner {
        TxRunner(MigrationService s) { super(s); }
    }

    @Test void migrationWorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " data-migration checks against real PostgreSQL");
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

        /** Delegates to the opening-balance importer and then fails: the transaction must take the posted document with it. */
        OpeningBalanceImporter real = new OpeningBalanceImporter(ledger, store, posting, org, md);
        ImportHandler failing = new ImportHandler() {
            @Override public String code() { return "OPENING_BALANCE"; }
            @Override public String module() { return "fi"; }
            @Override public String title() { return real.title(); }
            @Override public String description() { return real.description(); }
            @Override public int order() { return real.order(); }
            @Override public List<com.alphaxine.alphavyne.platform.migration.api.ImportColumn> columns() { return real.columns(); }
            @Override public List<String> keyColumns() { return real.keyColumns(); }
            @Override public String permission() { return real.permission(); }
            @Override public com.alphaxine.alphavyne.platform.migration.api.RollbackSupport rollbackSupport() { return real.rollbackSupport(); }
            @Override public boolean atomicBatch() { return true; }
            @Override public void validate(ImportContext cx, List<ImportRow> rows) { real.validate(cx, rows); }
            @Override public void commit(ImportContext cx, List<ImportRow> rows) { real.commit(cx, rows); if (cx.batchId() > 0 && System.getProperty("av.fail") != null) throw new IllegalStateException("simulated failure after posting"); }
            @Override public void rollback(ImportContext cx, List<com.alphaxine.alphavyne.platform.migration.api.CommittedRow> rows) { real.rollback(cx, rows); }
        };
        MigrationService svc = new MigrationService((com.alphaxine.alphavyne.platform.migration.internal.MigrationStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.migration.internal.JdbcMigrationStore", jdbc), List.of(new GlAccountImporter(ledger), failing, new OpenItemImporter(ledger, store, posting, org, md), new BusinessPartnerImporter(md)), audit, clock);
        Principal user = TestEnv.principal("mig", Set.of("migration.import.read", "migration.import.stage", "migration.import.commit", "migration.import.rollback", "fi.account.import",
                "fi.opening_balance.import", "fi.open_item.import", "masterdata.import.run"), Map.of());
        java.util.function.BiFunction<String, String, BatchView> stage = (imp, csv) -> tx(() -> svc.stage(new StageRequest(imp, csv, "f.csv", "pg", null, null), user).batch());

        step("a chart-of-accounts batch stages, validates against the real ledger tables and commits", () -> {
            BatchView b = stage.apply("GL_ACCOUNT", "code,name,indAsLine,gaapLine,reconType,companyCode\n329900,Data migration clearing,OTHER_EQUITY,G_APIC,,1000\n");
            assertEquals("READY", b.status());
            BatchView done = tx(() -> svc.commitChunk(b.id(), "ALL", 0, user)).batch();
            assertEquals("COMMITTED", done.status());
            assertEquals("1", pg.one("SELECT count(*) FROM fi.account WHERE code = '329900'"));
            assertEquals(1, tx(() -> svc.batch(b.id(), user)).committed());
        });

        String tb = "companyCode,postingDate,account,debit,credit,memo\n1000,2026-04-01,160200,5000.50,,Bank\n1000,2026-04-01,329900,,5000.50,Clearing\n";
        long[] ob = new long[1];

        step("a failing commit rolls back everything of its transaction (the posted opening document included), and the reason is recorded afterwards", () -> {
            BatchView b = stage.apply("OPENING_BALANCE", tb);
            assertEquals(2, b.valid());
            System.setProperty("av.fail", "1");
            try {
                assertThrows(IllegalStateException.class, () -> tx(() -> svc.commitChunk(b.id(), "ALL", 0, user)));
            } finally { System.clearProperty("av.fail"); }
            assertEquals("0", pg.one("SELECT count(*) FROM fi.journal_entry WHERE type = 'MIGRATION'"));
            assertEquals("0", pg.one("SELECT count(*) FROM migration.import_key WHERE importer = 'OPENING_BALANCE'"));
            BatchView after = tx(() -> svc.recordFailure(b.id(), "simulated failure after posting", user));
            assertEquals("READY", after.status());
            assertTrue(after.lastError().contains("simulated"));
            ob[0] = b.id();
        });

        step("the same batch commits afterwards as one balanced MIGRATION document, and the row refs and idempotency keys are stored", () -> {
            BatchView done = tx(() -> svc.commitChunk(ob[0], "ALL", 0, user)).batch();
            assertEquals("COMMITTED", done.status());
            assertEquals("1", pg.one("SELECT count(*) FROM fi.journal_entry WHERE type = 'MIGRATION'"));
            assertEquals("2", pg.one("SELECT count(*) FROM migration.import_key WHERE importer = 'OPENING_BALANCE'"));
            assertEquals("500050", pg.one("SELECT sum(l.debit) FROM fi.journal_line l JOIN fi.journal_entry e ON e.number = l.entry_number WHERE e.type = 'MIGRATION'"));
        });

        step("a re-run of the same file finds every key already imported (idempotent) and posts nothing", () -> {
            BatchView again = stage.apply("OPENING_BALANCE", tb);
            assertEquals(2, again.duplicate());
            assertEquals(0, again.valid());
            assertThrows(PlatformException.Conflict.class, () -> tx(() -> svc.commitChunk(again.id(), "ALL", 0, user)));
            assertEquals("1", pg.one("SELECT count(*) FROM fi.journal_entry WHERE type = 'MIGRATION'"));
        });

        step("an unbalanced journal is reported on its rows by the ledger's own dry run and nothing is written", () -> {
            BatchView b = stage.apply("OPENING_BALANCE", "companyCode,postingDate,account,debit,credit,memo\n1000,2026-05-01,160200,10.00,,a\n1000,2026-05-01,329900,,9.00,b\n");
            assertTrue(b.invalid() >= 1);
            assertTrue(tx(() -> svc.rows(b.id(), "INVALID", 10, user)).get(0).errors().toString().toLowerCase().contains("balance"));
        });

        step("rolling the batch back reverses the document (the original stays), frees the keys and marks the batch", () -> {
            BatchView rb = tx(() -> svc.rollback(ob[0], user));
            assertEquals("ROLLED_BACK", rb.status());
            assertEquals("2", pg.one("SELECT count(*) FROM fi.journal_entry WHERE type IN ('MIGRATION','REVERSAL')"));
            assertEquals("0", pg.one("SELECT count(*) FROM migration.import_key WHERE importer = 'OPENING_BALANCE'"));
        });

        step("business partners by legacy id resolve into open items that land on the AR control account with the partner", () -> {
            BatchView bp = stage.apply("BUSINESS_PARTNER", "legacyId,kind,name,roles,country\nC-9,ORGANISATION,Fictional Pg Buyer Ltd,CUSTOMER,IN\n");
            tx(() -> svc.commitChunk(bp.id(), "ALL", 0, user));
            BatchView oi = stage.apply("OPEN_ITEM", "companyCode,kind,partner,documentNo,postingDate,amount,reconAccount,offsetAccount\n1000,AR,C-9,INV-9,2026-04-02,250.00,150100,329900\n");
            assertEquals(1, oi.valid(), tx(() -> svc.rows(oi.id(), null, 5, user)).toString());
            tx(() -> svc.commitChunk(oi.id(), "ALL", 0, user));
            assertEquals("25000", pg.one("SELECT residual_local FROM fi.open_item WHERE subledger = 'AR' AND status = 'OPEN'"));
        });

        step("batch listing, row paging and CSV downloads read through the real SQL", () -> {
            assertTrue(tx(() -> svc.batches(null, null, 50, user)).size() >= 5);
            assertTrue(tx(() -> svc.batches("OPENING_BALANCE", "ROLLED_BACK", 50, user)).size() == 1);
            assertTrue(tx(() -> svc.resultCsv(ob[0], user)).csv().contains("1000"));
            BatchView bad = stage.apply("GL_ACCOUNT", "code,name,indAsLine,gaapLine,reconType,companyCode\n99,Bad,PPE,G_PPE,,\n");
            assertTrue(tx(() -> svc.errorsCsv(bad.id(), user)).csv().contains("Account code"));
            assertEquals("DISCARDED", tx(() -> svc.discard(bad.id(), user)).status());
        });
    }
}
