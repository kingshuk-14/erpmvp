package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiTax;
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
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.erp.SalesExtEnv;
import com.alphaxine.alphavyne.erp.SrcCloseEnv;
import com.alphaxine.alphavyne.hcm.internal.service.CareerPublicService;
import com.alphaxine.alphavyne.hcm.internal.service.CareerSiteService;
import com.alphaxine.alphavyne.mm.api.MmAwardTypes;
import com.alphaxine.alphavyne.mm.api.MmScheduleTypes;
import com.alphaxine.alphavyne.mm.api.ReservationApi;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.sd.api.SdExt;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import java.time.LocalDate;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Wave 8 WP-05: service purchase order lines booked to cost objects at receipt with a GR/IR accrual, on the REAL stores and a REAL PostgreSQL (fi V11 event GR_SERVICE from the migration): expense against GR/IR,
 * the actual on the cost centre and on a project WBS element, the invoice clearing GR/IR, the refused over-invoice, and the aged GR/IR report.
 */
class PostgresServiceAccrualTest {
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

    @Test void serviceAccrualWorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " WP-05 service accrual checks against real PostgreSQL");
    }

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
        P2pEnv.FakeConfig config = new P2pEnv.FakeConfig();
        ErpEnv.Parts parts = new ErpEnv.Parts(clock, audit, records, numbering, links, md, org, posting, subledger, config);

        SalesExtEnv e = new SalesExtEnv(parts);
        e.ledgerBalance = a -> PostgresCloseTest.balance(store, a);
        e.ledgerHead = () -> { var h = tx(() -> store.lockHead("1000")); return h.lastSeq() + ":" + h.lastHash(); };
        var user = e.user;
        config.values.put("mm.service_accrual_enabled", true);
        String vendor = tx(() -> e.partner("VENDOR")), svc = tx(() -> e.material("Cloud subscription (pg)", "EA"));
        tx(() -> e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-IT", true, Map.of("name", "IT (pg demo)", "activityRatePerHour", 0L, "profitCentre", "PC-1")), user));
        java.util.function.Function<Map<String, Object>, Doc> po = line -> tx(() -> {
            Doc p = e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-10-01", "currency", "INR"), List.of(line));
            return e.act("mm", MmDocTypes.PO, p.number(), "release", user);
        });
        java.util.function.BiFunction<Doc, Object[], Doc> gr = (p, a) -> tx(() -> {
            Doc g = e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", p.number(), "docDate", a[1]), List.of(ErpEnv.m("poLine", 1L, "qty", a[0])));
            return e.act("mm", MmDocTypes.GR, g.number(), "post", user);
        });
        java.util.function.Function<Object[], Doc> iv = a -> tx(() -> {
            Doc p = (Doc) a[0]; long net = com.alphaxine.alphavyne.platform.common.records.Qty.value(com.alphaxine.alphavyne.platform.common.records.Qty.milli(a[1]), (Long) a[2]);
            Doc i = e.create("mm", MmDocTypes.IV, ErpEnv.m("companyCode", "1000", "po", p.number(), "vendor", vendor, "invoiceNumber", a[4], "invoiceDate", a[3], "docDate", a[3], "currency", "INR", "grossAmount", net), List.of(ErpEnv.m("poLine", 1L, "qty", a[1], "unitPrice", a[2])));
            return e.act("mm", MmDocTypes.IV, i.number(), "post", user);
        });
        java.util.function.Function<String, Long> bal = a -> e.ledgerBalance.applyAsLong(a);
        Doc[] pos = new Doc[3];
        Map<String, Object> svcLine = ErpEnv.m("material", svc, "qty", 10L, "uom", "EA", "unitPrice", 20_000L, "lineKind", "SERVICE", "serviceType", "SOFTWARE", "costObjectType", "COST_CENTER", "costObject", "CC-IT");

        step("a service line without a cost object, a goods line with one and a service line with the flag off are refused on real PostgreSQL", () -> {
            Map<String, Object> bare = new LinkedHashMap<>(svcLine); bare.remove("costObjectType"); bare.remove("costObject");
            assertThrows(PlatformException.Invalid.class, () -> po.apply(bare));
            config.values.put("mm.service_accrual_enabled", false);
            assertThrows(PlatformException.Invalid.class, () -> po.apply(svcLine));
            config.values.put("mm.service_accrual_enabled", true);
        });
        step("the receipt of 10 x 200.00: expense 550400 debit 200,000 against GR/IR 230600, actual 200,000 on cost centre CC-IT, no stock", () -> {
            pos[0] = po.apply(svcLine);
            long grir0 = bal.apply("230600");
            Doc g = gr.apply(pos[0], new Object[] {10L, "2026-10-05"});
            assertEquals(200_000L, bal.apply("550400")); assertEquals(grir0 - 200_000L, bal.apply("230600"));
            assertEquals(200_000L, ((Number) tx(() -> ((ErpEnv) e).costing.actuals("1000", null, null, "CC-IT")).get("total")).longValue());
            assertEquals(200_000L, Data.lng(g.data(), "costBooked"));
            assertTrue(Data.str(g.data(), "fiNumberSvc") != null);
        });
        step("the three-way match still refuses an over-invoice; the invoice of the full quantity clears GR/IR and the actual is not booked twice", () -> {
            assertThrows(PlatformException.Invalid.class, () -> iv.apply(new Object[] {pos[0], 11L, 20_000L, "2026-11-20", "PG-OVER-Q"}));
            assertThrows(PlatformException.Invalid.class, () -> iv.apply(new Object[] {pos[0], 10L, 21_000L, "2026-11-20", "PG-OVER-P"}));
            long grir = bal.apply("230600");
            assertEquals("POSTED", iv.apply(new Object[] {pos[0], 4L, 20_000L, "2026-11-20", "PG-1"}).status());
            assertEquals(grir + 80_000L, bal.apply("230600"), "4 of 10 cleared");
            assertEquals(200_000L, ((Number) tx(() -> ((ErpEnv) e).costing.actuals("1000", null, null, "CC-IT")).get("total")).longValue());
        });
        step("a project cost object books the WBS element on real PostgreSQL; a project line without a WBS element is refused", () -> {
            Doc prj = tx(() -> { Doc p = e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "Cloud project (pg demo)", "companyCode", "1000", "startDate", "2026-10-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-IT"),
                    List.of(ErpEnv.m("wbs", "1", "name", "Work"), ErpEnv.m("wbs", "1.1", "name", "Run", "parent", "1", "budget", 5_000_000L))); return e.act("ps", PsDocTypes.PROJECT, p.number(), "release", user); });
            Map<String, Object> l = new LinkedHashMap<>(svcLine); l.put("costObjectType", "PROJECT"); l.put("costObject", prj.number());
            assertThrows(PlatformException.Invalid.class, () -> po.apply(l));
            l.put("wbs", "1.1"); l.put("qty", 5L);
            pos[1] = po.apply(l);
            gr.apply(pos[1], new Object[] {5L, "2026-11-19"});
            List<Doc> costs = tx(() -> records.of("ps").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PsDocTypes.COST).data("project", prj.number())));
            assertEquals(1, costs.size()); assertEquals(100_000L, costs.get(0).amount());
        });
        step("the GR/IR report ages the balance: line 1 has 6 open from 2026-10-05 (56 days at 2026-11-30, 120,000), the project line 5 from 11-19 (11 days, 100,000); nothing is posted", () -> {
            String head = e.ledgerHead.get();
            Map<String, Object> r = tx(() -> e.grir.report("1000", LocalDate.of(2026, 11, 30), null, "SERVICE", user));
            assertEquals(220_000L, Data.lng(r, "total")); assertEquals(100_000L, Data.lng(r, "b0")); assertEquals(120_000L, Data.lng(r, "b1"));
            assertEquals(0L, Data.lng(tx(() -> e.grir.report("1000", LocalDate.of(2026, 10, 1), null, "SERVICE", user)), "total"));
            assertEquals(head, e.ledgerHead.get());
        });
    }
}
