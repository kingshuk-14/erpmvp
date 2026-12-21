package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.fi.internal.service.FiPayRunHook;
import com.alphaxine.alphavyne.fi.internal.service.FxConverter;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.service.PaymentRunService;
import com.alphaxine.alphavyne.fi.internal.service.PostingService;
import com.alphaxine.alphavyne.fi.internal.service.SubledgerService;
import com.alphaxine.alphavyne.fi.internal.store.JdbcDeterminationStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcLedgerStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcSubledgerStore;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.config.MmConfigKeys;
import com.alphaxine.alphavyne.mm.internal.service.InvoiceService;
import com.alphaxine.alphavyne.mm.internal.service.MmHooks;
import com.alphaxine.alphavyne.mm.internal.service.MovementService;
import com.alphaxine.alphavyne.mm.internal.service.PurchaseRules;
import com.alphaxine.alphavyne.mm.internal.service.ReceivingService;
import com.alphaxine.alphavyne.mm.internal.service.StockService;
import com.alphaxine.alphavyne.p2p.P2pEnv;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkService;
import com.alphaxine.alphavyne.platform.events.internal.OutboxService;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingService;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.internal.DocEngineImpl;
import com.alphaxine.alphavyne.platform.records.internal.JdbcRecordStores;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import com.alphaxine.alphavyne.platform.workflow.api.WorkflowPermissions;
import com.alphaxine.alphavyne.platform.workflow.internal.WorkflowService;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.internal.service.SourcingService;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import com.alphaxine.alphavyne.wm.internal.service.WarehouseService;
import com.alphaxine.alphavyne.erp.ErpEnv;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Data;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.pm.internal.service.PredictiveService;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** MM-014 / CO-007 and the Controlling structures (distribution, activity-based costing, hierarchies) against real PostgreSQL with real transactions: a refused issue rolls stock, ledger and project back. */
class PostgresCoCostTest {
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

    @Test void materialsIssuesBookCostObjectsAndControllingStructuresWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " MM-014/CO-007 and CO structure checks against real PostgreSQL");
    }

    @SuppressWarnings("unchecked")
    void scenario() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate();
        Clock clock = Clock.fixed(Instant.parse("2026-11-19T09:30:00.123456789Z"), ZoneOffset.UTC);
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
        SubledgerService subledger = new SubledgerService(subStore, store, ledger, links, clock, det);
        tx(() -> ledger.bootstrapIfEmpty());
        tx(() -> det.seedDefaultsIfEmpty("system"));
        org.companies.put("1000", "INR");
        tx(() -> companies.enable(new CompanyService.EnableRequest("1000", null, null, 2026, null, null), "test"));

        ErpEnv e = new com.alphaxine.alphavyne.erp.SalesExtEnv(new ErpEnv.Parts(clock, audit, records, numbering, links, md, org, posting, subledger, new P2pEnv.FakeConfig()));
        e.ledgerBalance = a -> balance(store, a);
        // each engine call is its own database transaction, exactly as a controller call is
        var user = e.user;

        String vendor = tx(() -> e.partner("VENDOR"));
        String customer = tx(() -> e.partner("CUSTOMER"));
        String goods = tx(() -> e.material("Widget (pg o2c)", "EA"));
        tx(() -> e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished goods")), user));

        tx(() -> e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-PRJ", true, Map.of("name", "Projects (pg)", "activityRatePerHour", 0L, "profitCentre", "PC-1")), user));
        tx(() -> e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-MKT", true, Map.of("name", "Marketing (pg)", "activityRatePerHour", 0L, "profitCentre", "PC-1")), user));
        tx(() -> e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-A", true, Map.of("name", "A (pg)", "activityRatePerHour", 0L, "profitCentre", "PC-1")), user));
        tx(() -> e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-B", true, Map.of("name", "B (pg)", "activityRatePerHour", 0L, "profitCentre", "PC-2")), user));
        tx(() -> e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-POOL", true, Map.of("name", "Pool (pg)", "activityRatePerHour", 0L, "profitCentre", "PC-1")), user));
        tx(() -> e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", goods, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null));
        Doc mv0 = tx(() -> e.create("mm", MmDocTypes.MOVE, ErpEnv.m("movementType", "INITIAL_STOCK", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", goods, "qty", 100L, "unitPrice", 4_000L))));
        tx(() -> e.act("mm", MmDocTypes.MOVE, mv0.number(), "post", user));
        Doc[] prj = new Doc[1];

        step("an issue to a project books a project cost, a Controlling actual and the ledger in one real transaction", () -> {
            prj[0] = tx(() -> e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "Plant (pg 2)", "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-A"),
                    List.of(ErpEnv.m("wbs", "1", "name", "Civil", "budget", 50_000L), ErpEnv.m("wbs", "2", "name", "Tiny", "budget", 10_000L))));
            tx(() -> e.act("ps", PsDocTypes.PROJECT, prj[0].number(), "release", user));
            long consumption0 = balance(store, "510600");
            Doc draft = tx(() -> e.create("mm", MmDocTypes.MOVE, ErpEnv.m("movementType", "ISSUE_COST_OBJECT", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR", "costObject", prj[0].number(), "costObjectType", "PROJECT", "wbs", "1"), List.of(ErpEnv.m("material", goods, "qty", 5L))));
            Doc mv = tx(() -> e.act("mm", MmDocTypes.MOVE, draft.number(), "post", user));
            assertEquals(20_000L, Data.lng(mv.data(), "costBooked"));
            assertEquals(consumption0 + 20_000L, balance(store, "510600"), "the ledger moved");
            assertEquals(20_000L, Data.lng(tx(() -> e.projects.budgetVsActual(prj[0].number())), "totalActual"), "the project's actual cost includes the issue");
            assertEquals(20_000L, Data.lng(tx(() -> e.costing.actuals("1000", null, null, "CC-A")), "total"), "and so does the cost centre");
        });

        step("an issue beyond the WBS budget is refused and the stock, ledger and project are exactly as before (real rollback)", () -> {
            long stock0 = e.stock.available(goods, "1010"), ledger0 = balance(store, "510600"), actual0 = Data.lng(tx(() -> e.projects.budgetVsActual(prj[0].number())), "totalActual");
            Doc d = tx(() -> e.create("mm", MmDocTypes.MOVE, ErpEnv.m("movementType", "ISSUE_COST_OBJECT", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR", "costObject", prj[0].number(), "costObjectType", "PROJECT", "wbs", "2"), List.of(ErpEnv.m("material", goods, "qty", 5L))));
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.act("mm", MmDocTypes.MOVE, d.number(), "post", user)));
            assertEquals(stock0, e.stock.available(goods, "1010"), "stock unchanged");
            assertEquals(ledger0, balance(store, "510600"), "ledger unchanged");
            assertEquals(actual0, Data.lng(tx(() -> e.projects.budgetVsActual(prj[0].number())), "totalActual"), "project unchanged");
            assertEquals("DRAFT", tx(() -> e.engine.get("mm", MmDocTypes.MOVE, d.number(), user)).status(), "the movement is still a draft");
        });

        step("distribution cycle, activity-based costing run, hierarchy roll-up and costing run over JSONB", () -> {
            tx(() -> e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", "CC-POOL", "companyCode", "1000", "postingDate", "2026-11-10", "costElement", "SALARIES", "amount", 100_001L, "currency", "INR"), null));
            tx(() -> e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", "CC-POOL", "companyCode", "1000", "postingDate", "2026-11-12", "costElement", "RENT", "amount", 40_000L, "currency", "INR"), null));
            Doc cyc = tx(() -> e.create("co", CoDocTypes.CYCLE, ErpEnv.m("name", "Pool distribution (pg)", "senderCostCentre", "CC-POOL", "method", "DISTRIBUTION"), List.of(ErpEnv.m("receiverCostCentre", "CC-A", "weight", 3L), ErpEnv.m("receiverCostCentre", "CC-B", "weight", 1L))));
            Doc run = tx(() -> e.create("co", CoDocTypes.RUN, ErpEnv.m("companyCode", "1000", "cycle", cyc.number(), "period", "2026-11", "postingDate", "2026-11-30"), null));
            assertEquals(140_001L, tx(() -> e.act("co", CoDocTypes.RUN, run.number(), "execute", user)).amount());
            Map<String, Object> b = tx(() -> e.costing.actuals("1000", null, null, "CC-B"));
            Map<String, Long> els = new java.util.HashMap<>();
            for (Object o : (List<?>) b.get("rows")) els.put((String) ((Map<?, ?>) o).get("costElement"), ((Number) ((Map<?, ?>) o).get("amount")).longValue());
            assertEquals(25_000L, els.get("SALARIES")); assertEquals(10_000L, els.get("RENT"));
            // activity-based costing on a second pool
            tx(() -> e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-QA", true, Map.of("name", "QA (pg)", "activityRatePerHour", 0L, "profitCentre", "PC-1")), user));
            tx(() -> e.refs.create("co", CoDocTypes.ACTIVITY, new ReferenceService.Change("INSPECT", true, Map.of("name", "Inspection (pg)", "costCentre", "CC-QA", "driverUnit", "inspections")), user));
            tx(() -> e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", "CC-QA", "companyCode", "1000", "postingDate", "2026-11-10", "costElement", "SALARIES", "amount", 90_000L, "currency", "INR"), null));
            Doc abc = tx(() -> e.create("co", CoDocTypes.ABCRUN, ErpEnv.m("companyCode", "1000", "period", "2026-11", "postingDate", "2026-11-30"), List.of(ErpEnv.m("activity", "INSPECT", "costCentre", "CC-A", "costObject", "PUMP", "driverQty", 1L), ErpEnv.m("activity", "INSPECT", "costCentre", "CC-B", "costObject", "VALVE", "driverQty", 2L))));
            assertEquals(90_000L, Data.lng(tx(() -> e.act("co", CoDocTypes.ABCRUN, abc.number(), "execute", user)).data(), "charged"));
            Map<String, Object> rep = tx(() -> e.abc.costObjects("1000", java.time.LocalDate.parse("2026-11-01"), java.time.LocalDate.parse("2026-11-30")));
            assertEquals(90_000L, ((Number) rep.get("total")).longValue());
            tx(() -> e.act("co", CoDocTypes.ABCRUN, abc.number(), "reverse", user));
            assertEquals(90_000L, Data.lng(tx(() -> e.costing.actuals("1000", null, null, "CC-QA")), "total"), "the reversal restores the pool");
            // hierarchy roll-up reconciles to the actuals report
            Doc h = tx(() -> e.create("co", CoDocTypes.HIERARCHY, ErpEnv.m("name", "Hierarchy (pg)", "hierarchyKind", "COST_CENTRE"), List.of(ErpEnv.m("node", "ALL", "name", "All"), ErpEnv.m("node", "N1", "name", "A", "parent", "ALL", "member", "CC-A"), ErpEnv.m("node", "N2", "name", "B", "parent", "ALL", "member", "CC-B"))));
            Map<String, Object> ru = tx(() -> e.hierarchies.rollup(h, "1000", null, null));
            assertEquals(Data.lng(tx(() -> e.costing.actuals("1000", null, null, null)), "total"), ((Number) ru.get("total")).longValue());
        });
    }

    static long balance(JdbcLedgerStore store, String account) {
        return store.entries("1000").stream().flatMap(e -> e.lines().stream()).filter(l -> l.account().equals(account)).mapToLong(l -> l.debit() - l.credit()).sum();
    }
}
