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
import com.alphaxine.alphavyne.fi.internal.service.PayablesService;
import com.alphaxine.alphavyne.mm.api.MmW1;
import com.alphaxine.alphavyne.mm.api.MmW2;
import com.alphaxine.alphavyne.mm.internal.service.FiSupplierPaymentsAdapter;
import com.alphaxine.alphavyne.mm.internal.service.FiVendorPayablesAdapter;
import com.alphaxine.alphavyne.mm.internal.service.MmW2Service;
import com.alphaxine.alphavyne.src.api.SrcW2;
import com.alphaxine.alphavyne.src.api.SupplierPayments;

/**
 * Wave 2 integration on a REAL PostgreSQL: Finance's vendor sub-ledger read through fi.api.PayablesApi backs the MSME overdue report of Materials (MM-084) and the payment status of the supplier portal (SRC-047).
 * Invoices come from real purchase orders, goods receipts and vendor invoices written through the Jdbc stores; the payment is a real payment run. The switches (mm.msme.enabled, mm.msme.days, src.portal.payments_enabled) are
 * set in the test environment only.
 */
class PostgresW2IntegrationTest {
    PgBackend pg;
    int steps = 0;

    <T> T tx(Supplier<T> s) {
        pg.begin();
        try { T v = s.get(); pg.commit(); return v; } catch (RuntimeException e) { pg.rollback(); throw e; }
    }

    void tx(Runnable r) { tx(() -> { r.run(); return null; }); }

    void step(String name, Runnable r) {
        try { r.run(); } catch (Throwable t) { System.out.println("FAIL  " + name + " :: " + t); throw t; }
        steps++;
        System.out.println("PASS  " + name);
    }

    @Test void wave2PayablesReadSideWorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { run(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " wave 2 integration checks (MM-084, SRC-047) against real PostgreSQL");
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
        P2pEnv.FakeConfig config = new P2pEnv.FakeConfig();
        ErpEnv.Parts parts = new ErpEnv.Parts(clock, audit, records, numbering, links, md, org, posting, subledger, config);
        SalesExtEnv e = new SalesExtEnv(parts, new JdbcTdsPositionStore(jdbc));
        config.values.put("fi.ap.payment_terms_days", 30L);
        var user = e.user;
        tx(() -> e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished goods")), user));
        String msme = tx(() -> e.partner("VENDOR")), other = tx(() -> e.partner("VENDOR")), goods = tx(() -> e.material("Widget (integration)", "EA"));
        tx(() -> e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", goods, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null));
        tx(() -> e.refs.create("mm", MmW1.VENDOR_TAX, new ReferenceService.Change(msme, true, Map.of("msmeRegistered", true)), user));

        PayablesService payables = new PayablesService(subledger, companies, e.termsService, config);
        FiVendorPayablesAdapter msmeSource = new FiVendorPayablesAdapter(payables, config);
        FiSupplierPaymentsAdapter paySource = new FiSupplierPaymentsAdapter(payables, config);
        MmW2Service mmW2 = new MmW2Service(records, config, e.stock, md, () -> e.engine);
        mmW2.setPayables(List.of(new com.alphaxine.alphavyne.mm.internal.service.UnavailableVendorPayables(), msmeSource));
        LocalDate asOf = LocalDate.parse("2026-11-19");

        java.util.function.BiFunction<String, Object[], Doc> invoice = (vendor, a) -> {
            String no = (String) a[0], date = (String) a[1];
            long qty = (Long) a[2];
            Doc po = tx(() -> e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", date, "currency", "INR"), List.of(ErpEnv.m("material", goods, "qty", qty, "uom", "EA", "unitPrice", 1_000L))));
            tx(() -> e.act("mm", MmDocTypes.PO, po.number(), "release", user));
            Doc gr = tx(() -> e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", date), List.of(ErpEnv.m("poLine", 1L, "qty", qty))));
            tx(() -> e.act("mm", MmDocTypes.GR, gr.number(), "post", user));
            Doc iv = tx(() -> e.create("mm", MmDocTypes.IV, ErpEnv.m("companyCode", "1000", "po", po.number(), "vendor", vendor, "invoiceNumber", no, "invoiceDate", date, "docDate", date, "currency", "INR", "grossAmount", qty * 1_000L),
                    List.of(ErpEnv.m("poLine", 1L, "qty", qty, "unitPrice", 1_000L))));
            return tx(() -> e.act("mm", MmDocTypes.IV, iv.number(), "post", user));
        };
        invoice.apply(msme, new Object[]{"INV-A", "2026-08-01", 10L});
        invoice.apply(msme, new Object[]{"INV-B", "2026-11-10", 4L});
        invoice.apply(other, new Object[]{"INV-C", "2026-08-01", 6L});

        step("the read side returns the open vendor invoices from the real sub-ledger with the vendor's own invoice number and the term due date", () -> {
            var all = tx(() -> payables.invoices(null, null, false));
            assertEquals(3, all.size());
            var mine = tx(() -> payables.invoices("1000", msme, false));
            assertEquals(2, mine.size());
            assertEquals("INV-A", mine.get(0).reference());
            assertEquals(10_000L, mine.get(0).open());
            assertEquals(LocalDate.parse("2026-08-31"), mine.get(0).dueDate());
        });

        step("MM-084 fails closed while the switch or the day count is missing, then lists only the MSME vendor's invoices older than the limit", () -> {
            assertThrows(PlatformException.Conflict.class, () -> tx(() -> mmW2.msmeOverdue("1000", asOf)));
            config.values.put(MmW2.CFG_MSME, true);
            assertThrows(PlatformException.Conflict.class, () -> tx(() -> mmW2.msmeOverdue("1000", asOf)), "no day count");
            config.values.put(MmW2.CFG_MSME_DAYS, 45L);
            Map<String, Object> r = tx(() -> mmW2.msmeOverdue("1000", asOf));
            assertEquals(1, r.get("count"));
            assertEquals(10_000L, r.get("open"));
            assertEquals("INV-A", ((List<Map<String, Object>>) r.get("rows")).get(0).get("invoice"));
        });

        step("SRC-047 fails closed while the switch is off and then returns the supplier's own invoices as OPEN and no other vendor's", () -> {
            assertThrows(IllegalStateException.class, () -> paySource.forVendor(msme));
            config.values.put(SrcW2.CFG_PORTAL_PAYMENTS, true);
            List<SupplierPayments.Payment> rows = tx(() -> paySource.forVendor(msme));
            assertEquals(2, rows.size());
            assertTrue(rows.stream().allMatch(p -> "OPEN".equals(p.status())));
            assertEquals(Set.of("INV-A", "INV-B"), rows.stream().map(SupplierPayments.Payment::invoiceRef).collect(java.util.stream.Collectors.toSet()));
        });

        step("a payment run clears the invoices: SRC-047 shows PAID with the payment date and reference, MM-084 no longer lists them", () -> {
            Doc run = tx(() -> e.create("fi", "PAYRUN", ErpEnv.m("companyCode", "1000", "dueUntil", "2026-12-19", "postingDate", "2026-11-19"), null));
            tx(() -> e.act("fi", "PAYRUN", run.number(), "propose", user));
            tx(() -> e.act("fi", "PAYRUN", run.number(), "post", user));
            List<SupplierPayments.Payment> rows = tx(() -> paySource.forVendor(msme));
            assertEquals(2, rows.size());
            for (SupplierPayments.Payment p : rows) {
                assertEquals("PAID", p.status());
                assertEquals("2026-11-19", p.paidOn());
                assertTrue(p.paymentRef() != null && !p.paymentRef().isBlank());
            }
            assertEquals(0, tx(() -> mmW2.msmeOverdue("1000", asOf)).get("count"));
        });
        System.out.println("PASS  wave 2 integration scenario (" + steps + " steps)");
    }
}
