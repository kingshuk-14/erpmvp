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
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** Order-to-cash (price, order with credit check, delivery with stock and COGS, billing, cash application, return and credit memo) with the REAL stores on a REAL PostgreSQL. */
class PostgresO2CTest {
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

    @Test void orderToCashWorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " order-to-cash checks against real PostgreSQL");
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

        ErpEnv e = new ErpEnv(new ErpEnv.Parts(clock, audit, records, numbering, links, md, org, posting, subledger, new P2pEnv.FakeConfig()));
        e.ledgerBalance = a -> balance(store, a);
        // each engine call is its own database transaction, exactly as a controller call is
        var user = e.user;

        String vendor = tx(() -> e.partner("VENDOR"));
        String customer = tx(() -> e.partner("CUSTOMER"));
        String goods = tx(() -> e.material("Widget (pg o2c)", "EA"));
        tx(() -> e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished goods")), user));
        String[] so = new String[1], dl = new String[1], bl = new String[1], rma = new String[1];

        step("stock is bought through PO and goods receipt, pricing conditions and a credit profile are configured", () -> {
            tx(() -> e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", goods, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null));
            Doc po = tx(() -> e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", goods, "qty", 100L, "uom", "EA", "unitPrice", 4_000L))));
            tx(() -> e.act("mm", MmDocTypes.PO, po.number(), "release", user));
            Doc gr = tx(() -> e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", 100L))));
            tx(() -> e.act("mm", MmDocTypes.GR, gr.number(), "post", user));
            assertEquals(400_000, balance(store, "140200"));
            tx(() -> e.create("sd", SdDocTypes.CONDITION, ErpEnv.m("conditionType", "PRICE", "validFrom", "2026-01-01", "value", 10_000L, "material", goods), null));
            tx(() -> e.create("sd", SdDocTypes.CONDITION, ErpEnv.m("conditionType", "DISCOUNT_PCT", "validFrom", "2026-01-01", "value", 1_000L, "material", goods, "customer", customer), null));
            tx(() -> e.refs.create("sd", SdDocTypes.CREDIT_PROFILE, new ReferenceService.Change(customer, true, Map.of("limit", 100_000L, "mode", "BLOCK")), user));
        });

        step("an order is priced with the customer discount and confirmed within the credit limit; the next one is blocked", () -> {
            Doc o = tx(() -> e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", goods, "qty", 10L, "uom", "EA"))));
            assertEquals(90_000, o.amount());
            so[0] = o.number();
            assertEquals("OK", tx(() -> e.act("sd", SdDocTypes.ORDER, so[0], "confirm", user)).data().get("creditStatus"));
            Doc o2 = tx(() -> e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", goods, "qty", 5L, "uom", "EA"))));
            Doc c = tx(() -> e.act("sd", SdDocTypes.ORDER, o2.number(), "confirm", user));
            assertEquals("BLOCKED", c.data().get("creditStatus"));
            assertTrue(assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.sdFlows.deliveryFromOrder(o2.number(), null, null, user))).getMessage().contains("credit block"));
        });

        step("goods issue moves stock, relieves inventory and books COGS in one transaction", () -> {
            Doc d = tx(() -> e.sdFlows.deliveryFromOrder(so[0], null, null, user));
            dl[0] = d.number();
            assertEquals("POSTED", tx(() -> e.act("sd", SdDocTypes.DELIVERY, dl[0], "post_gi", user)).status());
            assertEquals(90_000, e.stock.availableIn(goods, "1010", "0001"));
            assertEquals(40_000, balance(store, "510700"));
            assertEquals(360_000, balance(store, "140200"));
            assertEquals("DELIVERED", e.engine.get("sd", SdDocTypes.ORDER, so[0], user).status());
        });

        step("billing posts revenue, entered output tax and the receivable; the open item exists", () -> {
            Doc b = tx(() -> e.sdFlows.billingFromDelivery(dl[0], 1_620L, user));
            bl[0] = b.number();
            assertEquals("POSTED", tx(() -> e.act("sd", SdDocTypes.BILLING, bl[0], "post", user)).status());
            assertEquals(91_620, balance(store, "150100"));
            assertEquals(-90_000, balance(store, "410100"));
            assertEquals(-1_620, balance(store, "230100"));
            assertEquals(1, e.receivables.open("1000", customer).size());
        });

        step("a failed billing (cancel after a return was received) leaves the ledger untouched", () -> {
            Doc r = tx(() -> e.create("sd", SdDocTypes.RETURN, ErpEnv.m("companyCode", "1000", "billing", bl[0], "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-20", "reason", "damaged (demo)"), List.of(ErpEnv.m("billingLine", 1L, "qty", 3L))));
            rma[0] = r.number();
            tx(() -> e.act("sd", SdDocTypes.RETURN, rma[0], "receive", user));
            assertEquals(93_000, e.stock.availableIn(goods, "1010", "0001"));
            assertEquals(28_000, balance(store, "510700"));
            long entries = store.entries("1000").size();
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.engine.transition("sd", SdDocTypes.BILLING, bl[0], "cancel", Map.of("reason", "x"), user)));
            assertEquals(entries, store.entries("1000").size());
        });

        step("the credit memo and a receipt clear the invoice completely; open items are gone and the flow is linked", () -> {
            Doc cm = tx(() -> e.sdFlows.creditMemoFromReturn(rma[0], 486L, user));
            Doc cmp = tx(() -> e.act("sd", SdDocTypes.CREDIT_MEMO, cm.number(), "post", user));
            assertEquals(91_620 - 27_486, balance(store, "150100"));
            Doc rec = tx(() -> e.create("fi", "CUSTRECEIPT", ErpEnv.m("companyCode", "1000", "customer", customer, "postingDate", "2026-11-27", "currency", "INR", "amount", 64_134L), null));
            tx(() -> e.act("fi", "CUSTRECEIPT", rec.number(), "post", user));
            Doc applied = tx(() -> e.engine.transition("fi", "CUSTRECEIPT", rec.number(), "apply", Map.of("documents", e.engine.get("sd", SdDocTypes.BILLING, bl[0], user).data().get("fiNumber") + "," + cmp.data().get("fiNumber")), user));
            assertEquals(0L, Data.lng(applied.data(), "unapplied"));
            assertEquals(0, balance(store, "150100"));
            assertEquals(64_134, balance(store, "160200"));
            assertTrue(e.receivables.open("1000", customer).isEmpty());
            var flow = links.flow(new com.alphaxine.alphavyne.platform.documents.api.DocumentRef("SD_ORDER", so[0]), 200);
            assertTrue(flow.stream().anyMatch(x -> x.target().type().equals("SD_DELIVERY")));
            assertTrue(flow.stream().anyMatch(x -> x.target().type().equals("SD_BILLING")));
            assertTrue(flow.stream().anyMatch(x -> x.kind().name().equals("CLEARING")));
            assertTrue(store.entries("1000").stream().allMatch(en -> en.lines().stream().mapToLong(l -> l.debit()).sum() == en.lines().stream().mapToLong(l -> l.credit()).sum()), "every journal entry balances");
        });
        step("CRM lead-to-order on Postgres: scored lead, conversion, pipeline probability, win and hand-off to a sales order (opportunity prices)", () -> {
            tx(() -> e.refs.create("crm", "PIPELINE_STAGE", new ReferenceService.Change("NEG", true, Map.of("name", "Negotiation", "sequence", 4L, "probabilityBp", 7500L)), user));
            Doc lead = tx(() -> e.create("crm", "LEAD", ErpEnv.m("name", "Meera Shah", "source", "REFERRAL", "email", "meera@example.test", "phone", "+91 90000 11111", "organisation", "Shah Traders (demo)"), null));
            assertEquals(50L, Data.lng(lead.data(), "score"));
            Map<String, Object> conv = tx(() -> e.crm.convertLead(new com.alphaxine.alphavyne.crm.internal.service.CrmFlows.ConvertRequest(lead.number(), customer, null, "NEG", "INR", "2026-12-31"), user));
            String opp = (String) conv.get("opportunity");
            tx(() -> e.engine.update("crm", "OPPORTUNITY", opp, ErpEnv.m("name", "Shah widgets", "customer", customer, "lead", lead.number(), "stage", "NEG", "currency", "INR", "expectedClose", "2026-12-31"),
                    List.of(ErpEnv.m("material", goods, "qty", 2L, "uom", "EA", "unitPrice", 10_000L)), null, user));
            assertEquals(20_000, e.engine.get("crm", "OPPORTUNITY", opp, user).amount());
            assertEquals(15_000L, Data.lng(e.engine.get("crm", "OPPORTUNITY", opp, user).data(), "weightedAmount"));
            tx(() -> e.engine.transition("crm", "OPPORTUNITY", opp, "win", Map.of(), user));
            Map<String, Object> h = tx(() -> e.crm.handoff(new com.alphaxine.alphavyne.crm.internal.service.CrmFlows.HandoffRequest(opp, "ORDER", "1000", "1010", "0001", "INR", true), user));
            assertEquals(20_000, e.engine.get("sd", SdDocTypes.ORDER, (String) h.get("number"), user).amount());
            assertTrue(links.flow(new com.alphaxine.alphavyne.platform.documents.api.DocumentRef("CRM_LEAD", lead.number()), 50).stream().anyMatch(x -> x.target().type().equals("CRM_OPPORTUNITY")));
            Map<String, Object> c360 = e.crm.customer360(customer, "1000", user);
            assertEquals(1, ((List<?>) c360.get("opportunities")).size());
        });
        step("plan-to-produce on Postgres: MRP proposal, production order, issue, confirmation, receipt with inspection lots, settlement; WIP clears, variance and absorption book through determination rules", () -> {
            tx(() -> e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("RM", true, Map.of("name", "Raw")), user));
            tx(() -> e.refs.create("plm", "WORK_CENTRE", new ReferenceService.Change("WC1", true, Map.of("name", "Assembly (pg)", "plant", "1010", "costCentre", "CC-ASM")), user));
            tx(() -> e.refs.create("co", "CC_ASSIGNMENT", new ReferenceService.Change("CC-ASM", true, Map.of("name", "CC-ASM", "activityRatePerHour", 60_000L, "profitCentre", "PC-1")), user));
            String fg = tx(() -> e.material("Pump (pg pp)", "EA")), a = tx(() -> e.material("Housing (pg pp)", "EA")), b = tx(() -> e.material("Seal (pg pp)", "EA"));
            for (String[] m : new String[][] {{a, "1000"}, {b, "500"}}) {
                tx(() -> e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", m[0], "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), null));
                Doc mv = tx(() -> e.create("mm", MmDocTypes.MOVE, ErpEnv.m("movementType", "INITIAL_STOCK", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", m[0], "qty", 100L, "unitPrice", Long.parseLong(m[1])))));
                tx(() -> e.act("mm", MmDocTypes.MOVE, mv.number(), "post", user));
            }
            tx(() -> e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", fg, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG", "priceControl", "STANDARD", "standardPrice", 7_500L), null));
            Doc bom = tx(() -> e.create("plm", "BOM", ErpEnv.m("material", fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01", "baseQty", 10L, "uom", "EA"), List.of(ErpEnv.m("component", a, "qty", 20L, "uom", "EA"), ErpEnv.m("component", b, "qty", 10L, "uom", "EA"))));
            tx(() -> e.act("plm", "BOM", bom.number(), "release", user));
            Doc rt = tx(() -> e.create("plm", "ROUTING", ErpEnv.m("material", fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01"), List.of(ErpEnv.m("operation", 10L, "workCentre", "WC1", "description", "Assemble", "setupMinutes", 30L, "runMinutes", 2L))));
            tx(() -> e.act("plm", "ROUTING", rt.number(), "release", user));
            Doc est = tx(() -> e.create("co", "COSTESTIMATE", ErpEnv.m("material", fg, "companyCode", "1000", "plant", "1010", "costingDate", "2026-11-19", "currency", "INR"), null));
            tx(() -> e.act("co", "COSTESTIMATE", est.number(), "calculate", user));
            tx(() -> e.act("co", "COSTESTIMATE", est.number(), "release", user));
            tx(() -> e.act("qm", "INSPPLAN", e.create("qm", "INSPPLAN", ErpEnv.m("material", fg, "plant", "1010", "origin", "PRODUCTION", "sampleType", "ALL"), List.of(ErpEnv.m("characteristic", "Leak test", "type", "QUALITATIVE"))).number(), "activate", user));
            tx(() -> e.refs.create("pp", "MRP_PARAM", new ReferenceService.Change(fg, true, Map.of("name", "Pump (pg)", "safetyStock", 10L, "lotSize", 10L)), user));
            Doc run = tx(() -> e.mrp.run("1010", "1000", "0001", user));
            String planned = (String) ((Map<?, ?>) ((List<?>) run.data().get("planned")).get(0)).get("plannedOrder");
            Doc o = tx(() -> e.mrp.convert(planned, user));
            long fgBefore = balance(store, "140200");
            for (String[] act : new String[][] {{"release"}, {"issue"}}) tx(() -> e.engine.transition("pp", "PRODORDER", o.number(), act[0], Map.of(), user));
            tx(() -> e.engine.transition("pp", "PRODORDER", o.number(), "issue", Map.of("component", b, "qty", 2L), user));
            assertEquals(26_000, balance(store, "140300"));
            tx(() -> e.engine.transition("pp", "PRODORDER", o.number(), "confirm", Map.of("operation", 10L, "minutes", 48L), user));
            assertEquals(-48_000, balance(store, "510400"));
            tx(() -> e.engine.transition("pp", "PRODORDER", o.number(), "receive", Map.of("qty", 4L), user));
            Doc last = tx(() -> e.engine.transition("pp", "PRODORDER", o.number(), "receive", Map.of("qty", 6L), user));
            assertEquals(2, ((List<?>) last.data().get("inspectionLots")).size());
            assertEquals(75_000, balance(store, "140200") - fgBefore);
            tx(() -> e.engine.transition("pp", "PRODORDER", o.number(), "complete", Map.of(), user));
            Doc done = tx(() -> e.engine.transition("pp", "PRODORDER", o.number(), "settle", Map.of(), user));
            assertEquals("SETTLED", done.status());
            assertEquals(0, balance(store, "140300"));
            assertEquals(-1_000, balance(store, "510900"));
            assertEquals(-48_000L, ((Number) e.costing.actuals("1000", null, null, "CC-ASM").get("total")).longValue());
            // planning depth on Postgres: lead times, master schedule, shop calendar, labour limit, backward scheduling, sequencing over the stored JSONB documents
            e.p.config().values.put("pp.sched.default_hours_per_day", 1L);
            tx(() -> e.refs.update("pp", "MRP_PARAM", fg, new ReferenceService.Change(fg, true, Map.of("name", "Pump (pg)", "safetyStock", 10L, "lotSize", 10L, "leadTimeDays", 3L)), user));
            tx(() -> e.refs.create("pp", "SHOP_HOLIDAY", new ReferenceService.Change("1010-2026-11-23", true, Map.of("plant", "1010", "date", "2026-11-23", "name", "Holiday (pg)")), user));
            Doc mps = tx(() -> e.create("pp", "MPS", ErpEnv.m("plant", "1010", "title", "Build plan (pg)"), List.of(ErpEnv.m("material", fg, "date", "2026-12-01", "qty", 25L))));
            tx(() -> e.act("pp", "MPS", mps.number(), "release", user));
            Doc run2 = tx(() -> e.mrp.run("1010", "1000", "0001", user));
            Map<?, ?> pl = (Map<?, ?>) ((List<?>) run2.data().get("planned")).get(0);
            assertEquals("2026-12-01", pl.get("dueDate")); assertEquals("2026-11-26", pl.get("startDate"));
            assertEquals(1L, ((Number) run2.data().get("mpsLines")).longValue());
            tx(() -> e.act("pp", "MPS", mps.number(), "close", user));
            java.util.function.Function<String, Doc> mk = due -> tx(() -> e.create("pp", "PRODORDER", ErpEnv.m("material", fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 10L, "docDate", "2026-11-19", "currency", "INR", "dueDate", due), null));
            Doc q1 = mk.apply("2026-12-30"), q2 = mk.apply("2026-11-20"), q3 = mk.apply("2026-11-23");
            java.time.LocalDate fri = java.time.LocalDate.parse("2026-11-20");
            Doc s1 = tx(() -> e.scheduling.scheduleOrder(q1.number(), fri, "t"));
            Doc s2 = tx(() -> e.scheduling.scheduleOrder(q2.number(), fri, "t"));
            assertEquals("2026-11-20", s1.data().get("scheduledFinish")); assertEquals("2026-11-24", s2.data().get("scheduledFinish"), "Monday 23 November is a holiday");
            Doc bw = tx(() -> e.scheduling.scheduleOrderBackward(q3.number(), java.time.LocalDate.parse("2026-11-27"), "t"));
            assertEquals("BACKWARD", bw.data().get("scheduleMode")); assertEquals("2026-11-27", bw.data().get("scheduledFinish"));
            Map<String, Object> cmp = tx(() -> e.scheduling.compareRules("1010", fri));
            assertEquals("EDD", cmp.get("best"));
            tx(() -> e.scheduling.applySequence("1010", "EDD", fri, "t"));
            Doc a2 = tx(() -> e.engine.get("pp", "PRODORDER", q2.number(), user));
            assertEquals(1L, ((Number) a2.data().get("sequenceNo")).longValue()); assertEquals("EDD", a2.data().get("sequenceRule"));
            // change management on Postgres: baseline snapshot in JSONB, frozen release refused, request -> change -> implement with serial effectivity, comparison, variant configuration
            Doc blp = tx(() -> e.create("plm", "BASELINE", ErpEnv.m("title", "Freeze (pg)", "material", fg, "plant", "1010"), null));
            assertEquals("FROZEN", blp.status());
            assertTrue(((Map<?, ?>) tx(() -> e.engine.get("plm", "BASELINE", blp.number(), user)).data().get("snapshot")).containsKey("bom"));
            Doc pv2 = tx(() -> e.create("plm", "BOM", ErpEnv.m("material", fg, "plant", "1010", "version", "2", "validFrom", "2026-11-20", "baseQty", 10L, "uom", "EA"), List.of(ErpEnv.m("component", a, "qty", 30L, "uom", "EA"), ErpEnv.m("component", b, "qty", 10L, "uom", "EA"))));
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.act("plm", "BOM", pv2.number(), "release", user)));
            Doc pcr = tx(() -> e.create("plm", "CHANGEREQ", ErpEnv.m("title", "Housing (pg)", "material", fg, "plant", "1010", "reason", "Failures"), null));
            tx(() -> e.act("plm", "CHANGEREQ", pcr.number(), "submit", user)); tx(() -> e.act("plm", "CHANGEREQ", pcr.number(), "accept", user));
            Doc pch = tx(() -> e.plmDesign.convertRequest(pcr.number(), user));
            tx(() -> e.engine.update("plm", "CHANGE", pch.number(), ErpEnv.m("title", "Housing (pg)", "material", fg, "plant", "1010", "reason", "Failures", "request", pcr.number(), "targetBom", pv2.number(), "effectivityType", "SERIAL", "effectiveFrom", "1000"), null, pch.version(), user));
            tx(() -> e.act("plm", "CHANGE", pch.number(), "submit", user)); tx(() -> e.act("plm", "CHANGE", pch.number(), "approve", user));
            assertEquals("IMPLEMENTED", tx(() -> e.plmFlows.implement(pch.number(), user)).status());
            assertEquals("SUPERSEDED", tx(() -> e.engine.get("plm", "BASELINE", blp.number(), user)).status());
            assertEquals("2", tx(() -> e.plmDesign.bomFor(fg, "1010", "1500", null, java.time.LocalDate.parse("2026-11-25"))).get("version"));
            assertEquals("1", tx(() -> e.plmDesign.bomFor(fg, "1010", "900", null, java.time.LocalDate.parse("2026-11-25"))).get("version"));
            assertEquals(1, ((List<?>) tx(() -> e.plmDesign.compare(blp.number(), "CURRENT", user)).get("componentsChanged")).size());
            Doc pfam = tx(() -> e.create("plm", "VARFAMILY", ErpEnv.m("title", "Family (pg)", "baseMaterial", fg, "plant", "1010"), List.of(ErpEnv.m("characteristic", "Seal", "value", "Std", "action", "NONE"), ErpEnv.m("characteristic", "Seal", "value", "Alt", "action", "REMOVE", "replaces", b))));
            tx(() -> e.act("plm", "VARFAMILY", pfam.number(), "activate", user));
            assertEquals(1, ((List<?>) tx(() -> e.plmDesign.resolve(pfam.number(), Map.of("Seal", "Alt"), java.time.LocalDate.parse("2026-11-25"), user)).get("components")).size());
            assertTrue(store.entries("1000").stream().allMatch(en -> en.lines().stream().mapToLong(l -> l.debit()).sum() == en.lines().stream().mapToLong(l -> l.credit()).sum()), "every journal entry balances");
        });

        step("maintenance, projects and HCM on Postgres: notification to order, WBS budget with a blocked overrun released by the override holder, leave balance and overlap through JSONB filters", () -> {
            tx(() -> e.refs.create("co", "CC_ASSIGNMENT", new ReferenceService.Change("CC-OPS", true, Map.of("name", "Operations", "activityRatePerHour", 0L, "profitCentre", "PC-1")), user));
            tx(() -> e.refs.create("hcm", "LEAVE_TYPE", new ReferenceService.Change("ANNUAL", true, Map.of("name", "Annual (pg)", "annualDays", 18L)), user));
            Doc eq = tx(() -> e.create("pm", "EQUIPMENT", ErpEnv.m("name", "Pump (pg)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-OPS"), null));
            Doc not = tx(() -> e.create("pm", "NOTIFICATION", ErpEnv.m("equipment", eq.number(), "type", "BREAKDOWN", "description", "Noise (pg)", "priority", "HIGH"), null));
            Doc mo = tx(() -> e.pmFlows.orderFromNotification(not.number(), "0001", user));
            assertEquals("CREATED", mo.status());
            assertEquals("ORDERED", tx(() -> e.engine.get("pm", "NOTIFICATION", not.number(), user)).status());
            // PM planning on Postgres: functional locations, strategy packages, usage forecast over meter history, sensor roll-up
            Doc pmHall = tx(() -> e.create("pm", "FUNCLOC", ErpEnv.m("name", "Hall (pg)", "category", "BUILDING", "plant", "1010"), null));
            Doc pmLine = tx(() -> e.create("pm", "FUNCLOC", ErpEnv.m("name", "Line (pg)", "category", "PRODUCTION_LINE", "plant", "1010", "parent", pmHall.number()), null));
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.engine.update("pm", "FUNCLOC", pmHall.number(), ErpEnv.m("name", "Hall (pg)", "category", "BUILDING", "plant", "1010", "parent", pmLine.number()), List.of(), pmHall.version(), user)), "a location cannot be below its own child");
            Doc pmPress = tx(() -> e.create("pm", "EQUIPMENT", ErpEnv.m("name", "Press (pg)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-OPS", "functionalLocation", pmLine.number()), null));
            assertEquals(2L, ((Number) tx(() -> e.funcLocs.tree("1010")).get("locationCount")).longValue());
            Doc pmStrat = tx(() -> e.create("pm", "MAINTSTRATEGY", ErpEnv.m("title", "Press care (pg)", "basis", "DAYS"), List.of(ErpEnv.m("code", "1M", "name", "Monthly (pg)", "cycle", 30L, "checklist", "Oil; Leaks"), ErpEnv.m("code", "2M", "name", "Bimonthly (pg)", "cycle", 60L, "checklist", "Bearing"))));
            tx(() -> e.act("pm", "MAINTSTRATEGY", pmStrat.number(), "activate", user));
            tx(() -> e.create("pm", "MAINTPLAN", ErpEnv.m("equipment", pmPress.number(), "description", "Press care (pg)", "kind", "CALENDAR", "strategy", pmStrat.number(), "lastDoneDate", "2026-10-01"), null));
            String pmOrd = tx(() -> e.pmFlows.generateDue(java.time.LocalDate.parse("2026-11-19"), user)).get(0);
            Doc pmOrder = tx(() -> e.engine.get("pm", "MAINTORDER", pmOrd, user));
            assertEquals("Monthly (pg)", pmOrder.data().get("maintPackage"));
            assertEquals(2, ((List<?>) pmOrder.data().get("checklistItems")).size());
            Doc pmMotor = tx(() -> e.create("pm", "EQUIPMENT", ErpEnv.m("name", "Motor (pg)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-OPS"), null));
            tx(() -> e.engine.transition("pm", "EQUIPMENT", pmMotor.number(), "record_meter", ErpEnv.m("reading", 100L, "date", "2026-11-09"), user));
            tx(() -> e.engine.transition("pm", "EQUIPMENT", pmMotor.number(), "record_meter", ErpEnv.m("reading", 300L, "date", "2026-11-19"), user));
            Doc pmMeterPlan = tx(() -> e.create("pm", "MAINTPLAN", ErpEnv.m("equipment", pmMotor.number(), "description", "Overhaul (pg)", "kind", "METER", "intervalMeter", 500L, "lastDoneMeter", 0L), null));
            assertEquals(java.time.LocalDate.parse("2026-11-29"), tx(() -> e.maintenance.planning().forecastDue(pmMeterPlan, tx(() -> e.engine.get("pm", "EQUIPMENT", pmMotor.number(), user)))), "usage forecast from the meter history held in JSONB");
            assertEquals(1, tx(() -> e.maintenance.planning().preview(java.time.LocalDate.parse("2026-11-19"), 30)).stream().filter(r -> pmMotor.number().equals(r.get("equipment"))).count());
            tx(() -> e.create("pm", "SENSORPROFILE", ErpEnv.m("equipment", pmMotor.number(), "measure", "VIBRATION", "unit", "mm/s", "warnAbove", 4L, "alarmAbove", 7L), null));
            tx(() -> e.predictive.ingest(List.of(new com.alphaxine.alphavyne.pm.internal.service.PredictiveService.Reading(pmMotor.number(), "VIBRATION", "1", "2026-09-01T08:00:00Z", "pg"), new com.alphaxine.alphavyne.pm.internal.service.PredictiveService.Reading(pmMotor.number(), "VIBRATION", "3", "2026-09-01T12:00:00Z", "pg")), "pg"));
            assertEquals(1L, ((Number) tx(() -> e.sensorRollup.rollup("pg")).get("aggregatesWritten")).longValue());
            assertEquals(0L, ((Number) tx(() -> e.sensorRollup.rollup("pg")).get("aggregatesWritten")).longValue(), "idempotent on Postgres");
            assertEquals(2_000L, ((Number) tx(() -> e.sensorRollup.history(pmMotor.number(), "VIBRATION", null, null)).get(0).get("avg")).longValue());
            Doc prj = tx(() -> e.create("ps", "PROJECT", ErpEnv.m("name", "Extension (pg)", "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-OPS"),
                    List.of(ErpEnv.m("wbs", "1", "name", "Civil", "budget", 100_000L))));
            tx(() -> e.act("ps", "PROJECT", prj.number(), "release", user));
            Doc ok = tx(() -> e.engine.create("ps", "PSCOST", ErpEnv.m("project", prj.number(), "wbs", "1", "companyCode", "1000", "postingDate", "2026-11-19", "amount", 60_000L, "currency", "INR", "costElement", "Subcontract (pg)"), List.of(), user));
            Doc over = tx(() -> e.engine.create("ps", "PSCOST", ErpEnv.m("project", prj.number(), "wbs", "1", "companyCode", "1000", "postingDate", "2026-11-19", "amount", 50_000L, "currency", "INR", "costElement", "Subcontract (pg)"), List.of(), user));
            assertEquals("POSTED", ok.status());
            assertEquals("BLOCKED", over.status());
            assertEquals(60_000L, ((Number) tx(() -> e.projects.budgetVsActual(prj.number())).get("totalActual")).longValue());
            assertEquals("POSTED", tx(() -> e.act("ps", "PSCOST", over.number(), "release_overrun", user)).status());
            assertEquals(110_000L, ((Number) tx(() -> e.projects.budgetVsActual(prj.number())).get("totalActual")).longValue());
            Doc boss = tx(() -> e.create("hcm", "EMPLOYEE", ErpEnv.m("name", "Boss (pg)", "companyCode", "1000", "costCentre", "CC-OPS", "position", "Head", "employmentType", "PERMANENT", "joiningDate", "2025-01-01"), null));
            Doc emp = tx(() -> e.create("hcm", "EMPLOYEE", ErpEnv.m("name", "Staff (pg)", "companyCode", "1000", "costCentre", "CC-OPS", "position", "Staff", "employmentType", "PERMANENT", "joiningDate", "2025-04-01", "manager", boss.number()), null));
            assertThrows(PlatformException.Conflict.class, () -> tx(() -> e.engine.transition("hcm", "EMPLOYEE", boss.number(), "terminate", Map.of("lastDay", "2026-12-31"), user)), "an active report remains");
            Doc l1 = tx(() -> e.create("hcm", "LEAVEREQUEST", ErpEnv.m("employee", emp.number(), "leaveType", "ANNUAL", "fromDate", "2026-12-07", "toDate", "2026-12-11"), null));
            tx(() -> e.act("hcm", "LEAVEREQUEST", l1.number(), "submit", user));
            Doc l2 = tx(() -> e.create("hcm", "LEAVEREQUEST", ErpEnv.m("employee", emp.number(), "leaveType", "ANNUAL", "fromDate", "2026-12-10", "toDate", "2026-12-14"), null));
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.act("hcm", "LEAVEREQUEST", l2.number(), "submit", user)), "overlap found through the employee filter");
            assertEquals(2L, ((Number) tx(() -> e.people.orgChart("1000")).get("total")).longValue());
            @SuppressWarnings("unchecked") Map<String, Object> bal = ((List<Map<String, Object>>) tx(() -> e.people.leaveBalance(emp.number(), 2026)).get("rows")).get(0);
            assertEquals(5L, ((Number) bal.get("pending")).longValue());
        });

        step("HCM talent on Postgres: job history and goal tree through JSONB filters, compliance assignment is idempotent, an anonymous survey stores no user name", () -> {
            tx(() -> e.refs.create("hcm", "COURSE", new ReferenceService.Change("SAFETY", true, Map.of("name", "Safety (pg)", "delivery", "SELF_PACED", "certification", true, "validityMonths", 12L)), user));
            tx(() -> e.refs.create("hcm", "COMPLIANCE_RULE", new ReferenceService.Change("PG-SAFETY", true, Map.of("name", "All take safety (pg)", "course", "SAFETY", "dueDays", 30L, "warnDays", 30L)), user));
            Doc lead = tx(() -> e.create("hcm", "EMPLOYEE", ErpEnv.m("name", "Lead (pg)", "companyCode", "1000", "costCentre", "CC-OPS", "position", "Lead", "employmentType", "PERMANENT", "joiningDate", "2025-01-01", "userName", "lead-pg"), null));
            Doc dev = tx(() -> e.create("hcm", "EMPLOYEE", ErpEnv.m("name", "Dev (pg)", "companyCode", "1000", "costCentre", "CC-OPS", "position", "Dev", "employmentType", "PERMANENT", "joiningDate", "2025-02-01", "manager", lead.number()), null));
            tx(() -> e.engine.transition("hcm", "EMPLOYEE", dev.number(), "changejob", Map.of("effectiveDate", "2026-11-19", "changeType", "PROMOTION", "position", "Senior dev"), user));
            assertEquals(2, tx(() -> e.hcmCore.byField("JOBHISTORY", "employee", dev.number())).size(), "hire entry and promotion found through the employee filter");
            Doc g1 = tx(() -> e.create("hcm", "GOAL", ErpEnv.m("level", "COMPANY", "title", "Grow (pg)", "cycle", "2026"), null));
            tx(() -> e.act("hcm", "GOAL", g1.number(), "activate", user));
            Doc g2 = tx(() -> e.create("hcm", "GOAL", ErpEnv.m("level", "INDIVIDUAL", "employee", dev.number(), "title", "Ship (pg)", "cycle", "2026", "parentGoal", g1.number(), "weight", 100L), null));
            tx(() -> e.act("hcm", "GOAL", g2.number(), "activate", user));
            tx(() -> e.create("hcm", "CHECKIN", ErpEnv.m("goal", g2.number(), "checkinDate", "2026-11-19", "progress", 40L, "confidence", "ON_TRACK"), null));
            List<Map<String, Object>> tree = tx(() -> e.performance.goalTree("2026"));
            assertEquals(2, tree.size());
            assertEquals(0, new java.math.BigDecimal(String.valueOf(tree.get(0).get("alignedProgress"))).compareTo(java.math.BigDecimal.valueOf(40)), "parent shows the progress of the aligned goal");
            long created = ((Number) tx(() -> e.learning.assignByRule("system")).get("created")).longValue();
            assertTrue(created >= 2, "every active employee gets the course");
            assertEquals(0L, ((Number) tx(() -> e.learning.assignByRule("system")).get("created")).longValue(), "the second run creates nothing");
            Doc sv = tx(() -> e.create("hcm", "SURVEY", ErpEnv.m("title", "Pulse (pg)", "anonymous", true), List.of(ErpEnv.m("question", "Happy?", "qtype", "RATING"))));
            tx(() -> e.act("hcm", "SURVEY", sv.number(), "open", user));
            tx(() -> e.workforce.respond(sv.number(), List.of(ErpEnv.m("question", 1L, "rating", 4L)), new com.alphaxine.alphavyne.platform.security.Principal("u-lead", "lead-pg", "lead-pg", user.permissions(), user.scopes())));
            assertTrue(tx(() -> e.hcmCore.all("SURVEYRESP")).stream().allMatch(r -> "anonymous".equals(r.createdBy())), "no user name on an anonymous response");
        });
    }

    static long balance(JdbcLedgerStore store, String account) {
        return store.entries("1000").stream().flatMap(e -> e.lines().stream()).filter(l -> l.account().equals(account)).mapToLong(l -> l.debit() - l.credit()).sum();
    }
}
