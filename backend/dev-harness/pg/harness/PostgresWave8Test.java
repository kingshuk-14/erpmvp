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
import com.alphaxine.alphavyne.co.api.CostRateApi;
import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.config.PsModuleConfig;
import com.alphaxine.alphavyne.sd.api.ProjectBillingApi;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Wave 8 WP-04: grade cost rates on the REAL stores and a REAL PostgreSQL: the COST_RATE reference kind and its co V2 CHECK constraints, rate lookup by work date, the grade gate on timesheet approval,
 * labour cost preview and booking into Controlling (ps V2 unique labour key), the HOURS and GOODS margin, and quote costing by grade. Nothing here posts to the ledger (the hash chain head is asserted).
 */
class PostgresWave8Test {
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

    @Test void wave8GradeCostRatesWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " wave 8 grade cost rate checks against real PostgreSQL");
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
        for (var k : new HcmModuleConfig.Keys().keys()) if (k.defaultValue() != null) config.values.put(k.key(), k.defaultValue());
        for (var k : new PsModuleConfig.Keys().keys()) if (k.defaultValue() != null) config.values.put(k.key(), k.defaultValue());
        for (var k : new com.alphaxine.alphavyne.co.internal.config.CoModuleConfig.Keys().keys()) if (k.defaultValue() != null) config.values.put(k.key(), k.defaultValue());
        var user = e.user;
        String customer = tx(() -> e.partner("CUSTOMER")), vendor = tx(() -> e.partner("VENDOR")), goods = tx(() -> e.material("Widget", "EA")), spare = tx(() -> e.material("Spare", "EA"));
        tx(() -> e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished goods")), user));
        for (String m : new String[] {goods, spare}) tx(() -> e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", m, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null));
        Doc po0 = tx(() -> e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"),
                List.of(ErpEnv.m("material", goods, "qty", 100L, "uom", "EA", "unitPrice", 4_000L), ErpEnv.m("material", spare, "qty", 100L, "uom", "EA", "unitPrice", 1_000L))));
        tx(() -> e.act("mm", MmDocTypes.PO, po0.number(), "release", user));
        Doc gr0 = tx(() -> e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po0.number(), "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", 100L), ErpEnv.m("poLine", 2L, "qty", 100L))));
        tx(() -> e.act("mm", MmDocTypes.GR, gr0.number(), "post", user));
        tx(() -> e.create("sd", SdDocTypes.CONDITION, ErpEnv.m("conditionType", "PRICE", "material", goods, "validFrom", "2026-01-01", "value", 10_000L), null));

        // ---- WP-04 ------------------------------------------------------------------------------------------------------------------------------
        Instant at = Instant.parse("2026-11-19T09:30:00Z");
        java.util.function.Function<Map<String, Object>, Doc> rawRate = data -> new Doc(0, "ref.COST_RATE", "RAW", null, "ACTIVE", null, null, null, 0, data, "u", at, "u", at, 0);
        step("the co V2 CHECK constraint refuses a cost rate that is not whole, non-negative, in a currency and dated; a good row and the real jsonb lookup work", () -> {
            Map<String, Object> ok = new LinkedHashMap<>(Map.of("grade", "G2", "costPerHour", 50_000L, "billPerHour", 120_000L, "currency", "INR", "validFrom", "2026-04-01", "validTo", "2026-11-17"));
            for (Map.Entry<String, Object> bad : List.<Map.Entry<String, Object>>of(Map.entry("costPerHour", -1L), Map.entry("currency", "inr"), Map.entry("validFrom", "April"), Map.entry("validTo", "2026-03-01"), Map.entry("grade", " "), Map.entry("billPerHour", -5L))) {
                Map<String, Object> m = new LinkedHashMap<>(ok); m.put(bad.getKey(), bad.getValue());
                assertThrows(RuntimeException.class, () -> tx(() -> records.of("co").insert(rawRate.apply(m))), "refused: " + bad.getKey());
            }
            Map<String, Object> noCost = new LinkedHashMap<>(ok); noCost.remove("costPerHour");
            assertThrows(RuntimeException.class, () -> tx(() -> records.of("co").insert(rawRate.apply(noCost))), "a rate without a cost");
            tx(() -> e.refs.create("co", CoDocTypes.COST_RATE, new ReferenceService.Change("G2-A", true, ok), user));
            tx(() -> e.refs.create("co", CoDocTypes.COST_RATE, new ReferenceService.Change("G2-B", true, Map.of("grade", "G2", "costPerHour", 60_000L, "billPerHour", 140_000L, "currency", "INR", "validFrom", "2026-11-18")), user));
            var r1 = tx(() -> e.costRates.rate("1000", "g2", LocalDate.parse("2026-11-17"))).orElseThrow();
            var r2 = tx(() -> e.costRates.rate("1000", "G2", LocalDate.parse("2026-11-18"))).orElseThrow();
            assertEquals(50_000L, r1.costPerHourMinor()); assertEquals(60_000L, r2.costPerHourMinor()); assertEquals(120_000L, r1.billPerHourMinor());
            assertTrue(tx(() -> e.costRates.rate("1000", "G2", LocalDate.parse("2026-03-31"))).isEmpty());
            tx(() -> e.refs.create("co", CoDocTypes.COST_RATE, new ReferenceService.Change("G2-C", true, Map.of("grade", "G2", "costPerHour", 1L, "currency", "INR", "validFrom", "2026-11-01")), user));
            assertTrue(assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.costRates.rate("1000", "G2", LocalDate.parse("2026-11-18")))).getMessage().contains("G2-B"), "overlap refused");
            tx(() -> e.refs.update("co", CoDocTypes.COST_RATE, "G2-C", new ReferenceService.Change("G2-C", false, null), user));
        });
        tx(() -> e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-PRJ", true, Map.of("name", "Projects", "activityRatePerHour", 0L, "profitCentre", "PC-1")), user));
        Doc[] prj = new Doc[1], anna = new Doc[1], sheet = new Doc[1];
        step("a project, an employee without a grade and a timesheet: approval is blocked, then the grade is set through a job change and the approval stamps it", () -> {
            prj[0] = tx(() -> e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "Implementation (demo)", "companyCode", "1000", "startDate", "2026-10-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ", "customer", customer),
                    List.of(ErpEnv.m("wbs", "1", "name", "Work"), ErpEnv.m("wbs", "1.1", "name", "Design", "parent", "1", "budget", 5_000_000L), ErpEnv.m("wbs", "1.2", "name", "Build", "parent", "1", "budget", 5_000_000L))));
            tx(() -> e.act("ps", PsDocTypes.PROJECT, prj[0].number(), "release", user));
            anna[0] = tx(() -> e.create("hcm", HcmDocTypes.EMPLOYEE, ErpEnv.m("name", "Anna (demo)", "companyCode", "1000", "costCentre", "CC-PRJ", "position", "Consultant", "employmentType", "PERMANENT", "joiningDate", "2025-04-01"), null));
            String p = prj[0].number();
            sheet[0] = tx(() -> e.create("hcm", HcmDocTypes.TIMESHEET, ErpEnv.m("employee", anna[0].number(), "weekStart", "2026-11-16"),
                    List.of(ErpEnv.m("date", "2026-11-16", "hours", 8L, "activity", p + "/1.1"), ErpEnv.m("date", "2026-11-17", "hours", "7.5", "activity", p + "/1.1"), ErpEnv.m("date", "2026-11-18", "hours", 8L, "activity", p + "/1.2"))));
            tx(() -> e.act("hcm", HcmDocTypes.TIMESHEET, sheet[0].number(), "submit", user));
            assertTrue(assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.act("hcm", HcmDocTypes.TIMESHEET, sheet[0].number(), "approve", user))).getMessage().contains("has no grade"));
            tx(() -> e.engine.transition("hcm", HcmDocTypes.EMPLOYEE, anna[0].number(), "changejob", ErpEnv.m("effectiveDate", "2026-11-19", "changeType", "OTHER", "grade", "G2"), user));
            Doc a = tx(() -> e.act("hcm", HcmDocTypes.TIMESHEET, sheet[0].number(), "approve", user));
            assertEquals("G2", Data.str(a.data(), "gradeAtApproval"));
            assertEquals("G2", tx(() -> e.labour.approvedHours(null, null, null)).get(0).grade());
        });
        step("the project labour cost is valued by work date at the grade rate (hand computed 400,000 + 375,000 + 480,000) and unrated hours are listed, not zeroed", () -> {
            Map<String, Object> pv = tx(() -> e.labourCost.preview(prj[0].number(), null, null));
            assertEquals(1_255_000L, ((Number) pv.get("bookableCost")).longValue());
            assertEquals(0L, ((Number) pv.get("unratedHoursMilli")).longValue());
            assertEquals(2_980_000L, ((Number) pv.get("bookableBillValue")).longValue());
        });
        step("billing, a subcontract cost and the HOURS margin on real PostgreSQL: 2,000,000 - 1,255,000 - 100,000 = 645,000; GOODS gives 1,900,000", () -> {
            tx(() -> e.projectBilling.issue(new ProjectBillingApi.Invoice("1000", LocalDate.of(2026, 11, 20), "INR", customer, 2_000_000L, 0L, prj[0].number(), null, "STAGE", null, "demo"), user));
            tx(() -> e.create("ps", PsDocTypes.COST, ErpEnv.m("project", prj[0].number(), "wbs", "1.1", "companyCode", "1000", "postingDate", "2026-11-10", "amount", 100_000L, "currency", "INR", "costElement", "Subcontract (demo)"), null));
            @SuppressWarnings("unchecked") Map<String, Object> row = ((List<Map<String, Object>>) tx(() -> e.profitability.analyse("1000", null, null, "project", null)).get("rows")).stream().filter(r -> prj[0].number().equals(r.get("key"))).findFirst().orElseThrow();
            assertEquals(645_000L, Data.lng(row, "margin")); assertEquals(1_255_000L, Data.lng(row, "labour"));
            config.values.put(CostRateApi.MARGIN_BASIS, "GOODS");
            @SuppressWarnings("unchecked") Map<String, Object> g = ((List<Map<String, Object>>) tx(() -> e.profitability.analyse("1000", null, null, "project", null)).get("rows")).stream().filter(r -> prj[0].number().equals(r.get("key"))).findFirst().orElseThrow();
            assertEquals(1_900_000L, Data.lng(g, "margin"));
            config.values.put(CostRateApi.MARGIN_BASIS, "HOURS");
        });
        step("booking: flag off refuses; on, it books 3 LABOUR costs into Controlling, is idempotent, the unique labourKey index refuses a duplicate posted key, and the ledger hash chain head is unchanged", () -> {
            String head = e.ledgerHead.get();
            assertThrows(PlatformException.Conflict.class, () -> tx(() -> e.labourCost.book(prj[0].number(), null, null, user)));
            config.values.put("ps.labour_cost.enabled", true);
            Map<String, Object> r = tx(() -> e.labourCost.book(prj[0].number(), null, null, user));
            assertEquals(1_255_000L, ((Number) r.get("bookedTotal")).longValue());
            assertEquals(head, e.ledgerHead.get());
            @SuppressWarnings("unchecked") List<Map<String, Object>> booked = (List<Map<String, Object>>) r.get("booked");
            long co = 0;
            for (Map<String, Object> b : booked) { long v = tx(() -> ((ErpEnv) e).costing.actualBySource((String) b.get("booking"))); co += v; }
            assertEquals(1_255_000L, co);
            assertTrue(((List<?>) tx(() -> e.labourCost.book(prj[0].number(), null, null, user)).get("booked")).isEmpty());
            Doc first = tx(() -> e.engine.get("ps", PsDocTypes.COST, (String) booked.get(0).get("booking"), user));
            assertThrows(RuntimeException.class, () -> tx(() -> records.of("ps").insert(new Doc(0, PsDocTypes.COST, "PC-DUP", "1000", "POSTED", null, first.docDate(), "INR", 1L, first.data(), "u", at, "u", at, 0))), "a second POSTED booking with the same labourKey");
            // reversal frees the key: the booking can be made again
            tx(() -> e.engine.transition("ps", PsDocTypes.COST, first.number(), "reverse", ErpEnv.m("reason", "test"), user));
            assertEquals(1, ((List<?>) tx(() -> e.labourCost.book(prj[0].number(), null, null, user)).get("booked")).size());
            assertEquals(head, e.ledgerHead.get());
        });
        step("quote costing by grade over real PostgreSQL: the cost input is the grade rate, not the cost of goods", () -> {
            tx(() -> e.refs.create("co", CoDocTypes.COST_RATE, new ReferenceService.Change("G3-A", true, Map.of("grade", "G3", "costPerHour", 5_000L, "currency", "INR", "validFrom", "2026-04-01")), user));
            for (long[] s : new long[][] {{10, 8_000}, {5, 6_000}}) {
                Doc o = tx(() -> e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", goods, "qty", s[0], "uom", "EA", "unitPrice", s[1]))));
                tx(() -> e.act("sd", SdDocTypes.ORDER, o.number(), "confirm", user));
                Doc dl = tx(() -> e.sdFlows.deliveryFromOrder(o.number(), null, null, user));
                tx(() -> e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", user));
                Doc b = tx(() -> e.sdFlows.billingFromDelivery(dl.number(), null, user));
                tx(() -> e.act("sd", SdDocTypes.BILLING, b.number(), "post", user));
            }
            assertEquals(4_000L, ((Number) tx(() -> e.costing.suggest(goods, customer, 10L, "INR")).get("unitCost")).longValue());
            Map<String, Object> g = tx(() -> e.costing.suggest(goods, customer, 10L, "INR", "G3", "1000"));
            assertEquals(5_000L, ((Number) g.get("unitCost")).longValue()); assertEquals("GRADE_COST_RATE", g.get("costBasis")); assertEquals(2, ((Number) g.get("samples")).intValue());
        });
        step("WP-07 unbilled revenue over real PostgreSQL: work 2,980,000 + 100,000 = 3,080,000 (booked labour not counted twice), billed 2,000,000, unbilled 1,080,000; the journal ties; the ledger head is unchanged", () -> {
            String head = e.ledgerHead.get();
            Map<String, Object> rep = tx(() -> e.wip.report("1000", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), prj[0].number(), user));
            @SuppressWarnings("unchecked") Map<String, Object> rec = (Map<String, Object>) ((Map<String, Object>) ((List<?>) rep.get("projects")).get(0)).get("reconciliation");
            assertEquals(3_080_000L, Data.lng(rec, "workValueToDate"));
            assertEquals(2_000_000L, Data.lng(rec, "billedInPeriod"));
            assertEquals(1_080_000L, Data.lng(rec, "unbilledAtPeriodEnd"));
            assertEquals(2_000_000L, Data.lng(rec, "billingControlVariance"), "the invoice was issued without a plan, so the plan side is empty");
            Map<String, Object> j = tx(() -> e.wip.journal("1000", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), prj[0].number(), null, null, null, user));
            assertEquals(1_080_000L, Data.lng(j, "total"));
            assertTrue(String.valueOf(j.get("content")).contains("Total,,,,1080000,1080000"));
            assertEquals(head, e.ledgerHead.get(), "nothing was posted");
        });
    }
}
