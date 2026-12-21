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
import com.alphaxine.alphavyne.fi.internal.service.PostingLookupImpl;
import com.alphaxine.alphavyne.mm.internal.service.CostObjectIssuesImpl;
import com.alphaxine.alphavyne.ps.internal.service.LedgerReconciliationService;
import com.alphaxine.alphavyne.co.internal.service.DashboardLayoutService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** WP-14: the read-only PS-vs-FI reconciliation (real ledger postings, real posting_ref lookup) and published dashboard layouts (ref kind in JSONB) against real PostgreSQL. */
class PostgresWave14ReconTest {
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

    @Test void projectToLedgerReconciliationAndDashboardLayoutsWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " WP-14 reconciliation and layout checks against real PostgreSQL");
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
        LedgerReconciliationService recon = new LedgerReconciliationService(records, e.projects, new PostingLookupImpl(detStore, store), new CostObjectIssuesImpl(records));
        Doc[] prj = new Doc[1];

        step("two issues to a project reconcile to the ledger with zero variance and the report writes nothing", () -> {
            prj[0] = tx(() -> e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "Plant (pg 14)", "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ"),
                    List.of(ErpEnv.m("wbs", "1", "name", "Civil"), ErpEnv.m("wbs", "1.1", "name", "Found", "parent", "1", "budget", 50_000L), ErpEnv.m("wbs", "1.2", "name", "Walls", "parent", "1", "budget", 50_000L))));
            tx(() -> e.act("ps", PsDocTypes.PROJECT, prj[0].number(), "release", user));
            for (String w : new String[] {"1.1", "1.2"}) {
                Doc d = tx(() -> e.create("mm", MmDocTypes.MOVE, ErpEnv.m("movementType", "ISSUE_COST_OBJECT", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR", "costObject", prj[0].number(), "costObjectType", "PROJECT", "wbs", w), List.of(ErpEnv.m("material", goods, "qty", 5L))));
                tx(() -> e.act("mm", MmDocTypes.MOVE, d.number(), "post", user));
            }
            long entries0 = store.entries("1000").size();
            Map<String, Object> r = tx(() -> recon.report(prj[0].number()));
            assertEquals(40_000L, ((Number) r.get("psTotal")).longValue());
            assertEquals(40_000L, ((Number) r.get("ledgerTotal")).longValue());
            assertEquals(0L, ((Number) r.get("variance")).longValue());
            assertEquals(Boolean.TRUE, r.get("reconciled"));
            assertEquals(entries0, store.entries("1000").size(), "no posting from a report");
        });

        step("a project cost whose Controlling counterpart is gone and one that never reached the ledger are split (JSONB source lookups)", () -> {
            Doc cost = tx(() -> e.create("ps", PsDocTypes.COST, ErpEnv.m("project", prj[0].number(), "wbs", "1.1", "companyCode", "1000", "postingDate", "2026-11-19", "amount", 7_000L, "currency", "INR", "costElement", "SUBCONTRACT", "description", "hand booked (pg)"), null));
            Map<String, Object> r = tx(() -> recon.report(prj[0].number()));
            assertEquals(7_000L, ((Number) r.get("variance")).longValue());
            assertEquals(1, ((List<?>) r.get("unpostedInFi")).size());
            assertEquals(Boolean.TRUE, ((Map<String, Object>) r.get("split")).get("explained"));
            assertEquals(1, ((Number) tx(() -> recon.portfolio(List.of(prj[0]))).get("projectsToReview")).intValue());
            assertTrue(cost.number() != null);
        });

        step("a layout is published into the reference store, read back, and withdrawn; without the permission nothing is stored", () -> {
            DashboardLayoutService svc = new DashboardLayoutService(records, audit, clock);
            var pub = new Principal("u-pub", "pub", "Pub", Set.of("co.dashboard.publish"), Map.of());
            var none = new Principal("u-x", "x", "X", Set.of("co.dashboard.read"), Map.of());
            assertThrows(PlatformException.Forbidden.class, () -> tx(() -> svc.publish("FINANCE", "CLOSE_AND_RECONCILE", null, none)));
            assertEquals("DEFAULT", ((Map<?, ?>) ((List<?>) tx(() -> svc.layouts()).get("roles")).get(3)).get("source"));
            tx(() -> svc.publish("FINANCE", "CLOSE_AND_RECONCILE", null, pub));
            Map<?, ?> fin = (Map<?, ?>) ((List<?>) tx(() -> svc.layouts()).get("roles")).get(3);
            assertEquals("PUBLISHED", fin.get("source"));
            assertEquals("pub", fin.get("publishedBy"));
            tx(() -> svc.withdraw("FINANCE", pub));
            assertEquals("DEFAULT", ((Map<?, ?>) ((List<?>) tx(() -> svc.layouts()).get("roles")).get(3)).get("source"));
        });
    }

    static long balance(JdbcLedgerStore store, String account) {
        return store.entries("1000").stream().flatMap(e -> e.lines().stream()).filter(l -> l.account().equals(account)).mapToLong(l -> l.debit() - l.credit()).sum();
    }
}
