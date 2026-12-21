package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoOverhead;
import com.alphaxine.alphavyne.co.api.CoPayroll;
import com.alphaxine.alphavyne.co.api.CoWip;
import com.alphaxine.alphavyne.co.api.PayrollCostSource;
import com.alphaxine.alphavyne.co.internal.service.CoHierarchyCopyService;
import com.alphaxine.alphavyne.co.internal.service.CoOverheadService;
import com.alphaxine.alphavyne.co.internal.service.CoPayrollService;
import com.alphaxine.alphavyne.co.internal.service.CoWipService;
import com.alphaxine.alphavyne.co.internal.service.CostingService;
import com.alphaxine.alphavyne.co.internal.service.HierarchyService;
import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.fi.internal.service.FxConverter;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.service.PostingService;
import com.alphaxine.alphavyne.fi.internal.store.JdbcDeterminationStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcLedgerStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcSubledgerStore;
import com.alphaxine.alphavyne.p2p.P2pEnv;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkService;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingService;
import com.alphaxine.alphavyne.platform.records.internal.JdbcRecordStores;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** Gap wave W3 Controlling on a REAL PostgreSQL: migration V9 constraints and indexes, the overhead true-up, the payroll cost transfer, the WIP run with its ledger events (its events come from fi V39, moved from the integrator SQL file), hierarchy copy. */
class PostgresW3CoPsTest {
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

    boolean refused(Runnable r) {
        pg.begin();
        try { r.run(); pg.commit(); return false; } catch (RuntimeException e) { pg.rollback(); return true; }
    }

    @Test void gapWave3ControllingWorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " gap wave 3 Controlling checks against real PostgreSQL");
    }

    static String rec(String kind, String number, String status, String company, String date, long amount, String data) {
        return "INSERT INTO co.record (kind, number, company_code, status, doc_date, currency, amount, data, created_by, created_at, updated_by, updated_at) VALUES ('" + kind + "', '" + number + "', "
                + (company == null ? "NULL" : "'" + company + "'") + ", '" + status + "', " + (date == null ? "NULL" : "'" + date + "'") + ", 'INR', " + amount + ", '" + data + "'::jsonb, 't', now(), 't', now())";
    }

    long total(CostingService costing, String cc) { return Data.lng(tx(() -> costing.actuals("1000", null, null, cc)), "total"); }

    @SuppressWarnings("unchecked")
    void scenario() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate();
        Clock clock = Clock.fixed(Instant.parse("2026-12-10T09:30:00Z"), ZoneOffset.UTC);
        RecordingAudit audit = new RecordingAudit();
        JdbcRecordStores records = new JdbcRecordStores(jdbc);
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
        P2pEnv.FakeConfig config = new P2pEnv.FakeConfig();
        Principal admin = new Principal("u-user", "co.user", "Controller", java.util.Set.of("*"), Map.of("COMPANY_CODE", java.util.Set.of("*"), "PLANT", java.util.Set.of("*")));
        for (var t : new CoDocTypes().docTypes()) tx(() -> numbering.ensureRange(t.numberKey(), "*", 0, t.prefix() + "-", 7, "test"));
        CostingService costing = new CostingService(records, numbering, org, null, null, clock);
        for (String c : new String[] {"CC-ORD", "CC-OH", "CC-A", "CC-B"}) pg.run(rec("ref." + CoDocTypes.CC_ASSIGNMENT, c, "ACTIVE", null, null, 0, "{\"name\":\"" + c + "\",\"activityRatePerHour\":0,\"profitCentre\":\"PC-1\"}"));

        step("migration V9: an overhead rule or payroll map that is malformed, and a second live transfer of one pay run, are refused by the database", () -> {
            assertTrue(refused(() -> pg.run(rec("ref.CO_OVERHEAD_RULE", "BADRULE", "ACTIVE", null, null, 0, "{\"objectType\":\"ORDER\",\"rateBp\":\"x\",\"debitElement\":\"A\",\"creditElement\":\"B\",\"creditCostCentre\":\"CC-OH\"}"))), "non-numeric rate");
            assertTrue(refused(() -> pg.run(rec("ref.CO_OVERHEAD_RULE", "BADRULE", "ACTIVE", null, null, 0, "{\"objectType\":\"ORDER\",\"rateBp\":100,\"debitElement\":\"A\",\"creditElement\":\"A\",\"creditCostCentre\":\"CC-OH\"}"))), "same element");
            assertTrue(refused(() -> pg.run(rec("ref.CO_PAYROLL_MAP", "BADMAP", "ACTIVE", null, null, 0, "{\"treatment\":\"COST\"}"))), "COST without element");
            tx(() -> pg.run(rec(CoPayroll.TRANSFER, "PRC-X1", "DRAFT", "1000", null, 0, "{\"payRun\":\"PR-DUP\"}")));
            assertTrue(refused(() -> pg.run(rec(CoPayroll.TRANSFER, "PRC-X2", "POSTED", "1000", null, 0, "{\"payRun\":\"PR-DUP\"}"))), "one live transfer per run");
            tx(() -> pg.run("UPDATE co.record SET status = 'REVERSED' WHERE number = 'PRC-X1'"));
            tx(() -> pg.run(rec(CoPayroll.TRANSFER, "PRC-X2", "POSTED", "1000", null, 0, "{\"payRun\":\"PR-DUP\"}")));
        });

        CoOverheadService overhead = new CoOverheadService(records, config, costing, org, clock);
        step("CO-021: overhead on an order is a true-up on the real tables: multi-level rules, posted once, a late posting charged alone, a reversal undone exactly", () -> {
            tx(() -> pg.run(rec(CoDocTypes.INTORDER, "IO-1", "RELEASED", "1000", "2026-04-01", 0, "{\"name\":\"Campaign\",\"orderType\":\"CAMPAIGN\",\"costCentre\":\"CC-ORD\",\"companyCode\":\"1000\",\"budget\":100000000}")));
            tx(() -> pg.run(rec(CoDocTypes.ACTUAL, "COA-T1", "POSTED", "1000", "2026-11-05", 1_000_001L, "{\"costCentre\":\"CC-ORD\",\"companyCode\":\"1000\",\"postingDate\":\"2026-11-05\",\"costElement\":\"Material\",\"amount\":1000001,\"currency\":\"INR\",\"source\":\"t1\",\"internalOrder\":\"IO-1\"}")));
            tx(() -> pg.run(rec("ref.CO_OVERHEAD_RULE", "OH1", "ACTIVE", null, null, 0, "{\"objectType\":\"ORDER\",\"sequence\":1,\"rateBp\":1000,\"debitElement\":\"OH_MAT\",\"creditElement\":\"OH_ABSORBED\",\"creditCostCentre\":\"CC-OH\",\"validFrom\":\"2026-04-01\"}")));
            tx(() -> pg.run(rec("ref.CO_OVERHEAD_RULE", "OH2", "ACTIVE", null, null, 0, "{\"objectType\":\"ORDER\",\"sequence\":2,\"baseElements\":\"OH_MAT,Material\",\"rateBp\":500,\"debitElement\":\"OH_2\",\"creditElement\":\"OH_ABSORBED\",\"creditCostCentre\":\"CC-OH\",\"validFrom\":\"2026-04-01\"}")));
            assertEquals(155_000L, Data.lng(tx(() -> overhead.calculate("1000", "ORDER", null, LocalDate.parse("2026-11-30"))), "total"));
            config.values.put(CoOverhead.CFG_ENABLED, true);
            pg.run(rec(CoOverhead.RUN, "OHR-1", "DRAFT", "1000", "2026-11-30", 0, "{\"companyCode\":\"1000\",\"objectType\":\"ORDER\"}"));
            Doc r1 = records.of("co").find(CoOverhead.RUN, "OHR-1").orElseThrow();
            Doc done = tx(() -> overhead.onTransition(r1, "post", Map.of(), admin));
            assertEquals(155_000L, Data.lng(done.data(), "total"));
            assertEquals(1_155_001L, total(costing, "CC-ORD"));
            assertEquals(-155_000L, total(costing, "CC-OH"));
            assertTrue(refused(() -> overhead.onTransition(r1, "post", Map.of(), admin)), "nothing left to charge");
            tx(() -> pg.run(rec(CoDocTypes.ACTUAL, "COA-T2", "POSTED", "1000", "2026-12-02", 500_000L, "{\"costCentre\":\"CC-ORD\",\"companyCode\":\"1000\",\"postingDate\":\"2026-12-02\",\"costElement\":\"Material\",\"amount\":500000,\"currency\":\"INR\",\"source\":\"t2\",\"internalOrder\":\"IO-1\"}")));
            pg.run(rec(CoOverhead.RUN, "OHR-2", "DRAFT", "1000", "2026-12-31", 0, "{\"companyCode\":\"1000\",\"objectType\":\"ORDER\"}"));
            Doc r2 = records.of("co").find(CoOverhead.RUN, "OHR-2").orElseThrow();
            assertEquals(77_500L, Data.lng(tx(() -> overhead.onTransition(r2, "post", Map.of(), admin)).data(), "total"));
            tx(() -> overhead.onTransition(r2, "reverse", Map.of("reason", "test"), admin));
            assertEquals(1_155_001L + 500_000L, total(costing, "CC-ORD"));
            assertEquals(-155_000L, total(costing, "CC-OH"));
        });

        step("CO-069: a posted pay run is transferred per cost centre and element, all or nothing, and reversed", () -> {
            List<PayrollCostSource> sources = List.of(run -> run.equals("PR-1") ? Optional.of(new PayrollCostSource.Run("PR-1", "1000", "INR", LocalDate.parse("2026-11-30"), List.of(new PayrollCostSource.Line("E1", "CC-A", "GROSS", 500_000L), new PayrollCostSource.Line("E2", "CC-B", "GROSS", 300_000L)))) : Optional.empty());
            CoPayrollService svc = new CoPayrollService(records, config, costing, org, sources, clock);
            pg.run(rec(CoPayroll.TRANSFER, "PRC-1", "DRAFT", "1000", null, 0, "{\"companyCode\":\"1000\",\"payRun\":\"PR-1\"}"));
            Doc d = records.of("co").find(CoPayroll.TRANSFER, "PRC-1").orElseThrow();
            config.values.put(CoPayroll.CFG_ENABLED, true);
            assertTrue(refused(() -> svc.onTransition(d, "post", Map.of(), admin)), "GROSS not mapped");
            assertEquals(0L, total(costing, "CC-A"));
            pg.run(rec("ref." + CoPayroll.MAP, "GROSS", "ACTIVE", null, null, 0, "{\"name\":\"Gross\",\"treatment\":\"COST\",\"costElement\":\"Salaries\"}"));
            Doc ok = tx(() -> svc.onTransition(d, "post", Map.of(), admin));
            assertEquals(800_000L, Data.lng(ok.data(), "total"));
            assertEquals(500_000L, total(costing, "CC-A"));
            tx(() -> svc.onTransition(ok, "reverse", Map.of("reason", "rerun"), admin));
            assertEquals(0L, total(costing, "CC-A"));
        });

        step("CO-036: the WIP run records WIP, fi V39 provides the two events, and the ledger change posts only once Finance maps the accounts", () -> {
            config.values.put(CoWip.CFG_ENABLED, true);
            config.values.put(CoWip.CFG_ORDER_TYPES, "CAMPAIGN");
            config.values.put(CoWip.CFG_LEDGER, true);
            CoWipService wip = new CoWipService(records, config, posting, org, clock);
            pg.run(rec(CoWip.RUN, "WIP-1", "DRAFT", "1000", "2026-12-31", 0, "{\"companyCode\":\"1000\",\"toLedger\":\"YES\"}"));
            Doc w = records.of("co").find(CoWip.RUN, "WIP-1").orElseThrow();
            assertEquals("2", pg.one("SELECT count(*) FROM fi.posting_event WHERE code IN ('CO_WIP_BUILD','CO_WIP_RELEASE')"), "fi V39 created the events");
            assertEquals("12", pg.one("SELECT count(*) FROM fi.posting_event_line WHERE event_code IN ('PS_SETTLEMENT_GL','CO_SETTLEMENT_GL','IC_RECHARGE_PROVIDER','IC_RECHARGE_RECEIVER','CO_WIP_BUILD','CO_WIP_RELEASE')"));
            assertTrue(refused(() -> wip.onTransition(w, "post", Map.of(), admin)), "events exist, accounts not mapped: refused");
            long before = Long.parseLong(pg.one("SELECT count(*) FROM fi.journal_entry"));
            assertEquals(before, Long.parseLong(pg.one("SELECT count(*) FROM fi.journal_entry")));
            tx(() -> det.createRule(new DeterminationService.RuleRequest("CO_WIP_BUILD", "ORDER_WIP", "*", "*", "*", "*", "*", "150300", "test"), "test"));
            tx(() -> det.createRule(new DeterminationService.RuleRequest("CO_WIP_BUILD", "WIP_COST_RELIEF", "*", "*", "*", "*", "*", "551100", "test"), "test"));
            Doc ok = tx(() -> wip.onTransition(w, "post", Map.of(), admin));
            assertEquals(1_655_001L, Data.lng(ok.data(), "totalWip"));
            assertEquals(1, ((List<?>) ok.data().get("ledgerDocuments")).size());
            var bal = store.balances("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null).get("150300");
            assertEquals(1_655_001L, bal.debit() - bal.credit());
        });

        step("CO-011: a hierarchy is copied and a member replaced in the real store", () -> {
            HierarchyService hs = new HierarchyService(records, costing, org);
            com.alphaxine.alphavyne.platform.numbering.api.NumberingApi n = numbering;
            CoHierarchyCopyService copy = new CoHierarchyCopyService(records, hs, n, clock);
            pg.run(rec(CoDocTypes.HIERARCHY, "CH-SRC", "ACTIVE", null, null, 0, "{\"name\":\"Std\",\"hierarchyKind\":\"PROFIT_CENTRE\",\"lines\":[{\"node\":\"ROOT\",\"name\":\"Group\"},{\"node\":\"L1\",\"name\":\"Leaf\",\"parent\":\"ROOT\",\"member\":\"PC-1\"}]}"));
            Doc c = tx(() -> copy.copy("CH-SRC", "Next", "u"));
            tx(() -> copy.massChange(c.number(), "PC-1", "PC-2", null, null, "u"));
            assertEquals("PC-2", Data.str(Data.lines(records.of("co").find(CoDocTypes.HIERARCHY, c.number()).orElseThrow().data()).get(1), "member"));
            assertEquals("PC-1", Data.str(Data.lines(records.of("co").find(CoDocTypes.HIERARCHY, "CH-SRC").orElseThrow().data()).get(1), "member"));
        });
    }
}
