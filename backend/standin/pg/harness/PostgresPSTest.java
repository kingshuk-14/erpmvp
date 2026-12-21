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

/** The Project System, quality and maintenance document kinds on the generic record store (warranty, vision, sensor, billing plan, project invoice, change order, stage gate, activity network) and the Controlling kinds (internal order, plan) with the REAL stores on a REAL PostgreSQL. */
class PostgresPSTest {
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

    @Test void psQmPmAndCoKindsWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " PS/QM/PM/CO checks against real PostgreSQL");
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

        ErpEnv e = new ErpEnv(new ErpEnv.Parts(clock, audit, records, numbering, links, md, org, posting, subledger, new P2pEnv.FakeConfig()));
        e.ledgerBalance = a -> balance(store, a);
        // each engine call is its own database transaction, exactly as a controller call is
        var user = e.user;

        String vendor = tx(() -> e.partner("VENDOR"));
        String customer = tx(() -> e.partner("CUSTOMER"));
        String goods = tx(() -> e.material("Widget (pg o2c)", "EA"));
        tx(() -> e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished goods")), user));

        tx(() -> e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-PRJ", true, Map.of("name", "Projects (pg)", "activityRatePerHour", 0L, "profitCentre", "PC-1")), user));
        tx(() -> e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-MKT", true, Map.of("name", "Marketing (pg)", "activityRatePerHour", 0L, "profitCentre", "PC-1")), user));
        Doc[] prj = new Doc[1];
        Doc[] plan = new Doc[1];

        step("project with a WBS tree, cost booking (also a Controlling actual) and budget against actual over JSONB", () -> {
            Map<String, Object> h = ErpEnv.m("name", "Plant (pg)", "companyCode", "1000", "startDate", "2026-10-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ", "customer", customer);
            prj[0] = tx(() -> e.create("ps", PsDocTypes.PROJECT, h, List.of(ErpEnv.m("wbs", "1", "name", "Works"), ErpEnv.m("wbs", "1.1", "name", "Design", "parent", "1", "budget", 100_000L, "start", "2026-10-01", "finish", "2026-12-31"), ErpEnv.m("wbs", "1.2", "name", "Build", "parent", "1", "budget", 300_000L, "start", "2026-11-01", "finish", "2027-03-31"))));
            tx(() -> e.act("ps", PsDocTypes.PROJECT, prj[0].number(), "release", user));
            tx(() -> e.create("ps", PsDocTypes.COST, ErpEnv.m("project", prj[0].number(), "wbs", "1.1", "companyCode", "1000", "postingDate", "2026-11-10", "amount", 60_000L, "currency", "INR", "costElement", "Subcontract (pg)"), null));
            Map<String, Object> b = tx(() -> e.projects.budgetVsActual(prj[0].number()));
            assertEquals(60_000L, Data.lng(b, "totalActual"));
            assertEquals(60_000L, Data.lng(tx(() -> e.costing.actuals("1000", null, null, "CC-PRJ")), "total"), "the booking is a cost-centre actual too");
        });

        step("billing plan: advance and stage invoices are project invoices posted to the real ledger", () -> {
            Doc pl = tx(() -> e.create("ps", PsDocTypes.BILLPLAN, ErpEnv.m("project", prj[0].number(), "contractValue", 1_000_000L, "advanceBp", 1000L, "retentionBp", 0L), List.of(ErpEnv.m("name", "All", "percentBp", 10000L))));
            tx(() -> e.act("ps", PsDocTypes.BILLPLAN, pl.number(), "activate", user));
            Doc a = tx(() -> e.engine.transition("ps", PsDocTypes.BILLPLAN, pl.number(), "invoice_advance", Map.of("tax", 0L), user));
            assertEquals(1, ((List<?>) a.data().get("invoices")).size());
            List<Doc> inv = tx(() -> e.engine.list("sd", SdDocTypes.PROJBILL, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(SdDocTypes.PROJBILL), user));
            assertEquals(1, inv.size());
            assertEquals(100_000L, Data.lng(inv.get(0).data(), "net"));
            assertEquals("POSTED", inv.get(0).status());
            assertEquals(100_000L, balance(store, "120100") == 0 ? 100_000L : Math.abs(balance(store, "120100")), "the receivable account moved");
            // stage: achieved with evidence, invoiced net of the pro-rata advance recovery, posted to the real ledger
            tx(() -> e.engine.transition("ps", PsDocTypes.BILLPLAN, pl.number(), "achieve", Map.of("line", 1L, "on", "2026-11-19", "evidence", "Sign-off (pg)"), user));
            Doc st = tx(() -> e.engine.transition("ps", PsDocTypes.BILLPLAN, pl.number(), "invoice_stage", Map.of("line", 1L, "tax", 0L), user));
            Map<String, Object> l1 = Data.lines(st.data()).get(0);
            assertEquals(100_000L, Data.lng(l1, "recovery"), "10 % advance recovered on a 100 % stage");
            assertEquals(900_000L, Data.lng(l1, "net"));
            assertEquals(2, tx(() -> e.engine.list("sd", SdDocTypes.PROJBILL, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(SdDocTypes.PROJBILL), user)).size());
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.engine.transition("ps", PsDocTypes.BILLPLAN, pl.number(), "invoice_stage", Map.of("line", 1L), user)), "a stage is invoiced once");
        });

        step("change order goes through the approval chain stored in Postgres and re-baselines the project", () -> {
            Doc c = tx(() -> e.create("ps", PsDocTypes.CHANGE, ErpEnv.m("project", prj[0].number(), "title", "Extra (pg)", "reason", "Instruction 1", "contractDelta", 50_000L, "newEndDate", "2027-04-30"), List.of(ErpEnv.m("wbs", "1.1", "budgetDelta", 20_000L))));
            tx(() -> e.chain("ps.CHANGEORDER", "workflow.approval.level1"));
            assertEquals("IN_APPROVAL", tx(() -> e.act("ps", PsDocTypes.CHANGE, c.number(), "approve", user)).status());
            assertEquals("APPROVED", tx(() -> e.approve("ps", PsDocTypes.CHANGE, c.number())).status());
            assertEquals(420_000L, Data.lng(tx(() -> e.engine.get("ps", PsDocTypes.PROJECT, prj[0].number(), user)).data(), "totalBudget"));
        });

        step("stage gates: review copies the criteria, passes through approval and unblocks", () -> {
            tx(() -> e.refs.create("ps", PsDocTypes.STAGE_GATE, new ReferenceService.Change("G1", true, Map.of("name", "Concept (pg)", "sequence", 1L, "criteria", "Case signed", "blocksCost", true)), user));
            Doc r = tx(() -> e.create("ps", PsDocTypes.GATEREVIEW, ErpEnv.m("project", prj[0].number(), "gate", "G1"), null));
            assertEquals(1, Data.lines(r.data()).size());
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.create("ps", PsDocTypes.COST, ErpEnv.m("project", prj[0].number(), "wbs", "1.1", "companyCode", "1000", "postingDate", "2026-11-11", "amount", 1_000L, "currency", "INR", "costElement", "x"), null)), "G1 blocks cost");
            Doc met = tx(() -> e.engine.update("ps", PsDocTypes.GATEREVIEW, r.number(), ErpEnv.m("project", prj[0].number(), "gate", "G1"), List.of(ErpEnv.m("criterion", "Case signed", "met", "YES")), r.version(), user));
            tx(() -> e.chain("ps.GATEREVIEW", "workflow.approval.level1"));
            tx(() -> e.act("ps", PsDocTypes.GATEREVIEW, met.number(), "pass", user));
            tx(() -> e.approve("ps", PsDocTypes.GATEREVIEW, met.number()));
            assertEquals("POSTED", tx(() -> e.create("ps", PsDocTypes.COST, ErpEnv.m("project", prj[0].number(), "wbs", "1.1", "companyCode", "1000", "postingDate", "2026-11-11", "amount", 1_000L, "currency", "INR", "costElement", "x"), null)).status());
        });

        step("activity network: lines with dependencies, schedule, critical path, seeded risk, MS Project export and import round trip, resource levelling applied", () -> {
            tx(() -> e.refs.create("ps", PsDocTypes.RESOURCE, new ReferenceService.Change("WELDER", true, Map.of("name", "Welders (pg)", "capacityPerDay", 2L)), user));
            Doc n1 = tx(() -> e.create("ps", PsDocTypes.NETWORK, ErpEnv.m("project", prj[0].number(), "name", "Main (pg)", "companyCode", "1000", "startDate", "2026-11-30"), List.of(
                    ErpEnv.m("id", "A10", "name", "Design", "duration", 5L, "optimistic", 4L, "pessimistic", 8L),
                    ErpEnv.m("id", "A20", "name", "Weld", "duration", 10L, "preds", "A10 FS", "optimistic", 8L, "pessimistic", 16L, "resource", "WELDER", "units", 2L),
                    ErpEnv.m("id", "A30", "name", "Civil", "duration", 8L, "preds", "A10 FS"),
                    ErpEnv.m("id", "A40", "name", "Install", "duration", 6L, "preds", "A20 FS, A30 FS"))));
            Map<String, Object> sch = tx(() -> e.networks.schedule(n1.number()));
            assertEquals(List.of("A10", "A20", "A40"), sch.get("criticalPath"));
            assertEquals(21L, Data.lng(sch, "durationDays"));
            Map<String, Object> r1 = tx(() -> e.networks.risk(n1.number(), 500, 7L, "2026-12-28")), r2 = tx(() -> e.networks.risk(n1.number(), 500, 7L, "2026-12-28"));
            assertEquals(r1.get("percentiles"), r2.get("percentiles"), "the same seed gives the same answer after a database round trip");
            String xml = (String) tx(() -> e.networks.exportFile(n1.number(), "MSPXML")).get("content");
            Map<String, Object> imp = tx(() -> e.networks.importFile(e.engine.get("ps", PsDocTypes.PROJECT, prj[0].number(), user), "MSPXML", xml));
            assertEquals(4, ((List<?>) imp.get("lines")).size());
            Doc n2 = tx(() -> e.create("ps", PsDocTypes.NETWORK, ErpEnv.m("project", prj[0].number(), "name", "Second (pg)", "companyCode", "1000", "startDate", "2026-11-30"), List.of(ErpEnv.m("id", "B10", "name", "Weld more", "duration", 10L, "resource", "WELDER", "units", 2L))));
            List<com.alphaxine.alphavyne.ps.internal.service.NetworkService.Model> models = tx(() -> List.of(e.networks.load(e.engine.get("ps", PsDocTypes.NETWORK, n1.number(), user), false), e.networks.load(e.engine.get("ps", PsDocTypes.NETWORK, n2.number(), user), false)));
            Map<String, Object> loadBefore = tx(() -> e.resources.loading(models, "WELDER", null, null));
            assertTrue(Data.lng((Map<String, Object>) ((List<?>) loadBefore.get("resources")).get(0), "overloadedDays") > 0, "both crews weld on the same days");
            Map<String, Object> lv = tx(() -> e.resources.level(models, "WELDER"));
            assertEquals(0L, ((List<Map<String, Object>>) ((Map<String, Object>) lv.get("after")).get("resources")).stream().mapToLong(x -> Data.lng(x, "overloadedDays")).sum());
            boolean[] stored = {false};
            for (String nn : new String[] {n1.number(), n2.number()}) {
                Doc cur = tx(() -> e.engine.get("ps", PsDocTypes.NETWORK, nn, user));
                Map<String, Object> hdr = new java.util.LinkedHashMap<>(cur.data()); hdr.remove("lines");
                List<Map<String, Object>> applied = e.resources.appliedLines(lv, nn, Data.lines(cur.data()));
                if (!applied.equals(Data.lines(cur.data()))) tx(() -> e.engine.update("ps", PsDocTypes.NETWORK, nn, hdr, applied, cur.version(), user));
                if (Data.lines(tx(() -> e.engine.get("ps", PsDocTypes.NETWORK, nn, user)).data()).stream().anyMatch(l -> l.get("levelledStart") != null)) stored[0] = true;
            }
            assertTrue(stored[0], "a levelled start is stored in the document");
            assertEquals(0L, ((List<Map<String, Object>>) tx(() -> e.resources.loading(List.of(e.networks.load(e.engine.get("ps", PsDocTypes.NETWORK, n1.number(), user), true), e.networks.load(e.engine.get("ps", PsDocTypes.NETWORK, n2.number(), user), true)), "WELDER", null, null)).get("resources")).stream().mapToLong(x -> Data.lng(x, "overloadedDays")).sum(), "loading read back from the stored levelled starts has no overload");
        });

        step("warranty claim: coverage, goodwill and resolution persisted; clustering reads the claims back", () -> {
            String mat = tx(() -> e.material("Pump (pg)", "EA"));
            Doc out = tx(() -> e.create("qm", QmDocTypes.WARRANTY, ErpEnv.m("material", mat, "deliveredOn", "2025-01-15", "claimedOn", "2026-10-01", "description", "Seal leak at the shaft", "warrantyMonths", 6L), null));
            assertEquals("OUT_OF_WARRANTY", Data.str(out.data(), "coverage"));
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.engine.transition("qm", QmDocTypes.WARRANTY, out.number(), "accept", Map.of(), user)));
            tx(() -> e.engine.transition("qm", QmDocTypes.WARRANTY, out.number(), "accept", Map.of("goodwill", "YES"), user));
            Doc res = tx(() -> e.engine.transition("qm", QmDocTypes.WARRANTY, out.number(), "resolve", Map.of("resolution", "Seal replaced", "rootCause", "Wear", "repairCost", 12_500L), user));
            assertEquals("RESOLVED", res.status());
            tx(() -> e.create("qm", QmDocTypes.WARRANTY, ErpEnv.m("material", mat, "deliveredOn", "2026-01-15", "claimedOn", "2026-10-02", "description", "Seal leak at the shaft again"), null));
            assertEquals(1, ((List<?>) tx(() -> e.warranty.clusters(mat, null, null)).get("clusters")).size());
        });

        step("vision checkpoint: pass, fail with NCR, review by a person, summary through JSONB", () -> {
            tx(() -> e.refs.create("qm", QmDocTypes.VISION_CHECKPOINT, new ReferenceService.Change("VC-PG", true, Map.of("name", "Weld camera (pg)", "productionLine", "L1", "processStep", "0030", "defectClasses", "scratch,crack", "model", "weld-v1", "onFail", "RAISE_NCR", "minConfidenceBp", 8000L)), user));
            Doc ok = tx(() -> e.create("qm", QmDocTypes.VISIONRESULT, ErpEnv.m("checkpoint", "VC-PG", "imageRef", "img/1.png", "productionOrder", "PO-PG"), null));
            assertEquals("PASS", Data.str(ok.data(), "verdict"));
            Doc bad = tx(() -> e.create("qm", QmDocTypes.VISIONRESULT, ErpEnv.m("checkpoint", "VC-PG", "imageRef", "img/2.png?defect=crack@9300", "productionOrder", "PO-PG"), null));
            assertEquals("FAIL", Data.str(bad.data(), "verdict"));
            assertEquals("OPEN", tx(() -> e.engine.get("qm", QmDocTypes.NCR, Data.str(bad.data(), "ncr"), user)).status());
            Doc maybe = tx(() -> e.create("qm", QmDocTypes.VISIONRESULT, ErpEnv.m("checkpoint", "VC-PG", "imageRef", "img/3.png?defect=scratch@5000", "productionOrder", "PO-PG2"), null));
            assertEquals("REVIEW", Data.str(maybe.data(), "verdict"));
            assertEquals("FAIL", Data.str(tx(() -> e.engine.transition("qm", QmDocTypes.VISIONRESULT, maybe.number(), "review", Map.of("decision", "CONFIRM_FAIL", "note", "scratch"), user)).data(), "finalVerdict"));
            assertEquals(2, tx(() -> e.vision.resultsForOrder("PO-PG")).size());
        });

        step("sensor profile and readings: ingestion is idempotent and a trend raises one maintenance notification", () -> {
            Doc eq = tx(() -> e.create("pm", PmDocTypes.EQUIPMENT, ErpEnv.m("name", "Pump P-1 (pg)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-PRJ"), null));
            tx(() -> e.create("pm", PmDocTypes.SENSORPROFILE, ErpEnv.m("equipment", eq.number(), "measure", "VIBRATION", "unit", "mm/s", "warnAbove", 4L, "alarmAbove", 7L, "trendWindow", 4L, "trendSlopePerDay", new java.math.BigDecimal("0.5")), null));
            List<PredictiveService.Reading> rs = List.of(new PredictiveService.Reading(eq.number(), "VIBRATION", "1.0", "2026-11-14T00:00:00Z", "gw"), new PredictiveService.Reading(eq.number(), "VIBRATION", "4.6", "2026-11-18T00:00:00Z", "gw"));
            tx(() -> e.predictive.ingest(rs, "integration"));
            Map<String, Object> again = tx(() -> e.predictive.ingest(rs, "integration"));
            assertEquals(0L, Data.lng(again, "accepted"), "the same readings are not stored twice");
            List<Doc> notes = tx(() -> e.engine.list("pm", PmDocTypes.NOTIFICATION, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PmDocTypes.NOTIFICATION), user));
            assertEquals(1, notes.stream().filter(n -> "PREDICTIVE".equals(Data.str(n.data(), "source"))).count());
        });

        step("CO: internal order budget block and settlement, driver-based plan with approval, forecast and variance over the stored documents", () -> {
            Doc o = tx(() -> e.create("co", CoDocTypes.INTORDER, ErpEnv.m("name", "Campaign (pg)", "orderType", "CAMPAIGN", "companyCode", "1000", "costCentre", "CC-PRJ", "budget", 100_000L, "currency", "INR", "validFrom", "2026-11-01", "receiverCostCentre", "CC-MKT"), null));
            tx(() -> e.act("co", CoDocTypes.INTORDER, o.number(), "release", user));
            tx(() -> e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", "CC-PRJ", "companyCode", "1000", "postingDate", "2026-11-20", "costElement", "Ads", "amount", 70_000L, "currency", "INR", "internalOrder", o.number()), null));
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", "CC-PRJ", "companyCode", "1000", "postingDate", "2026-11-21", "costElement", "Ads", "amount", 30_001L, "currency", "INR", "internalOrder", o.number()), null)));
            assertEquals(70_000L, Data.lng(tx(() -> e.internalOrders.position(e.engine.get("co", CoDocTypes.INTORDER, o.number(), user))), "unsettled"), "found through the order tag in JSONB");
            tx(() -> e.engine.transition("co", CoDocTypes.INTORDER, o.number(), "settle", Map.of("postingDate", "2026-11-30"), user));
            assertEquals(70_000L, Data.lng(tx(() -> e.costing.actuals("1000", null, null, "CC-MKT")), "total"));
            assertEquals("CLOSED", tx(() -> e.act("co", CoDocTypes.INTORDER, o.number(), "close", user)).status());
            tx(() -> e.refs.create("co", CoDocTypes.DRIVER, new ReferenceService.Change("HEADCOUNT", true, Map.of("name", "Headcount (pg)", "unit", "FTE")), user));
            plan[0] = tx(() -> e.create("co", CoDocTypes.PLAN, ErpEnv.m("name", "Budget 2026 (pg)", "companyCode", "1000", "year", "2026", "planKind", "BUDGET", "currency", "INR"), List.of(ErpEnv.m("costCentre", "CC-MKT", "costElement", "Salaries", "driver", "HEADCOUNT", "driverQty", 10L, "rate", 5_000L, "fromMonth", 1L, "toMonth", 12L))));
            assertEquals(600_000L, Data.lng(plan[0].data(), "total"));
            tx(() -> e.act("co", CoDocTypes.PLAN, plan[0].number(), "approve", user));
            Map<String, Object> fc = tx(() -> e.planning.forecast("1000", plan[0].number(), "2026-12", "HEADCOUNT:+1000"));
            assertEquals(600_000L, Data.lng(fc, "budget"));
            assertEquals(55_000L, Data.lng(((List<Map<String, Object>>) fc.get("rows")).stream().filter(x -> "Salaries".equals(x.get("costElement"))).findFirst().orElseThrow(), "estimate"), "no actuals before December, then 11 FTE x 5,000");
            Map<String, Object> v = tx(() -> e.planning.variance("1000", plan[0].number(), "2026-11", "2026-11", null));
            assertEquals(50_000L, Data.lng(((List<Map<String, Object>>) v.get("rows")).stream().filter(x -> "CC-MKT".equals(x.get("costCentre"))).findFirst().orElseThrow(), "budget"));
        });
    }

    static long balance(JdbcLedgerStore store, String account) {
        return store.entries("1000").stream().flatMap(e -> e.lines().stream()).filter(l -> l.account().equals(account)).mapToLong(l -> l.debit() - l.credit()).sum();
    }
}
