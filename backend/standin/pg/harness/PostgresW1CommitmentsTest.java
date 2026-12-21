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
import com.alphaxine.alphavyne.mm.api.MmW1;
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
import com.alphaxine.alphavyne.mm.api.PoTransmission;
import com.alphaxine.alphavyne.mm.internal.config.MmPoPdfConfigKeys;
import com.alphaxine.alphavyne.mm.internal.service.NoopPoTransmission;
import com.alphaxine.alphavyne.mm.internal.service.PoPdfService;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.erp.CommercialW1Env;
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
import com.alphaxine.alphavyne.co.api.CostRateApi;
import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.config.PsModuleConfig;
import com.alphaxine.alphavyne.sd.api.ProjectBillingApi;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Wave 8 WP-09 on the REAL stores and a REAL PostgreSQL (psql bridge): a purchase order with HSN/SAC and tax as entered in the mm jsonb record, released by an approver (releasedBy / releasedAt stored), the PDF rendered from the
 * rows read back (vendor from the real master data), the flag off refusal, the no-op send hook that leaves the row untouched, and a send through a channel that marks the row transmitted inside a transaction.
 */
/** Gap wave 1 integration on a REAL PostgreSQL: requisition and order lines charged to a cost centre or a project are open commitments (JSONB filters on kind, status and company) while mm.w1.line_cost_objects is on, a converted requisition is replaced by its order, receipts reduce them, off counts nothing. No migration. */
class PostgresW1CommitmentsTest {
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

    @Test void commitmentsOfRequisitionAndOrderLinesWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " wave W1 commitment checks against real PostgreSQL");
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
        P2pEnv.FakeConfig config = new P2pEnv.FakeConfig();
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
        ErpEnv.Parts parts = new ErpEnv.Parts(clock, audit, records, numbering, links, md, org, posting, subledger, config);

        CommercialW1Env e = CommercialW1Env.over(parts);
        e.ledgerBalance = a -> PostgresCloseTest.balance(store, a);
        var user = e.user;
        String vendor = tx(() -> e.partner("VENDOR")), goods = tx(() -> e.material("Widget", "EA"));
        tx(() -> e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished goods")), user));
        tx(() -> e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", goods, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null));
        tx(() -> e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-PRJ", true, Map.of("name", "Projects", "activityRatePerHour", 0L, "profitCentre", "PC-1")), user));
        var cc = new com.alphaxine.alphavyne.mm.internal.service.CostCentreCommitments(records, config);
        var prjApi = new com.alphaxine.alphavyne.mm.internal.service.ProjectCommitments(records, config);
        Map<String, Object> hdr = ErpEnv.m("companyCode", "1000", "plant", "1010", "docDate", "2026-11-19", "currency", "INR");
        Doc[] pr = new Doc[1], po = new Doc[1];
        String[] prj = new String[1];
        step("switch off: an approved requisition with a cost object is refused, nothing is committed", () -> {
            try { tx(() -> e.create("mm", MmDocTypes.PR, hdr, List.of(ErpEnv.m("material", goods, "qty", 10L, "uom", "EA", "estimatedPrice", 1_000L, "costObjectType", "COST_CENTER", "costObject", "CC-IT")))); throw new AssertionError("accepted"); }
            catch (PlatformException.Invalid ok) { /* expected */ }
            assertTrue(tx(() -> cc.openFor("1000")).isEmpty());
        });
        config.values.put(MmW1.CFG_LINE_COST_OBJECTS, true);
        step("switch on: an approved requisition line is a cost centre commitment at the estimated price", () -> {
            pr[0] = tx(() -> e.create("mm", MmDocTypes.PR, hdr, List.of(ErpEnv.m("material", goods, "qty", 10L, "uom", "EA", "estimatedPrice", 1_000L, "costObjectType", "COST_CENTER", "costObject", "CC-IT"))));
            assertTrue(tx(() -> cc.openFor("1000")).isEmpty(), "a draft requisition commits nothing");
            tx(() -> e.act("mm", MmDocTypes.PR, pr[0].number(), "approve", user));
            var open = tx(() -> cc.openFor("1000"));
            assertEquals(1, open.size()); assertEquals("PR", open.get(0).source()); assertEquals(10_000L, open.get(0).openValue());
            assertTrue(tx(() -> cc.openFor("2000")).isEmpty());
        });
        step("conversion replaces the requisition by the released order; a receipt reduces it", () -> {
            po[0] = tx(() -> e.purchasingFlows.createOrderFromRequisition(new com.alphaxine.alphavyne.mm.internal.service.PurchasingFlows.PoFromPr(pr[0].number(), vendor, Map.of(), null), user));
            assertTrue(tx(() -> cc.openFor("1000")).isEmpty(), "converted requisition and draft order");
            tx(() -> e.act("mm", MmDocTypes.PO, po[0].number(), "release", user));
            assertEquals(10_000L, tx(() -> cc.openFor("1000")).get(0).openValue());
            Doc gr = tx(() -> e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po[0].number(), "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", 4L))));
            tx(() -> e.act("mm", MmDocTypes.GR, gr.number(), "post", user));
            var open = tx(() -> cc.openFor("1000"));
            assertEquals(1, open.size()); assertEquals("PO", open.get(0).source()); assertEquals(6_000L, open.get(0).openValue());
        });
        step("projects: an approved requisition line on a WBS element is a project commitment, off counts nothing", () -> {
            Doc p = tx(() -> e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "Plant extension (demo)", "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ"), List.of(ErpEnv.m("wbs", "1", "name", "Civil", "budget", 50_000L))));
            prj[0] = p.number();
            tx(() -> e.act("ps", PsDocTypes.PROJECT, p.number(), "release", user));
            Doc r2 = tx(() -> e.create("mm", MmDocTypes.PR, hdr, List.of(ErpEnv.m("material", goods, "qty", 5L, "uom", "EA", "estimatedPrice", 2_000L, "costObjectType", "PROJECT", "costObject", p.number(), "wbs", "1"))));
            tx(() -> e.act("mm", MmDocTypes.PR, r2.number(), "approve", user));
            var c = tx(() -> prjApi.openFor(p.number()));
            assertEquals(1, c.size()); assertEquals("PR", c.get(0).source()); assertEquals(10_000L, c.get(0).openValue());
            config.values.put(MmW1.CFG_LINE_COST_OBJECTS, false);
            assertTrue(tx(() -> prjApi.openFor(p.number())).isEmpty());
            assertTrue(tx(() -> cc.openFor("1000")).stream().noneMatch(x -> "PR".equals(x.source())));
        });
        System.out.println("steps " + steps);
    }
}
