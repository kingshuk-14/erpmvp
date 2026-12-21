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
import com.alphaxine.alphavyne.mm.api.PoTransmission;
import com.alphaxine.alphavyne.mm.internal.config.MmPoPdfConfigKeys;
import com.alphaxine.alphavyne.mm.internal.service.NoopPoTransmission;
import com.alphaxine.alphavyne.mm.internal.service.PoPdfService;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder;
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
 * Wave 8 WP-09 on the REAL stores and a REAL PostgreSQL (psql bridge): a purchase order with HSN/SAC and tax as entered in the mm jsonb record, released by an approver (releasedBy / releasedAt stored), the PDF rendered from the
 * rows read back (vendor from the real master data), the flag off refusal, the no-op send hook that leaves the row untouched, and a send through a channel that marks the row transmitted inside a transaction.
 */
class PostgresPoPdfTest {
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

    @Test void wave8PoPdfWorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " wave 8 purchase-order PDF checks against real PostgreSQL");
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
        tx(() -> e.create("sd", SdDocTypes.CONDITION, ErpEnv.m("conditionType", "PRICE", "material", goods, "validFrom", "2026-01-01", "value", 10_000L), null));
        List<PoTransmission> channels = new ArrayList<>(List.of(new NoopPoTransmission()));
        PoPdfService pdf = new PoPdfService(records, md, config, audit, clock, channels);
        String vend = tx(() -> md.createPartner(new MasterDataService.PartnerRequest("ORGANISATION", "Bharat Components Pvt Ltd", "19AAPFU0939F1ZV", "IN", "orders@bharat.example", null, "Howrah", "12 Foundry Road", List.of("VENDOR"), null, null), "test").number());
        Doc[] po = new Doc[1];

        step("an order with HSN/SAC and tax as entered is stored in the mm jsonb record; releasing it by an approver stores who and when", () -> {
            Doc d = tx(() -> e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vend, "docDate", "2026-11-19", "currency", "INR", "paymentTerms", "30 days net"),
                    List.of(ErpEnv.m("material", goods, "qty", 10L, "uom", "EA", "unitPrice", 12_345L, "deliveryDate", "2026-12-15", "hsnSac", "8481", "taxAmount", 22_221L))));
            assertEquals("8481", jdbc.queryForObject("SELECT data->'lines'->0->>'hsnSac' FROM mm.record WHERE kind = 'PO' AND number = ?", String.class, d.number()));
            assertEquals(22_221L, jdbc.queryForObject("SELECT (data->'lines'->0->>'taxAmount')::bigint FROM mm.record WHERE kind = 'PO' AND number = ?", Long.class, d.number()));
            po[0] = tx(() -> e.engine.transition("mm", MmDocTypes.PO, d.number(), "release", Map.of(), e.approver));
            assertEquals("Approver", jdbc.queryForObject("SELECT data->>'releasedBy' FROM mm.record WHERE kind = 'PO' AND number = ?", String.class, d.number()));
            assertEquals("2026-11-19T09:30:00Z", jdbc.queryForObject("SELECT data->>'releasedAt' FROM mm.record WHERE kind = 'PO' AND number = ?", String.class, d.number()));
            assertEquals("RELEASED", jdbc.queryForObject("SELECT status FROM mm.record WHERE kind = 'PO' AND number = ?", String.class, d.number()));
        });
        step("flag off: the PDF is refused; flag on: it is rendered from the row read back, with the real vendor, HSN/SAC, tax as entered, words and the releasing approver, byte-stable", () -> {
            Doc row = records.of("mm").find(MmDocTypes.PO, po[0].number()).orElseThrow();
            assertThrows(PlatformException.Invalid.class, () -> pdf.render(row));
            config.values.put(MmPoPdfConfigKeys.ENABLED, true);
            config.values.put(MmPoPdfConfigKeys.NAME, "Alphaxine Demo Pvt Ltd");
            config.values.put(MmPoPdfConfigKeys.TERMS, "1. Goods must match the specification.");
            byte[] one = pdf.render(row);
            String t = PdfBuilder.textOf(one).replace('\n', ' ');
            assertTrue(t.contains("Bharat Components Pvt Ltd") && t.contains("12 Foundry Road") && t.contains("8481") && t.contains("Widget (test)"), t);
            assertTrue(t.contains("1,234.50") && t.contains("222.21") && t.contains("1,456.71"), t);
            assertTrue(t.contains("Rupees One Thousand Four Hundred Fifty Six and Seventy One Paise Only"), t);
            assertTrue(t.contains("Released by: Approver") && t.contains("Released at: 2026-11-19 09:30:00 UTC") && t.contains("1. Goods must match the specification."), t);
            assertTrue(java.util.Arrays.equals(one, pdf.render(row)));
        });
        step("sending with only the no-op placeholder changes nothing in the row", () -> {
            Doc row = records.of("mm").find(MmDocTypes.PO, po[0].number()).orElseThrow();
            PoPdfService.SendResult r = tx(() -> pdf.send(row, "buyer"));
            assertTrue(!r.sent() && r.detail().contains("No e-mail channel"));
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM mm.record WHERE kind = 'PO' AND jsonb_exists(data, 'transmittedAt')", Long.class).intValue());
        });
        step("sending through a channel stores transmittedAt, transmittedTo and the channel reference on the row and audits it", () -> {
            channels.add(new PoTransmission() {
                @Override public boolean available() { return true; }
                @Override public Outcome send(Message m) { return new Outcome(true, "MSG-7", "Queued."); }
            });
            Doc row = records.of("mm").find(MmDocTypes.PO, po[0].number()).orElseThrow();
            PoPdfService.SendResult r = tx(() -> pdf.send(row, "buyer"));
            assertTrue(r.sent());
            assertEquals("orders@bharat.example", jdbc.queryForObject("SELECT data->>'transmittedTo' FROM mm.record WHERE kind = 'PO' AND number = ?", String.class, row.number()));
            assertEquals("MSG-7", jdbc.queryForObject("SELECT data->>'transmittedRef' FROM mm.record WHERE kind = 'PO' AND number = ?", String.class, row.number()));
            assertEquals("RELEASED", jdbc.queryForObject("SELECT status FROM mm.record WHERE kind = 'PO' AND number = ?", String.class, row.number()));
            assertTrue(audit.events.stream().anyMatch(x -> x.action().equals("PO_TRANSMITTED")));
        });
    }
}
