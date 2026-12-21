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
 * Wave 8 WP-06: foreign-currency sales orders on the REAL stores and a REAL PostgreSQL (through the psql bridge, not the JDBC driver): the order and invoice documents with their rate data in the sd jsonb record,
 * the USD journal lines (txn_currency, rate NUMERIC(20,10), txn amounts) with INR local values, the realised gain and loss per invoice on the fi determination keys, the receipt document, and the transaction-currency
 * balance query (JdbcLedgerStore.txnBalances) behind the foreign-currency bank balance. The flag sd.fx.enabled is off first: the old refusal and an INR flow without any rate data.
 */
class PostgresFxTest {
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

    @Test void wave8ForeignCurrencyOrdersWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " wave 8 foreign-currency checks against real PostgreSQL");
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
        String customer = tx(() -> e.partner("CUSTOMER")), vendor = tx(() -> e.partner("VENDOR")), goods = tx(() -> e.material("Widget", "EA"));
        tx(() -> e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished goods")), user));
        tx(() -> e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", goods, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null));
        Doc po0 = tx(() -> e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", goods, "qty", 100L, "uom", "EA", "unitPrice", 4_000L))));
        tx(() -> e.act("mm", MmDocTypes.PO, po0.number(), "release", user));
        Doc gr0 = tx(() -> e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po0.number(), "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", 100L))));
        tx(() -> e.act("mm", MmDocTypes.GR, gr0.number(), "post", user));
        tx(() -> e.create("sd", SdDocTypes.CONDITION, ErpEnv.m("conditionType", "PRICE", "material", goods, "validFrom", "2026-01-01", "value", 50_000L, "currency", "USD"), null));
        tx(() -> e.create("sd", SdDocTypes.CONDITION, ErpEnv.m("conditionType", "PRICE", "material", goods, "validFrom", "2026-01-01", "value", 10_000L), null));
        java.util.function.BiFunction<String, String, Doc> order = (cur, rate) -> tx(() -> {
            Map<String, Object> h = ErpEnv.m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", cur);
            if (rate != null) h.put("rate", rate);
            return e.create("sd", SdDocTypes.ORDER, h, List.of(ErpEnv.m("material", goods, "qty", 2L, "uom", "EA")));
        });

        step("flag off: a USD order and a USD receipt are refused, an INR order runs to an invoice with no rate data in the jsonb record", () -> {
            assertTrue(assertThrows(PlatformException.Invalid.class, () -> order.apply("USD", "83.5")).getMessage().contains("not supported yet"));
            Doc o = tx(() -> e.act("sd", SdDocTypes.ORDER, order.apply("INR", null).number(), "confirm", user));
            Doc dl = tx(() -> e.act("sd", SdDocTypes.DELIVERY, e.sdFlows.deliveryFromOrder(o.number(), null, null, user).number(), "post_gi", user));
            Doc b = tx(() -> e.act("sd", SdDocTypes.BILLING, e.sdFlows.billingFromDelivery(dl.number(), 0L, user).number(), "post", user));
            assertEquals(0, ((Number) jdbc.queryForObject("SELECT count(*) FROM sd.record WHERE jsonb_exists(data, 'docRate') OR jsonb_exists(data, 'amountLocal')", Long.class)).intValue());
            assertEquals("INR", b.currency());
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.create("fi", FiDocTypes.CUSTRECEIPT, ErpEnv.m("companyCode", "1000", "customer", customer, "postingDate", "2026-11-25", "currency", "USD", "amount", 100_00L), null)));
        });
        config.values.put("sd.fx.enabled", true);
        step("flag on: the USD order is stored with currency USD, the typed rate, the rate source and the INR value in the sd.record row", () -> {
            Doc o = order.apply("USD", "83.50");
            assertEquals("USD", jdbc.queryForObject("SELECT currency FROM sd.record WHERE kind = 'ORDER' AND number = ?", String.class, o.number()));
            assertEquals("83.5", jdbc.queryForObject("SELECT data->>'docRate' FROM sd.record WHERE kind = 'ORDER' AND number = ?", String.class, o.number()));
            assertEquals(100_000L, jdbc.queryForObject("SELECT amount FROM sd.record WHERE kind = 'ORDER' AND number = ?", Long.class, o.number()));
            assertEquals(8_350_000L, jdbc.queryForObject("SELECT (data->>'amountLocal')::bigint FROM sd.record WHERE kind = 'ORDER' AND number = ?", Long.class, o.number()));
        });
        Doc[] inv = new Doc[2];
        java.util.function.BiFunction<String, String, Doc> invoice = (orderRate, billRate) -> {
            Doc o = tx(() -> e.act("sd", SdDocTypes.ORDER, order.apply("USD", orderRate).number(), "confirm", user));
            Doc dl = tx(() -> e.act("sd", SdDocTypes.DELIVERY, e.sdFlows.deliveryFromOrder(o.number(), null, null, user).number(), "post_gi", user));
            Doc bd = tx(() -> e.create("sd", SdDocTypes.BILLING, ErpEnv.m("companyCode", "1000", "delivery", dl.number(), "docDate", "2026-11-20", "rate", billRate), List.of(ErpEnv.m("dlLine", 1L, "qty", 2L))));
            return tx(() -> e.act("sd", SdDocTypes.BILLING, bd.number(), "post", user));
        };
        step("two USD invoices post in INR at their own rates: USD journal lines with txn_currency, rate and txn amount; goods issue stays in INR", () -> {
            inv[0] = invoice.apply("83.50", "84.00");
            inv[1] = invoice.apply("83.50", "86.00");
            assertEquals(8_400_000L + 8_600_000L + 20_000L, e.ledgerBalance.applyAsLong("150100"), "two USD invoices plus the INR invoice of the first step (200.00)");
            assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM fi.journal_line WHERE txn_currency = 'USD' AND account_code = '150100'", Long.class).intValue());
            assertEquals(0, new java.math.BigDecimal("86").compareTo(jdbc.queryForObject("SELECT max(rate) FROM fi.journal_line WHERE txn_currency = 'USD'", java.math.BigDecimal.class)));
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM fi.journal_line l JOIN fi.journal_entry e ON e.number = l.entry_number AND e.company_code = l.company_code WHERE l.txn_currency = 'USD' AND e.narration LIKE 'Goods issue%'", Long.class).intValue());
        });
        step("a USD 2,000.00 receipt at 85.00 applied to both invoices posts a gain on one and a loss on the other (one balanced entry, per-invoice lines), clears both and leaves only the INR invoice open", () -> {
            Doc rc = tx(() -> e.create("fi", FiDocTypes.CUSTRECEIPT, ErpEnv.m("companyCode", "1000", "customer", customer, "postingDate", "2026-11-25", "currency", "USD", "amount", 200_000L, "rate", "85"), null));
            Doc r = tx(() -> e.act("fi", FiDocTypes.CUSTRECEIPT, rc.number(), "post", user));
            Doc applied = tx(() -> e.engine.transition("fi", FiDocTypes.CUSTRECEIPT, r.number(), "apply", Map.of(), user));
            assertEquals(0L, Data.lng(applied.data(), "unapplied"));
            assertEquals(20_000L, e.ledgerBalance.applyAsLong("150100"), "only the INR invoice of the first step is left open");
            assertEquals(-100_000L, e.ledgerBalance.applyAsLong("420500"));
            assertEquals(100_000L, e.ledgerBalance.applyAsLong("550900"));
            assertEquals(4L, jdbc.queryForObject("SELECT count(*) FROM fi.journal_line l JOIN fi.journal_entry e ON e.number = l.entry_number AND e.company_code = l.company_code WHERE e.narration LIKE 'Realised exchange difference per invoice%'", Long.class));
            assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM fi.open_item WHERE status = 'OPEN' AND subledger = 'AR'", Long.class), "the INR invoice");
        });
        step("the transaction-currency balance query on PostgreSQL: the bank account holds USD 2,000.00 and the same account in INR terms is 170,000.00", () -> {
            var usd = tx(() -> store.txnBalances("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, "USD", null));
            var b = usd.get("160200");
            assertEquals(200_000L, b.debit() - b.credit());
            assertEquals(17_000_000L, e.ledgerBalance.applyAsLong("160200"));
            assertTrue(tx(() -> store.txnBalances("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, "EUR", null)).isEmpty());
        });
    }
}
