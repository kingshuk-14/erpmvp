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
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Wave 7: the jurisdiction-neutral tax structure on the REAL stores and a REAL PostgreSQL: tax codes and rules as generic records (and the V8 CHECK constraints), calculation from configured rules,
 * billing and vendor-invoice tax lines posted through real Finance, recorded provider requests (never transmitted) and inbound tax document reconciliation (FI-008, MM-012, MM-013, SD-005).
 */
class PostgresWave7Test {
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

    @Test void wave7TaxStructureWorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " wave 7 tax structure checks against real PostgreSQL");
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

        // ---- tax structure ------------------------------------------------------------------------------------------------------------------------------
        P2pEnv.FakeConfig cfg = config;
        step("tax codes and rules are stored as generic records; the V8 CHECK constraints refuse a rule that is not a whole non-negative rate with dates", () -> {
            tx(() -> e.refs.create("fi", FiTax.TAX_CODE, new ReferenceService.Change("TC1", true, Map.of("name", "Test code", "direction", "BOTH")), user));
            tx(() -> e.refs.create("fi", FiTax.TAX_RULE, new ReferenceService.Change("R1", true, Map.of("taxCode", "TC1", "component", "A", "rateBp", 250L, "validFrom", "2026-01-01", "determinationKey", "T-A")), user));
            tx(() -> e.refs.create("fi", FiTax.TAX_RULE, new ReferenceService.Change("R2", true, Map.of("taxCode", "TC1", "component", "B", "rateBp", 75L, "validFrom", "2026-01-01")), user));
            Instant at = Instant.parse("2026-11-19T09:30:00Z");
            java.util.function.Function<Map<String, Object>, Doc> raw = data -> new Doc(0, "ref.TAX_RULE", "BAD", null, "ACTIVE", null, null, null, 0, data, "u", at, "u", at, 0);
            assertThrows(RuntimeException.class, () -> tx(() -> records.of("fi").insert(raw.apply(Map.of("taxCode", "TC1", "component", "A", "rateBp", -5L, "validFrom", "2026-01-01")))), "negative rate");
            assertThrows(RuntimeException.class, () -> tx(() -> records.of("fi").insert(raw.apply(Map.of("taxCode", "TC1", "component", "A", "rateBp", 5L, "validFrom", "yesterday")))), "bad date");
            assertThrows(RuntimeException.class, () -> tx(() -> records.of("fi").insert(raw.apply(Map.of("taxCode", "TC1", "component", "A", "rateBp", 5L, "validFrom", "2026-05-01", "validTo", "2026-04-01")))), "ends before it starts");
            assertThrows(RuntimeException.class, () -> tx(() -> records.of("fi").insert(new Doc(0, "ref.TAX_CODE", "BAD", null, "ACTIVE", null, null, null, 0, Map.of("name", "x", "direction", "SIDEWAYS"), "u", at, "u", at, 0))), "bad direction");
            assertThrows(RuntimeException.class, () -> tx(() -> records.of("fi").insert(new Doc(0, "TAXREQ", "TQ-BAD", "1000", "RECORDED", null, null, null, 0, Map.of("delivery", "DELIVERED"), "u", at, "u", at, 0))), "a request cannot claim an unknown delivery state");
        });
        step("calculation reads the rules with a real jsonb lookup by tax code and rounds per component", () -> {
            var c = tx(() -> e.taxService.calculate("1000", "TC1", LocalDate.parse("2026-11-19"), 100_000L, FiTax.OUTPUT));
            assertEquals(3_250L, c.taxMinor());
            assertEquals(2, c.components().size());
            assertTrue(tx(() -> e.taxService.check()).isEmpty(), "no findings for a consistent configuration");
            tx(() -> e.refs.create("fi", FiTax.TAX_CODE, new ReferenceService.Change("EMPTY", true, Map.of("name", "no rule", "direction", "OUTPUT")), user));
            assertTrue(assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.taxService.calculate("1000", "EMPTY", LocalDate.parse("2026-11-19"), 100L, FiTax.OUTPUT))).getMessage().contains("No tax rule"));
        });
        step("billing with the engine on posts one TAX item per determination key through real FI; with it off a tax code is refused", () -> {
            tx(() -> det.createRule(new DeterminationService.RuleRequest("SALES_BILLING", "OUTPUT_TAX", "*", "*", "*", "*", "T-A", "230200", "test: component A output"), "test"));
            java.util.function.Supplier<Doc> billing = () -> {
                Doc o = tx(() -> e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", goods, "qty", 10L, "uom", "EA"))));
                tx(() -> e.act("sd", SdDocTypes.ORDER, o.number(), "confirm", user));
                Doc dl = tx(() -> e.sdFlows.deliveryFromOrder(o.number(), null, null, user));
                tx(() -> e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", user));
                return tx(() -> e.create("sd", SdDocTypes.BILLING, ErpEnv.m("companyCode", "1000", "delivery", dl.number(), "docDate", "2026-11-19"), List.of(ErpEnv.m("dlLine", 1L, "qty", 10L, "taxCode", "TC1"))));
            };
            assertTrue(assertThrows(PlatformException.Invalid.class, billing::get).getMessage().contains("switched off"));
            cfg.values.put(FiTax.CFG_ENGINE, true);
            Doc b = billing.get();
            assertEquals(3_250L, Data.lng(b.data(), "tax"));
            tx(() -> e.act("sd", SdDocTypes.BILLING, b.number(), "post", user));
            assertEquals(-2_500L, PostgresCloseTest.balance(store, "230200"));
            assertEquals(-750L, PostgresCloseTest.balance(store, "230100"));
        });
        step("vendor invoice input tax, provider request recording and inbound reconciliation on real PostgreSQL", () -> {
            tx(() -> det.createRule(new DeterminationService.RuleRequest("INVOICE_RECEIPT", "INPUT_TAX", "*", "*", "*", "*", "T-A", "170200", "test: component A input"), "test"));
            Doc iv = tx(() -> e.create("mm", MmDocTypes.IV, ErpEnv.m("companyCode", "1000", "po", po0.number(), "vendor", vendor, "invoiceNumber", "V-3", "invoiceDate", "2026-11-19", "docDate", "2026-11-19", "currency", "INR", "grossAmount", 413_000L),
                    List.of(ErpEnv.m("poLine", 1L, "qty", 100L, "unitPrice", 4_000L, "taxCode", "TC1"))));
            tx(() -> e.act("mm", MmDocTypes.IV, iv.number(), "post", user));
            assertEquals(10_000L, PostgresCloseTest.balance(store, "170200"));
            assertEquals(3_000L, PostgresCloseTest.balance(store, "170100"));
            Doc req = tx(() -> e.engine.create("fi", FiTax.TAXREQ, ErpEnv.m("providerKind", FiTax.KIND_EINVOICE, "operation", "SUBMIT", "companyCode", "1000", "relatedKind", "SD_BILLING", "relatedNumber", "BL-1"), null, user));
            assertEquals(FiTax.NOT_CONFIGURED, Data.str(req.data(), "delivery"), "WP-16: the e-invoice adapter is a placeholder; the row must pass the V8+V12 taxreq_delivery CHECK on real PostgreSQL");
            Doc in = tx(() -> e.engine.create("fi", FiTax.TAXINBOUND, ErpEnv.m("companyCode", "1000", "documentType", "EWAYBILL", "portalReference", "free text", "supplier", vendor, "supplierDocument", "V-3", "docDate", "2026-11-19", "currency", "INR", "netAmount", 400_000L, "taxAmount", 13_000L), null, user));
            Doc r = tx(() -> e.act("fi", FiTax.TAXINBOUND, in.number(), "reconcile", user));
            assertEquals("MATCHED", Data.str(r.data(), "reconcileResult"));
            assertEquals(iv.number(), Data.str(r.data(), "matchedNumber"));
        });
    }
}
