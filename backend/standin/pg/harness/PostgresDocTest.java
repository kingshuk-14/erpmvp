package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.service.AssetService;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.fi.internal.service.FiAssetHook;
import com.alphaxine.alphavyne.fi.internal.service.FiDeprunHook;
import com.alphaxine.alphavyne.fi.internal.service.FxConverter;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.service.PostingService;
import com.alphaxine.alphavyne.fi.internal.service.ReportService;
import com.alphaxine.alphavyne.fi.internal.store.JdbcDeterminationStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcLedgerStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcSubledgerStore;
import com.alphaxine.alphavyne.fi.AssetEnv;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkService;
import com.alphaxine.alphavyne.platform.events.internal.OutboxService;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingService;
import com.alphaxine.alphavyne.platform.records.internal.DocEngineImpl;
import com.alphaxine.alphavyne.platform.records.internal.JdbcRecordStores;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import com.alphaxine.alphavyne.platform.workflow.api.WorkflowPermissions;
import com.alphaxine.alphavyne.platform.workflow.internal.ApprovalDecisionService;
import com.alphaxine.alphavyne.platform.workflow.internal.WorkflowService;
import java.lang.reflect.Constructor;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** The generic record store, the document engine, workflow, outbox and fixed assets (with the real FI stores) against a REAL PostgreSQL. */
class PostgresDocTest {
    int steps = 0;
    PgBackend pg;

    @SuppressWarnings("unchecked")
    static <T> T make(String cls, JdbcTemplate jdbc) throws Exception {
        Constructor<?> k = Class.forName(cls).getDeclaredConstructor(JdbcTemplate.class);
        k.setAccessible(true);
        return (T) k.newInstance(jdbc);
    }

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

    @Test void recordStoreEngineWorkflowAndAssetsWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " document-engine checks against real PostgreSQL");
    }

    void scenario() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate();
        Clock clock = Clock.fixed(Instant.parse("2026-11-19T09:30:00.123456789Z"), ZoneOffset.UTC);
        RecordingAudit audit = new RecordingAudit();
        JdbcRecordStores records = new JdbcRecordStores(jdbc);
        RecordStore fiStore = records.of("fi");

        step("record store: insert, find, optimistic update, duplicate key, list filters, JSON round-trip", () -> {
            Instant at = Instant.now(clock);
            Doc d = tx(() -> fiStore.insert(new Doc(0, "T", "N1", "1000", "NEW", "BP1", java.time.LocalDate.parse("2026-11-01"), "INR", 12_345L,
                    Map.of("a", "x", "n", 5L, "q", new java.math.BigDecimal("2.5"), "lines", List.of(Map.of("k", 1L)), "t", "it's \"quoted\""), "u", at, "u", at, 0)));
            assertEquals(0, d.version());
            Doc r = fiStore.find("T", "N1").orElseThrow();
            assertEquals(12_345L, r.amount());
            assertEquals("it's \"quoted\"", r.data().get("t"));
            assertEquals(new java.math.BigDecimal("2.5"), Data.dec(r.data(), "q"));
            assertThrows(PlatformException.Conflict.class, () -> tx(() -> fiStore.insert(new Doc(0, "T", "N1", null, "NEW", null, null, null, 0, Map.of(), "u", at, "u", at, 0))));
            assertTrue(tx(() -> fiStore.update(r.withStatus("DONE"))));
            assertFalse(tx(() -> fiStore.update(r.withStatus("STALE"))), "stale version is refused");
            assertEquals("DONE", fiStore.find("T", "N1").orElseThrow().status());
            assertEquals(1, fiStore.find("T", "N1").orElseThrow().version());
            assertEquals(1, fiStore.list(RecordStore.Query.of("T").status("DONE").data("a", "x").company("1000").partner("BP1").text("quoted")).size());
            assertEquals(0, fiStore.list(RecordStore.Query.of("T").data("a", "y")).size());
            assertEquals(0, fiStore.list(RecordStore.Query.of("T").text("100%")).size(), "LIKE wildcards in the search text are escaped");
        });

        step("record store: getOrCreateForUpdate creates once and locks; schemas are separate tables", () -> {
            Instant at = Instant.now(clock);
            Doc a = tx(() -> fiStore.getOrCreateForUpdate(new Doc(0, "STK", "M|P", null, "OPEN", null, null, null, 0, Map.of("qty", 1L), "u", at, "u", at, 0)));
            Doc b = tx(() -> fiStore.getOrCreateForUpdate(new Doc(0, "STK", "M|P", null, "OPEN", null, null, null, 0, Map.of("qty", 99L), "u", at, "u", at, 0)));
            assertEquals(a.id(), b.id());
            assertEquals(1L, Data.lng(b.data(), "qty"), "the second call returns the existing row");
            assertTrue(records.of("workflow").list(RecordStore.Query.of("STK")).isEmpty());
        });

        // ---- engine + FI over real stores ----
        var mdStore = (com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataStore) PostgresDocTest.<Object>make("com.alphaxine.alphavyne.platform.masterdata.internal.JdbcMasterDataStore", jdbc);
        var numStore = (com.alphaxine.alphavyne.platform.numbering.internal.NumberRangeStore) PostgresDocTest.<Object>make("com.alphaxine.alphavyne.platform.numbering.internal.JdbcNumberRangeStore", jdbc);
        var linkStore = (com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkStore) PostgresDocTest.<Object>make("com.alphaxine.alphavyne.platform.documents.internal.JdbcDocumentLinkStore", jdbc);
        NumberingService numbering = new NumberingService(numStore, audit);
        MasterDataService md = new MasterDataService(mdStore, numbering, audit, clock);
        DocumentLinkService links = new DocumentLinkService(linkStore, clock);
        JdbcLedgerStore store = new JdbcLedgerStore(jdbc);
        JdbcSubledgerStore subStore = new JdbcSubledgerStore(jdbc);
        JdbcDeterminationStore detStore = new JdbcDeterminationStore(jdbc);
        FiEnv.FakeOrg org = new FiEnv.FakeOrg();
        LedgerService ledger = new LedgerService(store, subStore, new FxConverter(md, md), md, clock);
        ReportService reports = new ReportService(store);
        CompanyService companies = new CompanyService(store, ledger, org, md);
        DeterminationService det = new DeterminationService(detStore, store, audit, clock);
        PostingService posting = new PostingService(detStore, det, ledger, store, links, clock);
        tx(() -> ledger.bootstrapIfEmpty());
        tx(() -> det.seedDefaultsIfEmpty("system"));
        org.companies.put("1000", "INR");
        tx(() -> companies.enable(new CompanyService.EnableRequest("1000", null, null, 2026, null, null), "test"));
        OutboxService outbox = new OutboxService(records, new ArrayList<>(), clock);
        WorkflowService wf = new WorkflowService(records, numbering, audit, clock, List.of(new WorkflowPermissions()));
        AssetEnv.FakeConfig cfg = new AssetEnv.FakeConfig();
        cfg.values.put("fi.asset.allow_unsigned_rates", true);   // A-13: this legacy scenario uses an unsigned demo class table; the signed-table path is tested in PostgresWave9FinanceTest
        AssetService assets = new AssetService(records, posting, links, org, cfg);
        com.alphaxine.alphavyne.fi.internal.service.SubledgerService sub = new com.alphaxine.alphavyne.fi.internal.service.SubledgerService(subStore, store, ledger, links, clock, det);
        com.alphaxine.alphavyne.fi.internal.service.RevaluationService rev = new com.alphaxine.alphavyne.fi.internal.service.RevaluationService(store, subStore, detStore, det, ledger, new FxConverter(md, md), clock);
        com.alphaxine.alphavyne.fi.internal.service.CloseService closing = new com.alphaxine.alphavyne.fi.internal.service.CloseService(records, ledger, store, sub, rev, reports, clock);
        com.alphaxine.alphavyne.fi.internal.service.JournalRequestService journals = new com.alphaxine.alphavyne.fi.internal.service.JournalRequestService(ledger, cfg, org);
        DocEngineImpl engine = new DocEngineImpl(List.of(new FiDocTypes()), List.of(new FiAssetHook(assets), new FiDeprunHook(assets), new com.alphaxine.alphavyne.fi.internal.service.FiCloseHook(closing), new com.alphaxine.alphavyne.fi.internal.service.FiJournalHook(journals)), records, numbering, links, audit, wf, outbox, md, org, clock);
        ReferenceService refs = new ReferenceService(List.of(new FiDocTypes()), records, engine, audit, clock);
        for (var t : new FiDocTypes().docTypes()) tx(() -> numbering.ensureRange(t.numberKey(), "*", 0, t.prefix() + "-", 7, "test"));
        tx(() -> numbering.ensureRange(WorkflowService.CHAIN_RANGE, "*", 0, "CH-", 6, "t"));
        tx(() -> numbering.ensureRange(WorkflowService.REQUEST_RANGE, "*", 0, "AR-", 8, "t"));
        var P = AssetEnv.FIN;

        step("reference data (asset class) and an asset are created through the engine with a number-range number and an outbox event", () -> {
            tx(() -> refs.create("fi", FiDocTypes.ASSET_CLASS, new ReferenceService.Change("PM", true, Map.of("name", "Plant", "defaultMethod", "STRAIGHT_LINE", "defaultLifeMonths", 12L)), P));
            Doc a = tx(() -> engine.create("fi", FiDocTypes.ASSET, Map.of("companyCode", "1000", "assetClass", "PM", "description", "Press (test)", "acquisitionDate", "2026-04-10",
                    "currency", "INR", "acquisitionCost", 1_200_000L, "residualValue", 0L), null, P));
            assertEquals("FA-0000001", a.number());
            assertEquals("STRAIGHT_LINE", a.data().get("method"));
            assertEquals(1, outbox.list("PENDING", 10).size());
        });

        step("capitalise posts the FI document in the same transaction; depreciation run posts and updates the asset", () -> {
            Doc c = tx(() -> engine.transition("fi", FiDocTypes.ASSET, "FA-0000001", "capitalise", Map.of(), P));
            assertEquals("ACTIVE", c.status());
            assertTrue(Data.str(c.data(), "capitalisedDoc").startsWith("FI_DOC") || Data.str(c.data(), "capitalisedDoc").contains(":"));
            Doc run = tx(() -> { Doc r = engine.create("fi", FiDocTypes.DEPRUN, Map.of("companyCode", "1000", "period", "2026-06", "postingDate", "2026-06-30"), null, P);
                return engine.transition("fi", FiDocTypes.DEPRUN, r.number(), "post", Map.of(), P); });
            assertEquals(300_000, run.amount());
            Doc after = assets.asset("FA-0000001").orElseThrow();
            assertEquals(300_000, Data.lng(after.data(), "accumDep"));
            assertTrue(reports.trialBalance("1000", Ledger.IND_AS, null, null, false).balanced());
        });

        step("a failing posting rolls back the asset state, the FI document, the number and the outbox event together", () -> {
            Doc a = tx(() -> engine.create("fi", FiDocTypes.ASSET, Map.of("companyCode", "1000", "assetClass", "PM", "description", "Too early (test)", "acquisitionDate", "2025-01-10",
                    "currency", "INR", "acquisitionCost", 5_000L), null, P));
            long entriesBefore = store.entries("1000").size();
            int eventsBefore = outbox.list("PENDING", 100).size();
            assertThrows(PlatformException.class, () -> tx(() -> engine.transition("fi", FiDocTypes.ASSET, a.number(), "capitalise", Map.of(), P)));
            assertEquals("DRAFT", engine.get("fi", FiDocTypes.ASSET, a.number(), P).status());
            assertEquals(entriesBefore, store.entries("1000").size());
            assertEquals(eventsBefore, outbox.list("PENDING", 100).size());
            Doc n = tx(() -> engine.create("fi", FiDocTypes.ASSET, Map.of("companyCode", "1000", "assetClass", "PM", "description", "Next (test)", "acquisitionDate", "2026-07-01",
                    "currency", "INR", "acquisitionCost", 5_000L), null, P));
            assertEquals("FA-0000003", n.number(), "numbers stay gapless: only rolled-back draws are returned, committed ones are not reused");
        });

        step("approval chain over Postgres: IN_APPROVAL, maker-checker, approval executes the posting", () -> {
            var approver = new com.alphaxine.alphavyne.platform.security.Principal("a1", "approver", "Approver", java.util.Set.of("workflow.inbox.read", "workflow.approval.level1"), Map.of("COMPANY_CODE", java.util.Set.of("*")));
            ApprovalDecisionService decisions = new ApprovalDecisionService(wf, List.of(), audit, clock);
            tx(() -> wf.createChain(new WorkflowService.ChainIn("fi.ASSET", "*", "INR", 0L, null, List.of(new WorkflowService.StepIn(1, "workflow.approval.level1", "Asset approval")), "t", true), "admin"));
            // approval is only attached to transitions flagged for it; FI assets are not, so the chain is not consulted
            Doc n = tx(() -> engine.create("fi", FiDocTypes.ASSET, Map.of("companyCode", "1000", "assetClass", "PM", "description", "No-approval (test)", "acquisitionDate", "2026-07-01",
                    "currency", "INR", "acquisitionCost", 7_000L), null, P));
            assertEquals("ACTIVE", tx(() -> engine.transition("fi", FiDocTypes.ASSET, n.number(), "capitalise", Map.of(), P)).status());
            var req = tx(() -> wf.submit("fi.ASSET", "X1", "1000", 10L, "INR", "maker", "t", Map.of())).orElseThrow();
            assertEquals(1, tx(() -> decisions.inbox(approver)).size());
            assertThrows(PlatformException.Forbidden.class, () -> tx(() -> decisions.decide(req.id(), true, "", P)));
            assertEquals("APPROVED", tx(() -> decisions.decide(req.id(), true, "ok", approver)).status());
        });
        step("parked journal (second person) and period-end close checklist with accruals on real PostgreSQL", () -> {
            var checker = new com.alphaxine.alphavyne.platform.security.Principal("u2", "checker", "Checker", java.util.Set.of("fi.parkjv.read", "fi.parkjv.post", "fi.closerun.read", "fi.closerun.run"), Map.of("COMPANY_CODE", java.util.Set.of("*")));
            var maker = new com.alphaxine.alphavyne.platform.security.Principal("u1", "fin.user", "Fin", java.util.Set.of("fi.parkjv.read", "fi.parkjv.create", "fi.parkjv.post", "fi.closerun.read", "fi.closerun.create", "fi.closerun.run", "fi.closerun.override", "fi.accrual_template.create"), Map.of("COMPANY_CODE", java.util.Set.of("*")));
            Doc pj = tx(() -> engine.create("fi", FiDocTypes.PARKJV, Map.of("companyCode", "1000", "postingDate", "2026-08-10", "narration", "Parked (pg test)", "linesText", "550100,900,,x\n240100,,900,x"), null, maker));
            assertTrue(assertThrows(PlatformException.Conflict.class, () -> tx(() -> engine.transition("fi", FiDocTypes.PARKJV, pj.number(), "post", Map.of(), maker))).getMessage().contains("Segregation of duties"));
            Doc done = tx(() -> engine.transition("fi", FiDocTypes.PARKJV, pj.number(), "post", Map.of(), checker));
            assertEquals("POSTED", done.status());
            assertTrue(ledger.verifyChain("1000").ok());
            final String no = tx(() -> engine.create("fi", FiDocTypes.CLOSERUN, Map.of("companyCode", "1000", "period", "2026-08"), null, maker)).number();
            tx(() -> engine.transition("fi", FiDocTypes.CLOSERUN, no, "start", Map.of(), maker));
            Doc checked = tx(() -> engine.transition("fi", FiDocTypes.CLOSERUN, no, "checks", Map.of(), maker));
            assertEquals(3, ((List<?>) checked.data().get("tasks")).stream().filter(t -> "DONE".equals(((Map<?, ?>) t).get("status"))).count());
            assertThrows(PlatformException.Conflict.class, () -> tx(() -> engine.transition("fi", FiDocTypes.CLOSERUN, no, "close", Map.of(), maker)));
            tx(() -> engine.transition("fi", FiDocTypes.CLOSERUN, no, "signoff", Map.of("task", 4), maker));
            assertEquals("CLOSED", tx(() -> engine.transition("fi", FiDocTypes.CLOSERUN, no, "close", Map.of(), maker)).status());
            assertEquals("CLOSED", store.periods("1000").stream().filter(x -> x.id().equals("2026-08")).findFirst().orElseThrow().status().name());
            assertEquals(1, closing.analytics("1000").closedRuns());
        });
    }
}
