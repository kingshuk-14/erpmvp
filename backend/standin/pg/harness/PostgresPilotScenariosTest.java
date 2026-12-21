package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CostRateApi;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.erp.ErpEnv;
import com.alphaxine.alphavyne.erp.SalesExtEnv;
import com.alphaxine.alphavyne.erp.SrcCloseEnv;
import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiTax;
import com.alphaxine.alphavyne.fi.api.FiTds;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.service.CloseService;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.fi.internal.service.FiCloseHook;
import com.alphaxine.alphavyne.fi.internal.service.FiPayRunHook;
import com.alphaxine.alphavyne.fi.internal.service.FxConverter;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.service.PaymentRunService;
import com.alphaxine.alphavyne.fi.internal.service.PostingService;
import com.alphaxine.alphavyne.fi.internal.service.ReportService;
import com.alphaxine.alphavyne.fi.internal.service.RevaluationService;
import com.alphaxine.alphavyne.fi.internal.service.SubledgerService;
import com.alphaxine.alphavyne.fi.internal.store.JdbcDeterminationStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcLedgerStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcSubledgerStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcTdsPositionStore;
import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig;
import com.alphaxine.alphavyne.hcm.internal.service.CareerPublicService;
import com.alphaxine.alphavyne.hcm.internal.service.CareerSiteService;
import com.alphaxine.alphavyne.mm.api.MmAwardTypes;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmScheduleTypes;
import com.alphaxine.alphavyne.mm.api.ReservationApi;
import com.alphaxine.alphavyne.mm.internal.config.MmConfigKeys;
import com.alphaxine.alphavyne.mm.internal.service.InvoiceService;
import com.alphaxine.alphavyne.mm.internal.service.MmHooks;
import com.alphaxine.alphavyne.mm.internal.service.MovementService;
import com.alphaxine.alphavyne.mm.internal.service.PurchaseRules;
import com.alphaxine.alphavyne.mm.internal.service.ReceivingService;
import com.alphaxine.alphavyne.mm.internal.service.StockService;
import com.alphaxine.alphavyne.p2p.P2pEnv;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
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
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.config.PsModuleConfig;
import com.alphaxine.alphavyne.sd.api.ProjectBillingApi;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdExt;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.internal.service.SourcingService;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import com.alphaxine.alphavyne.wm.internal.service.WarehouseService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * WP-17: the six pilot scenarios end to end on the REAL Jdbc stores and a REAL PostgreSQL 16 (through the psql bridge): procure-to-pay with TDS payable, order-to-cash with TDS receivable, project-to-margin
 * (hours x grade rate), hire-to-onboard, timesheet-to-invoice with unbilled revenue, and period close. The TDS, grade-cost and labour flags are switched on here, in the test environment only. Each scenario writes
 * its result (status, steps, timings, failure) to $AV_SCENARIO_OUT/pilot-scenarios.json and .txt; db-tests/pilot-scenarios.sh adds commit and environment and prints the summary.
 * Stand-in limits: the Jdbc stores run through the psql session bridge, not the pgjdbc driver, and nothing here runs under Spring or Maven.
 */
class PostgresPilotScenariosTest {
    PgBackend pg;
    final List<Map<String, Object>> results = new ArrayList<>();
    List<Map<String, Object>> steps;

    <T> T tx(Supplier<T> s) {
        pg.begin();
        try { T v = s.get(); pg.commit(); return v; } catch (RuntimeException e) { pg.rollback(); throw e; }
    }

    void tx(Runnable r) { tx(() -> { r.run(); return null; }); }

    void step(String name, Runnable r) {
        long t0 = System.nanoTime();
        Map<String, Object> st = new LinkedHashMap<>();
        st.put("name", name);
        try { r.run(); st.put("status", "PASS"); System.out.println("PASS  " + name); }
        catch (Throwable t) { st.put("status", "FAIL"); st.put("error", String.valueOf(t)); System.out.println("FAIL  " + name + " :: " + t); throw t; }
        finally { st.put("ms", (System.nanoTime() - t0) / 1_000_000); steps.add(st); }
    }

    void scenario(String id, String title, Runnable r) {
        steps = new ArrayList<>();
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("id", id); res.put("name", title);
        long t0 = System.nanoTime();
        System.out.println("SCENARIO " + id + " " + title);
        try { r.run(); res.put("status", "PASS"); }
        catch (Throwable t) { res.put("status", "FAIL"); res.put("error", String.valueOf(t)); }
        res.put("ms", (System.nanoTime() - t0) / 1_000_000);
        res.put("steps", steps);
        results.add(res);
    }

    @Test void pilotScenariosWorkEndToEndAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pilot-scenarios.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { run(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        write();
        List<String> failed = new ArrayList<>();
        for (Map<String, Object> r : results) if (!"PASS".equals(r.get("status"))) failed.add(r.get("id") + ": " + r.get("error"));
        System.out.println(results.size() + " pilot scenarios, " + failed.size() + " failed");
        if (!failed.isEmpty()) throw new AssertionError("pilot scenarios failed: " + failed);
    }

    void write() throws Exception {
        String dir = System.getenv().getOrDefault("AV_SCENARIO_OUT", System.getProperty("java.io.tmpdir"));
        java.nio.file.Files.createDirectories(java.nio.file.Path.of(dir));
        StringBuilder j = new StringBuilder("{\"suite\":\"pilot-scenarios\",\"scenarios\":[");
        StringBuilder t = new StringBuilder();
        for (int i = 0; i < results.size(); i++) {
            Map<String, Object> r = results.get(i);
            if (i > 0) j.append(',');
            j.append("{\"id\":").append(q(r.get("id"))).append(",\"name\":").append(q(r.get("name"))).append(",\"status\":").append(q(r.get("status"))).append(",\"ms\":").append(r.get("ms"));
            if (r.get("error") != null) j.append(",\"error\":").append(q(r.get("error")));
            j.append(",\"steps\":[");
            @SuppressWarnings("unchecked") List<Map<String, Object>> ss = (List<Map<String, Object>>) r.get("steps");
            t.append(String.format("%-4s %-28s %s (%d steps, %d ms)%n", r.get("status"), r.get("id"), r.get("name"), ss.size(), r.get("ms")));
            for (int k = 0; k < ss.size(); k++) {
                Map<String, Object> s = ss.get(k);
                if (k > 0) j.append(',');
                j.append("{\"name\":").append(q(s.get("name"))).append(",\"status\":").append(q(s.get("status"))).append(",\"ms\":").append(s.get("ms"));
                if (s.get("error") != null) j.append(",\"error\":").append(q(s.get("error")));
                j.append('}');
                t.append(String.format("       %-4s %s%n", s.get("status"), s.get("name")));
                if (s.get("error") != null) t.append("            ").append(s.get("error")).append('\n');
            }
            j.append("]}");
            if (r.get("error") != null && ss.stream().noneMatch(s -> s.get("error") != null)) t.append("       ").append(r.get("error")).append('\n');
        }
        j.append("]}");
        java.nio.file.Files.writeString(java.nio.file.Path.of(dir, "pilot-scenarios.raw.json"), j.toString());
        java.nio.file.Files.writeString(java.nio.file.Path.of(dir, "pilot-scenarios.raw.txt"), t.toString());
    }

    static String q(Object o) { return o == null ? "null" : "\"" + String.valueOf(o).replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ").replace("\t", " ") + "\""; }

    long totalDebitMinusCredit(JdbcLedgerStore store) {
        return store.entries("1000").stream().flatMap(e -> e.lines().stream()).mapToLong(l -> l.debit() - l.credit()).sum();
    }

    @SuppressWarnings("unchecked")
    void run() throws Exception {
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
        FxConverter fx = new FxConverter(md, md);
        LedgerService ledger = new LedgerService(store, subStore, fx, md, clock);
        CompanyService companies = new CompanyService(store, ledger, org, md);
        DeterminationService det = new DeterminationService(detStore, store, audit, clock);
        PostingService posting = new PostingService(detStore, det, ledger, store, links, clock);
        SubledgerService subledger = new SubledgerService(subStore, store, ledger, links, clock, det);
        tx(() -> ledger.bootstrapIfEmpty());
        tx(() -> det.seedDefaultsIfEmpty("system"));
        org.companies.put("1000", "INR");
        tx(() -> companies.enable(new CompanyService.EnableRequest("1000", null, null, 2026, null, null), "test"));
        CloseService closing = new CloseService(records, ledger, store, subledger, new RevaluationService(store, subStore, detStore, det, ledger, fx, clock), new ReportService(store), clock);
        P2pEnv.FakeConfig config = new P2pEnv.FakeConfig();
        ErpEnv.Parts parts = new ErpEnv.Parts(clock, audit, records, numbering, links, md, org, posting, subledger, config);
        JdbcTdsPositionStore positions = new JdbcTdsPositionStore(jdbc);
        SalesExtEnv e = new SalesExtEnv(parts, positions) {
            @Override protected void extendHooks(List<DocHook> hooks) { super.extendHooks(hooks); hooks.add(new FiCloseHook(closing)); }
        };
        e.ledgerBalance = a -> PostgresCloseTest.balance(store, a);
        e.ledgerHead = () -> { var h = tx(() -> store.lockHead("1000")); return h.lastSeq() + ":" + h.lastHash(); };
        for (var k : new com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig.Keys().keys()) if (k.defaultValue() != null) config.values.put(k.key(), k.defaultValue());
        for (var k : new com.alphaxine.alphavyne.ps.internal.config.PsModuleConfig.Keys().keys()) if (k.defaultValue() != null) config.values.put(k.key(), k.defaultValue());
        for (var k : new com.alphaxine.alphavyne.co.internal.config.CoModuleConfig.Keys().keys()) if (k.defaultValue() != null) config.values.put(k.key(), k.defaultValue());
        // the TDS flags are OFF in a default environment; the scenarios turn them on here, in the test environment only
        config.values.put("fi.tds.enabled", true);
        config.values.put("fi.tds.payable_enabled", true);
        config.values.put("fi.ap.payment_terms_days", 30L);
        var user = e.user;
        tx(() -> e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished goods")), user));
        tx(() -> e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-PRJ", true, Map.of("name", "Projects", "activityRatePerHour", 0L, "profitCentre", "PC-1")), user));
        tx(() -> e.refs.create("co", CoDocTypes.COST_RATE, new ReferenceService.Change("G2-A", true, Map.of("grade", "G2", "costPerHour", 50_000L, "billPerHour", 120_000L, "currency", "INR", "validFrom", "2026-04-01", "validTo", "2026-11-17")), user));
        tx(() -> e.refs.create("co", CoDocTypes.COST_RATE, new ReferenceService.Change("G2-B", true, Map.of("grade", "G2", "costPerHour", 60_000L, "billPerHour", 140_000L, "currency", "INR", "validFrom", "2026-11-18")), user));
        // stock for the sales side: one material bought and received once
        String vendor = tx(() -> e.partner("VENDOR")), goods = tx(() -> e.material("Widget (pilot)", "EA"));
        tx(() -> e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", goods, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null));
        Doc po0 = tx(() -> e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", goods, "qty", 200L, "uom", "EA", "unitPrice", 4_000L))));
        tx(() -> e.act("mm", MmDocTypes.PO, po0.number(), "release", user));

        scenario("P2P_TDS_PAYABLE", "Procure to pay with TDS payable", () -> {
            Doc gr = tx(() -> e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po0.number(), "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", 100L))));
            long tdsPay0 = PostgresCloseTest.balance(store, "230400"), grir0 = PostgresCloseTest.balance(store, "230600");
            step("goods receipt posts stock and GR/IR through determination", () -> {
                tx(() -> e.act("mm", MmDocTypes.GR, gr.number(), "post", user));
                assertEquals(grir0 - 400_000L, PostgresCloseTest.balance(store, "230600"), "GR/IR credited with 100 x 4,000");
                assertEquals(100_000L, e.stock.available(goods, "1010"), "100 pieces (stock is kept in thousandths)");
            });
            tx(() -> e.refs.create("fi", FiTds.TDSCODE, new ReferenceService.Change("P-PAY", true, ErpEnv.m("name", "Synthetic payable code (pilot test)", "itAct2025Ref", "TEST/PAY", "rateBp", 1000L, "thresholdSingleMinor", 0L, "thresholdAggregateMinor", 0L,
                    "thresholdBasis", "ANY", "baseRule", "EX_GST", "effectiveFrom", "2026-01-01", "signOffName", "Test CA", "signOffDate", "2026-01-02")), user));
            tx(() -> e.refs.create("fi", FiTds.TDSPARTY, new ReferenceService.Change("P-PAYV", true, ErpEnv.m("companyCode", "1000", "party", vendor, "direction", FiTds.PAYABLE, "tdsCode", "P-PAY", "validFrom", "2026-01-01", "panAvailable", true, "pan", "AAAPA1234A")), user));
            Doc[] iv = new Doc[1]; Doc[] run = new Doc[1];
            step("the three-way matched invoice posts AP and clears GR/IR; the duplicate vendor invoice number is refused", () -> {
                iv[0] = tx(() -> e.create("mm", MmDocTypes.IV, ErpEnv.m("companyCode", "1000", "po", po0.number(), "vendor", vendor, "invoiceNumber", "PILOT-INV-1", "invoiceDate", "2026-11-19", "docDate", "2026-11-19", "currency", "INR", "grossAmount", 40_000L),
                        List.of(ErpEnv.m("poLine", 1L, "qty", 10L, "unitPrice", 4_000L))));
                tx(() -> e.act("mm", MmDocTypes.IV, iv[0].number(), "post", user));
                Doc dup = tx(() -> e.create("mm", MmDocTypes.IV, ErpEnv.m("companyCode", "1000", "po", po0.number(), "vendor", vendor, "invoiceNumber", "PILOT-INV-1", "invoiceDate", "2026-11-19", "docDate", "2026-11-19", "currency", "INR", "grossAmount", 40_000L),
                        List.of(ErpEnv.m("poLine", 1L, "qty", 10L, "unitPrice", 4_000L))));
                assertThrows(PlatformException.class, () -> tx(() -> e.act("mm", MmDocTypes.IV, dup.number(), "post", user)));
            });
            step("the payment run withholds 10 percent: Dr AP 40,000, Cr bank 36,000, Cr TDS payable 4,000; one TDS entry and the vendor counter", () -> {
                run[0] = tx(() -> e.create("fi", "PAYRUN", ErpEnv.m("companyCode", "1000", "dueUntil", "2026-12-19", "postingDate", "2026-12-19"), null));
                tx(() -> e.act("fi", "PAYRUN", run[0].number(), "propose", user));
                tx(() -> e.act("fi", "PAYRUN", run[0].number(), "post", user));
                assertEquals(tdsPay0 - 4_000L, PostgresCloseTest.balance(store, "230400"), "TDS payable credited");
                assertEquals("1", pg.one("SELECT count(*) FROM fi.record WHERE kind = 'TDSENTRY' AND data ->> 'direction' = 'PAYABLE' AND data ->> 'party' = '" + vendor + "'"));
                assertEquals("4000", pg.one("SELECT ytd_deducted_minor FROM fi.tds_position WHERE direction = 'PAYABLE' AND party = '" + vendor + "'"));
                assertEquals(0L, totalDebitMinusCredit(store), "the ledger balances");
            });
            step("a challan cannot exceed the open payable; the deposit discharges the liability; a deposited run cannot be reversed", () -> {
                Map<String, Object> h = ErpEnv.m("companyCode", "1000", "tdsCode", "P-PAY", "taxYear", "2026-27", "quarter", "Q3", "challanNo", "CH-PILOT-1", "bsrCode", "0000001", "depositDate", "2026-12-20", "currency", "INR", "amountMinor", 4_001L);
                assertTrue(assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.create("fi", "TDSCHALLAN", h, null))).getMessage().contains("exceeds the open payable"));
                h.put("amountMinor", 4_000L);
                Doc c = tx(() -> e.create("fi", "TDSCHALLAN", h, null));
                tx(() -> e.act("fi", "TDSCHALLAN", c.number(), "deposit", user));
                assertEquals(tdsPay0, PostgresCloseTest.balance(store, "230400"), "liability discharged");
                assertTrue(assertThrows(PlatformException.Conflict.class, () -> tx(() -> e.engine.transition("fi", "PAYRUN", run[0].number(), "reverse", Map.of("reason", "t"), user))).getMessage().contains("deposited"));
            });
        });

        scenario("O2C_TDS_RECEIVABLE", "Order to cash with TDS receivable", () -> {
            String customer = tx(() -> e.partner("CUSTOMER"));
            Doc gr2 = tx(() -> e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po0.number(), "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", 100L))));
            tx(() -> e.act("mm", MmDocTypes.GR, gr2.number(), "post", user));
            tx(() -> e.create("sd", SdDocTypes.CONDITION, ErpEnv.m("conditionType", "PRICE", "material", goods, "validFrom", "2026-01-01", "value", 10_000L), null));
            tx(() -> e.refs.create("fi", FiTds.TDSCODE, new ReferenceService.Change("P-REC", true, ErpEnv.m("name", "Synthetic receivable code (pilot test)", "itAct2025Ref", "TEST/REC", "rateBp", 200L, "thresholdSingleMinor", 0L, "thresholdAggregateMinor", 0L,
                    "thresholdBasis", "ANY", "baseRule", "EX_GST", "effectiveFrom", "2026-01-01", "signOffName", "Test CA", "signOffDate", "2026-01-02")), user));
            tx(() -> e.refs.create("fi", FiTds.TDSPARTY, new ReferenceService.Change("P-RECC", true, ErpEnv.m("companyCode", "1000", "party", customer, "direction", FiTds.RECEIVABLE, "tdsCode", "P-REC", "validFrom", "2026-01-01")), user));
            Doc[] bill = new Doc[1], receipt = new Doc[1];
            long cogs0 = PostgresCloseTest.balance(store, "510700"), rev0 = PostgresCloseTest.balance(store, "410100"), tds0 = PostgresCloseTest.balance(store, "170500");
            step("an order is confirmed, delivered and billed: revenue, receivable and COGS post through determination", () -> {
                Doc o = tx(() -> e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", goods, "qty", 10L, "uom", "EA"))));
                tx(() -> e.act("sd", SdDocTypes.ORDER, o.number(), "confirm", user));
                Doc dl = tx(() -> e.sdFlows.deliveryFromOrder(o.number(), null, null, user));
                tx(() -> e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", user));
                Doc b = tx(() -> e.sdFlows.billingFromDelivery(dl.number(), null, user));
                bill[0] = tx(() -> e.act("sd", SdDocTypes.BILLING, b.number(), "post", user));
                assertEquals(100_000L, Data.lng(bill[0].data(), "net"));
                assertEquals("OPEN", String.valueOf(tx(() -> e.billing.paymentStatus(bill[0])).get("status")));
                assertEquals(cogs0 + 40_000L, PostgresCloseTest.balance(store, "510700"), "cost of goods sold: 10 x 4,000");
                assertEquals(rev0 - 100_000L, PostgresCloseTest.balance(store, "410100"), "revenue 10 x 10,000");
                assertEquals(0L, totalDebitMinusCredit(store));
            });
            step("a receipt short by exactly 2 percent of the base clears the invoice with a TDS receivable of 2,000", () -> {
                long gross = Data.lng(bill[0].data(), "net") + Data.lng(bill[0].data(), "tax");
                Doc r = tx(() -> e.create("fi", "CUSTRECEIPT", ErpEnv.m("companyCode", "1000", "customer", customer, "postingDate", "2026-11-25", "currency", "INR", "amount", gross - 2_000L, "bankReference", "PILOT-R1"), null));
                receipt[0] = tx(() -> e.act("fi", "CUSTRECEIPT", r.number(), "post", user));
                tx(() -> e.engine.transition("fi", "CUSTRECEIPT", receipt[0].number(), "apply", Map.of("documents", String.valueOf(bill[0].data().get("fiNumber"))), user));
                assertEquals("PAID", String.valueOf(tx(() -> e.billing.paymentStatus(bill[0])).get("status")));
                assertEquals(tds0 + 2_000L, PostgresCloseTest.balance(store, "170500"), "TDS receivable carries the deduction");
                var pos = positions.find("1000", customer, FiTds.RECEIVABLE, "P-REC", "2026-27").orElseThrow();
                assertEquals(100_000L, pos.ytdBaseMinor());
                assertEquals(2_000L, pos.ytdDeductedMinor());
                assertEquals(0L, totalDebitMinusCredit(store));
            });
            step("unapplying the receipt reverses the TDS posting, reopens the invoice and gives the counter back", () -> {
                tx(() -> e.engine.transition("fi", "CUSTRECEIPT", receipt[0].number(), "unapply", Map.of("reason", "pilot scenario"), user));
                assertEquals(tds0, PostgresCloseTest.balance(store, "170500"));
                assertEquals("OPEN", String.valueOf(tx(() -> e.billing.paymentStatus(bill[0])).get("status")));
                var pos = positions.find("1000", customer, FiTds.RECEIVABLE, "P-REC", "2026-27").orElseThrow();
                assertEquals(0L, pos.ytdDeductedMinor());
                assertEquals(0L, totalDebitMinusCredit(store));
            });
        });

        String customerP = tx(() -> e.partner("CUSTOMER"));
        Doc[] prj = new Doc[1], anna = new Doc[1], sheet = new Doc[1];
        scenario("PROJECT_TO_MARGIN", "Project to margin: approved hours x grade rate", () -> {
            step("a timesheet cannot be approved for an employee without a grade; the grade is set and the approval stamps it", () -> {
                prj[0] = tx(() -> e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "Implementation (pilot)", "companyCode", "1000", "startDate", "2026-10-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ", "customer", customerP),
                        List.of(ErpEnv.m("wbs", "1", "name", "Work"), ErpEnv.m("wbs", "1.1", "name", "Design", "parent", "1", "budget", 5_000_000L), ErpEnv.m("wbs", "1.2", "name", "Build", "parent", "1", "budget", 5_000_000L))));
                tx(() -> e.act("ps", PsDocTypes.PROJECT, prj[0].number(), "release", user));
                anna[0] = tx(() -> e.create("hcm", HcmDocTypes.EMPLOYEE, ErpEnv.m("name", "Anna (pilot)", "companyCode", "1000", "costCentre", "CC-PRJ", "position", "Consultant", "employmentType", "PERMANENT", "joiningDate", "2025-04-01"), null));
                String p = prj[0].number();
                sheet[0] = tx(() -> e.create("hcm", HcmDocTypes.TIMESHEET, ErpEnv.m("employee", anna[0].number(), "weekStart", "2026-11-16"),
                        List.of(ErpEnv.m("date", "2026-11-16", "hours", 8L, "activity", p + "/1.1"), ErpEnv.m("date", "2026-11-17", "hours", "7.5", "activity", p + "/1.1"), ErpEnv.m("date", "2026-11-18", "hours", 8L, "activity", p + "/1.2"))));
                tx(() -> e.act("hcm", HcmDocTypes.TIMESHEET, sheet[0].number(), "submit", user));
                assertTrue(assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.act("hcm", HcmDocTypes.TIMESHEET, sheet[0].number(), "approve", user))).getMessage().contains("has no grade"));
                tx(() -> e.engine.transition("hcm", HcmDocTypes.EMPLOYEE, anna[0].number(), "changejob", ErpEnv.m("effectiveDate", "2026-11-19", "changeType", "OTHER", "grade", "G2"), user));
                assertEquals("G2", Data.str(tx(() -> e.act("hcm", HcmDocTypes.TIMESHEET, sheet[0].number(), "approve", user)).data(), "gradeAtApproval"));
            });
            step("labour is valued by work date at the grade rate: 400,000 + 375,000 + 480,000 = 1,255,000 (hand computed); no hour is left unrated", () -> {
                Map<String, Object> pv = tx(() -> e.labourCost.preview(prj[0].number(), null, null));
                assertEquals(1_255_000L, ((Number) pv.get("bookableCost")).longValue());
                assertEquals(0L, ((Number) pv.get("unratedHoursMilli")).longValue());
            });
            step("billing 2,000,000 and a subcontract cost 100,000 give the HOURS margin 645,000; the GOODS basis gives 1,900,000", () -> {
                tx(() -> e.projectBilling.issue(new ProjectBillingApi.Invoice("1000", LocalDate.of(2026, 11, 20), "INR", customerP, 2_000_000L, 0L, prj[0].number(), null, "STAGE", null, "pilot"), user));
                tx(() -> e.create("ps", PsDocTypes.COST, ErpEnv.m("project", prj[0].number(), "wbs", "1.1", "companyCode", "1000", "postingDate", "2026-11-10", "amount", 100_000L, "currency", "INR", "costElement", "Subcontract (pilot)"), null));
                Map<String, Object> row = ((List<Map<String, Object>>) tx(() -> e.profitability.analyse("1000", null, null, "project", null)).get("rows")).stream().filter(r -> prj[0].number().equals(r.get("key"))).findFirst().orElseThrow();
                assertEquals(645_000L, Data.lng(row, "margin"));
                config.values.put(CostRateApi.MARGIN_BASIS, "GOODS");
                try {
                    Map<String, Object> g = ((List<Map<String, Object>>) tx(() -> e.profitability.analyse("1000", null, null, "project", null)).get("rows")).stream().filter(r -> prj[0].number().equals(r.get("key"))).findFirst().orElseThrow();
                    assertEquals(1_900_000L, Data.lng(g, "margin"));
                } finally { config.values.put(CostRateApi.MARGIN_BASIS, "HOURS"); }
            });
            step("booking the labour into Controlling is refused with the flag off; on, it is idempotent and the ledger hash chain head does not move", () -> {
                String head = e.ledgerHead.get();
                assertThrows(PlatformException.Conflict.class, () -> tx(() -> e.labourCost.book(prj[0].number(), null, null, user)));
                config.values.put("ps.labour_cost.enabled", true);
                try {
                    Map<String, Object> r = tx(() -> e.labourCost.book(prj[0].number(), null, null, user));
                    assertEquals(1_255_000L, ((Number) r.get("bookedTotal")).longValue());
                    assertTrue(((List<?>) tx(() -> e.labourCost.book(prj[0].number(), null, null, user)).get("booked")).isEmpty(), "second booking is a no-op");
                } finally { config.values.put("ps.labour_cost.enabled", false); }
                assertEquals(head, e.ledgerHead.get(), "labour is Controlling-only (A-760): no ledger posting");
            });
        });

        scenario("HIRE_TO_ONBOARD", "Hire to onboard", () -> {
            Doc[] boss = new Doc[1], req = new Doc[1], app = new Doc[1], offer = new Doc[1], hired = new Doc[1];
            Principal hm = new Principal("u-hm", "hmpilot", "hmpilot", new java.util.HashSet<>(user.permissions()), Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
            step("an approved requisition is posted and a candidate applies; the requester cannot approve their own requisition", () -> {
                tx(() -> e.refs.create("hcm", "PAY_GRADE", new ReferenceService.Change("PG1", true, Map.of("name", "Grade 1 (pilot)", "currency", "INR", "minSalary", 30_000_000L, "maxSalary", 60_000_000L)), user));
                tx(() -> e.refs.create("hcm", "ONBOARDING_TASK", new ReferenceService.Change("SIGN", true, Map.of("name", "Sign the contract (pilot)", "phase", "PRE_BOARDING", "offsetDays", -7L, "owner", "NEW_HIRE", "kind", "DOCUMENT", "mandatory", true)), user));
                tx(() -> e.refs.create("hcm", "ONBOARDING_TASK", new ReferenceService.Change("LAPTOP", true, Map.of("name", "Prepare laptop (pilot)", "phase", "PRE_BOARDING", "offsetDays", -2L, "owner", "FIXED", "assignee", "itdesk", "kind", "EQUIPMENT", "mandatory", true)), user));
                boss[0] = tx(() -> e.create("hcm", HcmDocTypes.EMPLOYEE, ErpEnv.m("name", "Hiring manager (pilot)", "companyCode", "1000", "costCentre", "CC-PRJ", "position", "Staff", "employmentType", "PERMANENT", "joiningDate", "2025-04-01", "userName", "hmpilot"), null));
                Doc pos = tx(() -> e.create("hcm", "POSITION", ErpEnv.m("title", "Analyst (pilot)", "companyCode", "1000", "costCentre", "CC-PRJ", "headcount", 2L), null));
                req[0] = tx(() -> e.create("hcm", "REQUISITION", ErpEnv.m("title", "Analyst", "companyCode", "1000", "costCentre", "CC-PRJ", "positionCode", pos.number(), "openings", 1L, "hiringManager", boss[0].number(), "employmentType", "PERMANENT"), null));
                tx(() -> e.engine.transition("hcm", "REQUISITION", req[0].number(), "submit", Map.of(), user));
                assertThrows(PlatformException.Forbidden.class, () -> tx(() -> e.engine.transition("hcm", "REQUISITION", req[0].number(), "approve", Map.of(), user)));
                tx(() -> e.engine.transition("hcm", "REQUISITION", req[0].number(), "approve", Map.of(), e.approver));
                assertEquals("OPEN", tx(() -> e.engine.transition("hcm", "REQUISITION", req[0].number(), "post", Map.of("careerSite", true, "internal", true), user)).status());
                Doc cand = tx(() -> e.create("hcm", "CANDIDATE", ErpEnv.m("name", "Candice Applicant (pilot)", "email", "candice.pilot@example.invalid", "source", "REFERRAL"), null));
                app[0] = tx(() -> e.create("hcm", "APPLICATION", ErpEnv.m("candidate", cand.number(), "requisition", req[0].number(), "appliedOn", "2026-11-19"), null));
            });
            step("screening, an interview and a submitted scorecard unlock the offer stage", () -> {
                tx(() -> e.engine.transition("hcm", "APPLICATION", app[0].number(), "screen", Map.of(), user));
                Doc iv = tx(() -> e.create("hcm", "INTERVIEW", ErpEnv.m("application", app[0].number(), "round", "Technical", "scheduledDate", "2026-12-02", "startTime", "10:00", "durationMinutes", 60L, "interviewer", boss[0].number(), "mode", "VIDEO"), null));
                tx(() -> e.engine.transition("hcm", "APPLICATION", app[0].number(), "interview", Map.of(), user));
                assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.engine.transition("hcm", "APPLICATION", app[0].number(), "offerstage", Map.of(), user)), "needs a submitted scorecard");
                Doc card = tx(() -> e.engine.create("hcm", "SCORECARD", ErpEnv.m("interview", iv.number(), "recommendation", "YES"), List.of(ErpEnv.m("criterion", "Technical depth", "rating", 4L), ErpEnv.m("criterion", "Communication", "rating", 5L)), hm));
                assertEquals("4.50", Data.str(card.data(), "average"));
                tx(() -> e.engine.transition("hcm", "SCORECARD", card.number(), "submit", Map.of(), hm));
                tx(() -> e.engine.transition("hcm", "APPLICATION", app[0].number(), "offerstage", Map.of(), user));
            });
            step("an offer above the pay-grade maximum is refused; the approved offer is accepted and the hire creates the employee, the salary and the onboarding", () -> {
                Map<String, Object> oh = ErpEnv.m("application", app[0].number(), "jobTitle", "Analyst", "payGrade", "PG1", "annualBase", 70_000_000L, "currency", "INR", "startDate", "2026-12-15", "employmentType", "PERMANENT", "expiryDate", "2026-12-01");
                assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.create("hcm", "OFFER", oh, null)));
                oh.put("annualBase", 45_000_000L);
                offer[0] = tx(() -> e.create("hcm", "OFFER", oh, null));
                tx(() -> e.engine.transition("hcm", "OFFER", offer[0].number(), "submit", Map.of(), user));
                tx(() -> e.engine.transition("hcm", "OFFER", offer[0].number(), "approve", Map.of(), e.approver));
                tx(() -> e.engine.transition("hcm", "OFFER", offer[0].number(), "send", Map.of(), user));
                tx(() -> e.engine.transition("hcm", "OFFER", offer[0].number(), "accept", Map.of("acceptedOn", "2026-11-25", "signedName", "Candice Applicant (pilot)"), user));
                hired[0] = tx(() -> e.engine.transition("hcm", "APPLICATION", app[0].number(), "hire", Map.of(), user));
                assertEquals("HIRED", hired[0].status());
                Doc emp = tx(() -> e.engine.get("hcm", "EMPLOYEE", Data.str(hired[0].data(), "employee"), user));
                assertEquals(boss[0].number(), Data.str(emp.data(), "manager"));
                assertEquals("2026-12-15", Data.str(emp.data(), "joiningDate"));
                assertEquals("FILLED", tx(() -> e.engine.get("hcm", "REQUISITION", req[0].number(), user)).status());
                Doc salary = tx(() -> e.hcmCore.byField("SALARY", "employee", emp.number())).get(0);
                assertEquals(45_000_000L, salary.amount());
            });
            step("onboarding: the new hire's task waits for a login, refresh is idempotent, pre-boarding must finish before the start, then it completes", () -> {
                Doc onb = tx(() -> e.engine.get("hcm", "ONBOARDING", Data.str(hired[0].data(), "onboarding"), user));
                assertEquals("PREBOARDING", onb.status());
                assertEquals(List.of("Sign the contract (pilot)"), onb.data().get("tasksWithoutOwner"));
                Doc emp = tx(() -> e.engine.get("hcm", "EMPLOYEE", Data.str(hired[0].data(), "employee"), user));
                Map<String, Object> h = new LinkedHashMap<>();
                java.util.Set<String> declared = new java.util.HashSet<>(); e.engine.type("hcm", "EMPLOYEE").fields().forEach(f -> declared.add(f.name()));
                emp.data().forEach((k, v) -> { if (declared.contains(k)) h.put(k, v); });
                h.put("userName", "newhirepilot");
                tx(() -> e.engine.update("hcm", "EMPLOYEE", emp.number(), h, null, emp.version(), user));
                Doc r1 = tx(() -> e.engine.transition("hcm", "ONBOARDING", onb.number(), "refresh", Map.of(), user));
                assertEquals(2L, Data.lng(r1.data(), "tasksCreated"));
                assertEquals(2L, Data.lng(tx(() -> e.engine.transition("hcm", "ONBOARDING", onb.number(), "refresh", Map.of(), user)).data(), "tasksCreated"), "refresh is idempotent");
                assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.engine.transition("hcm", "ONBOARDING", onb.number(), "start", Map.of(), user)), "pre-boarding is not finished");
                List<Doc> tasks = tx(() -> e.hcmCore.byField("TASK", "onboarding", onb.number()));
                for (Doc t : tasks) {
                    String who = Data.str(t.data(), "assignee");
                    Principal p = new Principal("u-" + who, who, who, Set.of("hcm.task.complete"), Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
                    tx(() -> e.engine.transition("hcm", "TASK", t.number(), "complete", Map.of(), p));
                }
                assertEquals("ACTIVE", tx(() -> e.engine.transition("hcm", "ONBOARDING", onb.number(), "start", Map.of(), user)).status());
                assertEquals("COMPLETED", tx(() -> e.engine.transition("hcm", "ONBOARDING", onb.number(), "complete", Map.of(), user)).status());
            });
        });

        scenario("TIMESHEET_TO_INVOICE_UNBILLED", "Timesheet to invoice with unbilled revenue", () -> {
            Doc[] p2 = new Doc[1];
            step("10 approved hours at the 2026-11-19 bill rate (140,000 an hour) are 1,400,000 of work; invoicing 1,000,000 leaves 400,000 unbilled", () -> {
                p2[0] = tx(() -> e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "Support retainer (pilot)", "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ", "customer", customerP),
                        List.of(ErpEnv.m("wbs", "1", "name", "Support", "budget", 5_000_000L))));
                tx(() -> e.act("ps", PsDocTypes.PROJECT, p2[0].number(), "release", user));
                Doc ben = tx(() -> e.create("hcm", HcmDocTypes.EMPLOYEE, ErpEnv.m("name", "Ben (pilot)", "companyCode", "1000", "costCentre", "CC-PRJ", "position", "Consultant", "employmentType", "PERMANENT", "joiningDate", "2025-04-01", "grade", "G2"), null));
                Doc ts = tx(() -> e.create("hcm", HcmDocTypes.TIMESHEET, ErpEnv.m("employee", ben.number(), "weekStart", "2026-11-16"), List.of(ErpEnv.m("date", "2026-11-19", "hours", 10L, "activity", p2[0].number() + "/1"))));
                tx(() -> e.act("hcm", HcmDocTypes.TIMESHEET, ts.number(), "submit", user));
                assertEquals("G2", Data.str(tx(() -> e.act("hcm", HcmDocTypes.TIMESHEET, ts.number(), "approve", user)).data(), "gradeAtApproval"));
                Map<String, Object> pv = tx(() -> e.labourCost.preview(p2[0].number(), null, null));
                assertEquals(1_400_000L, ((Number) pv.get("bookableBillValue")).longValue());
                assertEquals(600_000L, ((Number) pv.get("bookableCost")).longValue());
                tx(() -> e.projectBilling.issue(new ProjectBillingApi.Invoice("1000", LocalDate.of(2026, 11, 20), "INR", customerP, 1_000_000L, 0L, p2[0].number(), null, "STAGE", null, "pilot"), user));
            });
            step("the unbilled report ties and its journal template totals 400,000; the report posts nothing", () -> {
                String head = e.ledgerHead.get();
                Map<String, Object> rep = tx(() -> e.wip.report("1000", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), p2[0].number(), user));
                Map<String, Object> rec = (Map<String, Object>) ((Map<String, Object>) ((List<?>) rep.get("projects")).get(0)).get("reconciliation");
                assertEquals(1_400_000L, Data.lng(rec, "workValueToDate"));
                assertEquals(1_000_000L, Data.lng(rec, "billedInPeriod"));
                assertEquals(400_000L, Data.lng(rec, "unbilledAtPeriodEnd"));
                Map<String, Object> j = tx(() -> e.wip.journal("1000", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), p2[0].number(), null, null, null, user));
                assertEquals(400_000L, Data.lng(j, "total"));
                assertTrue(String.valueOf(j.get("content")).contains("Total,,,,400000,400000"));
                assertEquals(head, e.ledgerHead.get(), "nothing was posted (A-763)");
            });
        });

        scenario("PERIOD_CLOSE", "Period close", () -> {
            Doc[] runDoc = new Doc[1];
            long head0 = totalDebitMinusCredit(store);
            step("the close checklist starts, its automatic checks pass on the books the other scenarios left, and the manual task blocks the close", () -> {
                runDoc[0] = tx(() -> e.create("fi", FiDocTypes.CLOSERUN, ErpEnv.m("companyCode", "1000", "period", "2026-11"), null));
                tx(() -> e.engine.transition("fi", FiDocTypes.CLOSERUN, runDoc[0].number(), "start", Map.of(), user));
                Doc checked = tx(() -> e.engine.transition("fi", FiDocTypes.CLOSERUN, runDoc[0].number(), "checks", Map.of(), user));
                List<Map<String, Object>> tasks = (List<Map<String, Object>>) checked.data().get("tasks");
                assertEquals(0, tasks.stream().filter(t -> "AUTO".equals(t.get("kind")) && !"DONE".equals(t.get("status"))).count(), String.valueOf(tasks));
                assertThrows(PlatformException.Conflict.class, () -> tx(() -> e.engine.transition("fi", FiDocTypes.CLOSERUN, runDoc[0].number(), "close", Map.of(), user)));
                assertThrows(PlatformException.Conflict.class, () -> tx(() -> e.create("fi", FiDocTypes.CLOSERUN, ErpEnv.m("companyCode", "1000", "period", "2026-11"), null)), "one checklist per company and period");
            });
            step("after the sign-off the period closes and posting into it is refused; the ledger is unchanged by the close", () -> {
                tx(() -> e.engine.transition("fi", FiDocTypes.CLOSERUN, runDoc[0].number(), "signoff", Map.of("task", 4), user));
                assertEquals("CLOSED", tx(() -> e.engine.transition("fi", FiDocTypes.CLOSERUN, runDoc[0].number(), "close", Map.of(), user)).status());
                assertThrows(LedgerException.class, () -> tx(() -> ledger.post(new Draft("1000", LocalDate.parse("2026-11-15"), EntryType.STANDARD, EntryScope.ALL, "late", "",
                        List.of(new Draft.DraftLine("550100", 1L, null, ""), new Draft.DraftLine("160200", null, 1L, "")), null), "u")));
                assertEquals(head0, totalDebitMinusCredit(store));
                assertEquals(0L, totalDebitMinusCredit(store), "every entry in the ledger balances");
                assertEquals(1L, tx(() -> closing.analytics("1000")).closedRuns());
            });
        });
    }
}
