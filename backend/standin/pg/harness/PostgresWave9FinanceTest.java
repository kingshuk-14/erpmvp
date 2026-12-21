package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.AssetEnv;
import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiMigrationPermissions;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.migration.AssetOpeningImporter;
import com.alphaxine.alphavyne.fi.internal.migration.GlAccountImporter;
import com.alphaxine.alphavyne.fi.internal.migration.JdbcMigrationReconStore;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconService;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconService.RunRequest;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconService.RunView;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconService.SignRequest;
import com.alphaxine.alphavyne.fi.internal.service.AssetService;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.fi.internal.service.ConfigGoLiveGate;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.fi.internal.service.FxConverter;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.service.PostingService;
import com.alphaxine.alphavyne.fi.internal.service.SubledgerService;
import com.alphaxine.alphavyne.fi.internal.store.JdbcDeterminationStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcLedgerStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcSubledgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkService;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.migration.internal.ImportRunner;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.BatchView;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.StageRequest;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingService;
import com.alphaxine.alphavyne.platform.records.internal.JdbcRecordStores;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Wave 9 Finance on a REAL PostgreSQL (psql bridge): the A-812 go-live gate over the real ledger and recon tables with the V16 second-signer CHECKs, and the A-810 ASSET_OPENING importer
 * (opening journal of type MIGRATION, register rows loaded without capitalise, rollback). Not run under Spring/JDBC: proves the SQL and the transaction shape.
 */
class PostgresWave9FinanceTest {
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

    @Test void wave9FinanceWorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " wave 9 finance checks against real PostgreSQL");
    }

    static Draft journal(long amount) {
        return new Draft("1000", LocalDate.parse("2026-05-02"), EntryType.STANDARD, EntryScope.ALL, "t", "",
                List.of(new Draft.DraftLine("160200", amount, null, ""), new Draft.DraftLine("310100", null, amount, "")), null);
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
        JdbcMigrationReconStore reconStore = new JdbcMigrationReconStore(jdbc);
        AssetEnv.FakeConfig config = new AssetEnv.FakeConfig();
        FiEnv.FakeOrg org = new FiEnv.FakeOrg();
        LedgerService ledger = new LedgerService(store, subStore, new FxConverter(md, md), md, clock, new ConfigGoLiveGate(config, reconStore));
        CompanyService companies = new CompanyService(store, ledger, org, md);
        DeterminationService det = new DeterminationService(detStore, store, audit, clock);
        PostingService posting = new PostingService(detStore, det, ledger, store, links, clock);
        tx(() -> ledger.bootstrapIfEmpty());
        tx(() -> det.seedDefaultsIfEmpty("system"));
        org.companies.put("1000", "INR");
        tx(() -> companies.enable(new CompanyService.EnableRequest("1000", null, null, 2026, null, null), "test"));
        for (var t : new FiDocTypes().docTypes()) numbering.ensureRange(t.numberKey(), "*", 0, t.prefix() + "-", 7, "test");
        AssetService assets = new AssetService(records, posting, links, org, config);
        MigrationReconService recon = new MigrationReconService(reconStore, store, subStore, assets, md, audit, clock);
        Principal runner = TestEnv.principal("ruth.runner", Set.of(FiMigrationPermissions.RECON_READ, FiMigrationPermissions.RECON_RUN), Map.of());
        Principal ctl1 = TestEnv.principal("carl.controller", Set.of(FiMigrationPermissions.RECON_READ, FiMigrationPermissions.RECON_SIGNOFF), Map.of());
        Principal second = TestEnv.principal("sam.second", Set.of(FiMigrationPermissions.RECON_READ, FiMigrationPermissions.RECON_SIGNOFF_DIFFERENCE), Map.of());

        // ---- A-812 ---------------------------------------------------------------------------------------------------------------------------
        step("gate OFF: a posting is accepted exactly as before (default, dev and demo)", () -> {
            config.values.put("fi.migration.go_live_gate", false);
            assertEquals(1L, tx(() -> ledger.post(journal(100), "u")).seq());
        });

        step("gate ON with no sign-off: manual and module postings are refused and nothing is written", () -> {
            config.values.put("fi.migration.go_live_gate", true);
            LedgerException e = assertThrows(LedgerException.class, () -> tx(() -> ledger.post(journal(100), "u")));
            assertTrue(e.getMessage().contains("not live"), e.getMessage());
            assertThrows(LedgerException.class, () -> tx(() -> ledger.postFromModule(journal(100), "u")));
            assertEquals("1", pg.one("SELECT count(*) FROM fi.journal_entry WHERE company_code = '1000'"));
        });

        step("an opening (MIGRATION) document is exempt: it is how the opening position is loaded", () -> {
            var res = tx(() -> posting.postOpening(new com.alphaxine.alphavyne.fi.api.OpeningBalanceRequest("1000", LocalDate.parse("2026-04-01"), "fi", "OPENING_BALANCE", "W9-1", "Opening", null,
                    List.of(new com.alphaxine.alphavyne.fi.api.OpeningBalanceRequest.Line("160200", 500050, 0, null, null, "Bank", null), new com.alphaxine.alphavyne.fi.api.OpeningBalanceRequest.Line("310100", 0, 500050, null, null, "Clearing", null)), "mig")));
            assertTrue(res.documentNumber().startsWith("MG"), res.documentNumber());
        });

        RunView[] diff = new RunView[1];
        step("an OPEN run does not open the gate; a run with differences signed by one person still does not (needs the second signer)", () -> {
            // the ledger holds 1.00 + 5000.50 net on bank (entry 1 plus the opening); the legacy file says otherwise -> differences
            diff[0] = tx(() -> recon.run(new RunRequest("1000", "2026-05-31", "legacyAccount,account,name,debit,credit\n1,160200,Bank,1.00,\n2,310100,Clearing,,1.00\n", null, null), runner));
            assertTrue(diff[0].differences() > 0, diff[0].report().toString());
            assertThrows(LedgerException.class, () -> tx(() -> ledger.post(journal(100), "u")));
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> recon.signOff(diff[0].id(), new SignRequest(diff[0].reportHash(), "short"), ctl1)));
            RunView signed = tx(() -> recon.signOff(diff[0].id(), new SignRequest(diff[0].reportHash(), "Legacy figures accepted, see memo"), ctl1));
            assertEquals("SIGNED_OFF", signed.status());
            assertTrue(!signed.goLiveReady());
            assertThrows(LedgerException.class, () -> tx(() -> ledger.post(journal(100), "u")));
        });

        step("V16 CHECKs: the second signer cannot be the first signer or the runner, needs a note, and a second signature cannot be changed", () -> {
            long id = diff[0].id();
            assertThrows(RuntimeException.class, () -> pg.run("UPDATE fi.migration_recon SET second_signed_by = signed_by, second_signed_at = now(), second_sign_note = 'a long enough note' WHERE id = " + id));
            assertThrows(RuntimeException.class, () -> pg.run("UPDATE fi.migration_recon SET second_signed_by = created_by, second_signed_at = now(), second_sign_note = 'a long enough note' WHERE id = " + id));
            assertThrows(RuntimeException.class, () -> pg.run("UPDATE fi.migration_recon SET second_signed_by = 'x', second_signed_at = now(), second_sign_note = 'short' WHERE id = " + id));
            assertThrows(RuntimeException.class, () -> pg.run("UPDATE fi.migration_recon SET second_signed_by = 'x' WHERE id = " + id));   // by without at
            assertEquals("0", pg.one("SELECT count(*) FROM fi.migration_recon WHERE second_signed_by IS NOT NULL"));
        });

        step("the service countersign (own permission, a different person, written explanation) opens the gate; afterwards the posting is accepted", () -> {
            assertThrows(PlatformException.Forbidden.class, () -> tx(() -> recon.countersign(diff[0].id(), new SignRequest(diff[0].reportHash(), "Second look, accepted"), ctl1)));
            assertThrows(PlatformException.Forbidden.class, () -> tx(() -> recon.countersign(diff[0].id(), new SignRequest(diff[0].reportHash(), "Second look, accepted"), runner)));
            RunView done = tx(() -> recon.countersign(diff[0].id(), new SignRequest(diff[0].reportHash(), "Second look, accepted"), second));
            assertTrue(done.goLiveReady());
            assertEquals("sam.second", done.secondSignedBy());
            assertEquals(3L, tx(() -> ledger.post(journal(100), "u")).seq());
            assertThrows(RuntimeException.class, () -> pg.run("UPDATE fi.migration_recon SET second_signed_by = 'someone.else' WHERE id = " + diff[0].id()));
            assertThrows(PlatformException.Conflict.class, () -> tx(() -> recon.countersign(diff[0].id(), new SignRequest(diff[0].reportHash(), "Again please, accepted"), second)));
        });

        step("a new signed-off run supersedes the old one; with differences it must be countersigned again before posting continues", () -> {
            RunView bad = tx(() -> recon.run(new RunRequest("1000", "2026-05-31", "legacyAccount,account,name,debit,credit\n1,160200,Bank,9.00,\n2,310100,Clearing,,9.00\n", null, null), runner));
            tx(() -> recon.signOff(bad.id(), new SignRequest(bad.reportHash(), "Different explanation recorded"), ctl1));
            assertThrows(LedgerException.class, () -> tx(() -> ledger.post(journal(100), "u")));
            tx(() -> recon.countersign(bad.id(), new SignRequest(bad.reportHash(), "Second signer agrees"), second));
            assertEquals(4L, tx(() -> ledger.post(journal(100), "u")).seq());
        });

        // ---- A-782 -----------------------------------------------------------------------------------------------------------------------------
        step("A-782 acceptance on real PostgreSQL: per-invoice realised differences sum to the netted figure to the paisa; gains and losses on separate lines", () -> {
            SubledgerService subledger = new SubledgerService(subStore, store, ledger, links, clock, det);
            tx(() -> md.createRate(new MasterDataService.RateRequest("USD", "INR", null, LocalDate.parse("2026-06-01"), new java.math.BigDecimal("84.1234")), "test"));
            tx(() -> md.createRate(new MasterDataService.RateRequest("USD", "INR", null, LocalDate.parse("2026-06-02"), new java.math.BigDecimal("87.6543")), "test"));
            tx(() -> md.createRate(new MasterDataService.RateRequest("USD", "INR", null, LocalDate.parse("2026-06-20"), new java.math.BigDecimal("85.4321")), "test"));
            java.util.function.Function<String, long[]> clearOnce = tag -> {
                String cust = tx(() -> md.createPartner(new MasterDataService.PartnerRequest("ORGANISATION", "Customer " + tag, null, "IN", null, null, null, null, List.of("CUSTOMER"), null, null), "test").number());
                long gain0 = Long.parseLong(pg.one("SELECT coalesce(sum(credit - debit), 0) FROM fi.journal_line WHERE account_code = '420500'")), loss0 = Long.parseLong(pg.one("SELECT coalesce(sum(debit - credit), 0) FROM fi.journal_line WHERE account_code = '550900'"));
                var b1 = tx(() -> posting.post(new com.alphaxine.alphavyne.fi.api.PostingRequest(com.alphaxine.alphavyne.fi.api.BusinessEvents.SALES_BILLING, "1000", LocalDate.parse("2026-06-01"), "USD", "sd", "SD_BILLING", tag + "B1", cust, null, null, Map.of(),
                        List.of(new com.alphaxine.alphavyne.fi.api.PostingRequest.Item("GROSS", 33_333), new com.alphaxine.alphavyne.fi.api.PostingRequest.Item("NET", 33_333)), List.of(), "sd")));
                var b2 = tx(() -> posting.post(new com.alphaxine.alphavyne.fi.api.PostingRequest(com.alphaxine.alphavyne.fi.api.BusinessEvents.SALES_BILLING, "1000", LocalDate.parse("2026-06-02"), "USD", "sd", "SD_BILLING", tag + "B2", cust, null, null, Map.of(),
                        List.of(new com.alphaxine.alphavyne.fi.api.PostingRequest.Item("GROSS", 66_667), new com.alphaxine.alphavyne.fi.api.PostingRequest.Item("NET", 66_667)), List.of(), "sd")));
                var r = tx(() -> posting.post(new com.alphaxine.alphavyne.fi.api.PostingRequest(com.alphaxine.alphavyne.fi.api.BusinessEvents.CUSTOMER_RECEIPT, "1000", LocalDate.parse("2026-06-20"), "USD", "sd", "SD_RECEIPT", tag + "R1", cust, null, null, Map.of(),
                        List.of(new com.alphaxine.alphavyne.fi.api.PostingRequest.Item("AMOUNT", 100_000)), List.of(), "sd")));
                var items = tx(() -> subledger.openItems("1000", "AR", cust, true));
                java.util.function.Function<com.alphaxine.alphavyne.fi.api.PostingResult, Long> id = p -> items.stream().filter(i -> i.entryNumber().equals(p.documentNumber())).findFirst().orElseThrow().id();
                boolean perInvoice = tag.equals("S");
                tx(() -> subledger.clear("1000", List.of(id.apply(b1), id.apply(b2), id.apply(r)), "A-782 acceptance " + tag, "fin", perInvoice));
                assertEquals(0, tx(() -> subledger.openItems("1000", "AR", cust, true)).size());
                long gain1 = Long.parseLong(pg.one("SELECT coalesce(sum(credit - debit), 0) FROM fi.journal_line WHERE account_code = '420500'")), loss1 = Long.parseLong(pg.one("SELECT coalesce(sum(debit - credit), 0) FROM fi.journal_line WHERE account_code = '550900'"));
                return new long[] {gain1 - gain0, loss1 - loss0};
            };
            long[] netted = clearOnce.apply("N"), split = clearOnce.apply("S");
            assertTrue(netted[0] == 0 || netted[1] == 0, "one netted line");
            assertTrue(split[0] > 0 && split[1] > 0, "a gain on one invoice and a loss on the other, separately");
            assertEquals(netted[0] - netted[1], split[0] - split[1], "the sum of the per-invoice differences equals the netted figure to the paisa");
        });

        // ---- A-32 ----------------------------------------------------------------------------------------------------------------------------
        step("V17 posting events for retention exist with their lines, and the starter rules map RETENTION_RECEIVABLE to the new account", () -> {
            assertEquals("4", pg.one("SELECT count(*) FROM fi.posting_event_line WHERE event_code = 'PROJECT_STAGE_BILLING'"));
            assertEquals("3", pg.one("SELECT count(*) FROM fi.posting_event_line WHERE event_code = 'PROJECT_RETENTION_RELEASE'"));
            assertEquals("2", pg.one("SELECT count(*) FROM fi.determination_rule WHERE account_key = 'RETENTION_RECEIVABLE' AND account_code = '150300'"));
        });

        step("V18 service-suspense event exists; SERVICE_SUSPENSE has NO starter account (only the GR/IR side is mapped), so a blank service type fails closed until the owner maps it", () -> {
            assertEquals("2", pg.one("SELECT count(*) FROM fi.posting_event_line WHERE event_code = 'GR_SERVICE_SUSPENSE'"));
            assertEquals("0", pg.one("SELECT count(*) FROM fi.determination_rule WHERE account_key = 'SERVICE_SUSPENSE'"));
            assertEquals("1", pg.one("SELECT count(*) FROM fi.determination_rule WHERE event_code = 'GR_SERVICE_SUSPENSE' AND account_key = 'GR_IR_CLEARING'"));
            assertEquals("Subcontractor and professional charges", pg.one("SELECT name FROM fi.account WHERE code = '550400'"));
        });

        // ---- A-810 ---------------------------------------------------------------------------------------------------------------------------
        config.values.put("fi.migration.go_live_gate", false);
        config.values.put("fi.asset.allow_unsigned_rates", false);
        Map<String, Object> cls = new LinkedHashMap<>(Map.of("name", "Test class", "defaultMethod", "STRAIGHT_LINE", "defaultLifeMonths", 36L, "residualBp", 500L, "book2BlockRateBp", 4000L, "effectiveFrom", "2026-04-01"));
        tx(() -> records.of("fi").insert(new Doc(0, "ref." + FiDocTypes.ASSET_CLASS, "TC", null, "ACTIVE", null, null, null, 0, cls, "test", clock.instant(), "test", clock.instant(), 0)));
        var importer = new AssetOpeningImporter(assets, ledger, store, posting, org, md, records, numbering, clock);
        MigrationService svc = new MigrationService((com.alphaxine.alphavyne.platform.migration.internal.MigrationStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.migration.internal.JdbcMigrationStore", jdbc),
                List.of(new GlAccountImporter(ledger), importer), audit, clock);
        Principal user = TestEnv.principal("mig", Set.of("migration.import.read", "migration.import.stage", "migration.import.commit", "migration.import.rollback", "fi.account.import", FiMigrationPermissions.ASSET_OPENING_IMPORT), Map.of());
        String head = "companyCode,assetNo,assetClass,description,acquisitionDate,postingDate,cost,accumulatedDepreciation,wdv,costAccount,depreciationAccount,clearingAccount,leaseMonths,location\n";
        String row = "1000,L-1,TC,Laptop,2025-04-10,2026-04-01,100000.00,30000.00,70000.00,110100,110900,329900,,Kolkata\n";
        java.util.function.Function<String, BatchView> stage = csv -> tx(() -> svc.stage(new StageRequest("ASSET_OPENING", head + csv, "a.csv", "pg", null, null), user).batch());

        step("the clearing account is created by the GL_ACCOUNT importer", () -> {
            BatchView g = tx(() -> svc.stage(new StageRequest("GL_ACCOUNT", "code,name,indAsLine,gaapLine,reconType,companyCode\n329900,Data migration clearing,OTHER_EQUITY,G_APIC,,1000\n", "g.csv", "pg", null, null), user).batch());
            assertEquals("COMMITTED", tx(() -> svc.commitChunk(g.id(), "ALL", 0, user)).batch().status());
        });

        step("ASSET_OPENING is refused while the class table row is unsigned (A-13): the row is invalid and the commit is refused", () -> {
            BatchView b = stage.apply(row);
            assertEquals(0, b.valid());
            assertTrue(tx(() -> svc.rows(b.id(), "INVALID", 5, user)).get(0).errors().get(0).contains("not signed off"));
        });

        long[] batch = new long[1];
        step("with a signed table row: rejects carry reasons; the good row commits one MIGRATION journal and an ACTIVE register row with life and residual from the table", () -> {
            Map<String, Object> signed = new LinkedHashMap<>(cls);
            signed.put("signOffName", "test-fixture"); signed.put("signOffMembership", "000000"); signed.put("signOffDate", "2026-12-08");
            Doc cur = tx(() -> records.of("fi").find("ref." + FiDocTypes.ASSET_CLASS, "TC").orElseThrow());
            tx(() -> records.of("fi").update(new Doc(cur.id(), cur.kind(), cur.number(), null, "ACTIVE", null, null, null, 0, signed, cur.createdBy(), cur.createdAt(), "test", clock.instant(), cur.version())));
            BatchView mixed = stage.apply(row + "1000,L-2,TC,Laptop 2,2025-04-10,2026-04-01,100000.00,30000.00,69999.00,110100,110900,329900,,\n1000,L-3,NOPE,Bad,2025-04-10,2026-04-01,1.00,0.00,1.00,110100,110900,329900,,\n");
            assertEquals(1, mixed.valid());
            assertEquals(2, mixed.invalid());
            assertTrue(tx(() -> svc.rows(mixed.id(), "INVALID", 5, user)).stream().anyMatch(r -> r.errors().stream().anyMatch(x -> x.contains("not cost"))));
            assertThrows(PlatformException.Conflict.class, () -> tx(() -> svc.commitChunk(mixed.id(), "ALL", 0, user)));
            BatchView ok = stage.apply(row);
            tx(() -> svc.commitChunk(ok.id(), "ALL", 0, user));
            batch[0] = ok.id();
            assertEquals("1", pg.one("SELECT count(*) FROM fi.record WHERE kind = 'ASSET' AND data->>'legacyAssetNo' = 'L-1'"));
            assertEquals("ACTIVE", pg.one("SELECT status FROM fi.record WHERE kind = 'ASSET' AND data->>'legacyAssetNo' = 'L-1'"));
            assertEquals("36", pg.one("SELECT data->>'lifeMonths' FROM fi.record WHERE kind = 'ASSET' AND data->>'legacyAssetNo' = 'L-1'"));
            assertEquals("500000", pg.one("SELECT data->>'residualValue' FROM fi.record WHERE kind = 'ASSET' AND data->>'legacyAssetNo' = 'L-1'"));
            assertEquals("10000000", pg.one("SELECT coalesce(sum(debit - credit), 0) FROM fi.journal_line l JOIN fi.journal_entry e ON e.number = l.entry_number WHERE l.account_code = '110100' AND e.type = 'MIGRATION'"));
        });

        step("the same file again is a duplicate (idempotent) and rollback reverses the journal and retires the loaded asset", () -> {
            assertEquals(1, stage.apply(row).duplicate());
            tx(() -> svc.rollback(batch[0], user));
            assertEquals("DISPOSED", pg.one("SELECT status FROM fi.record WHERE kind = 'ASSET' AND data->>'legacyAssetNo' = 'L-1'"));
            assertEquals("0", pg.one("SELECT coalesce(sum(debit - credit), 0) FROM fi.journal_line l WHERE l.account_code = '110100'"));
        });
    }
}
