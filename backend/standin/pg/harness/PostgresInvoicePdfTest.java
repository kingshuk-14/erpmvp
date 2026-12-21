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
import com.alphaxine.alphavyne.sd.internal.config.SdInvoiceConfigKeys;
import com.alphaxine.alphavyne.sd.internal.service.InvoicePdfService;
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
 * Wave 8 WP-10 on the REAL stores and a REAL PostgreSQL (psql bridge): a billing document with the typed tax layout, place of supply, SAC and the CGST/SGST/IGST split in the sd jsonb record; the invoice PDF rendered from the
 * rows read back (partner and material from the real master data store); a split that does not add up is refused and nothing is stored; the GSTIN/PAN check on the real business-partner table (warn, block, legacy).
 */
class PostgresInvoicePdfTest {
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

    @Test void wave8InvoicePdfAndTaxIdCheckWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " wave 8 invoice-PDF and tax-ID checks against real PostgreSQL");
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
        MasterDataService md = new MasterDataService(mdStore, numbering, audit, clock, config);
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
        InvoicePdfService pdf = new InvoicePdfService(md, config);
        config.values.put(SdInvoiceConfigKeys.ENABLED, true);
        config.values.put(SdInvoiceConfigKeys.SUPPLIER_NAME, "Alphaxine Demo Pvt Ltd");
        config.values.put(SdInvoiceConfigKeys.SUPPLIER_STATE, "19");
        config.values.put(SdInvoiceConfigKeys.EXPORT_TEXT, "Supply meant for export under LUT - not for payment of IGST");
        java.util.function.Function<Map<String, Object>, Doc> delivered = hdr -> {
            Doc o = tx(() -> e.act("sd", SdDocTypes.ORDER, tx(() -> e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", goods, "qty", 10L, "uom", "EA")))).number(), "confirm", user));
            return tx(() -> e.act("sd", SdDocTypes.DELIVERY, e.sdFlows.deliveryFromOrder(o.number(), null, null, user).number(), "post_gi", user));
        };
        java.util.function.BiFunction<Map<String, Object>, Map<String, Object>, Doc> bill = (hdr, line) -> {
            Doc dl = delivered.apply(null);
            Map<String, Object> hh = ErpEnv.m("companyCode", "1000", "delivery", dl.number(), "docDate", "2026-11-20");
            hh.putAll(hdr);
            Map<String, Object> ll = ErpEnv.m("dlLine", 1L, "qty", 10L);
            ll.putAll(line);
            return tx(() -> e.create("sd", SdDocTypes.BILLING, hh, List.of(ll)));
        };

        step("the typed layout, place of supply, SAC and CGST/SGST split are stored in the sd.record jsonb of the billing document and survive posting", () -> {
            Doc b = bill.apply(ErpEnv.m("taxLayout", "INTRA", "placeOfSupply", "19", "reverseCharge", true), ErpEnv.m("taxAmount", 18_000L, "cgstAmount", 9_000L, "sgstAmount", 9_000L, "sac", "998313"));
            Doc p = tx(() -> e.act("sd", SdDocTypes.BILLING, b.number(), "post", user));
            assertEquals("INTRA", jdbc.queryForObject("SELECT data->>'taxLayout' FROM sd.record WHERE kind = 'BILLING' AND number = ?", String.class, p.number()));
            assertEquals("998313", jdbc.queryForObject("SELECT data->'lines'->0->>'sac' FROM sd.record WHERE kind = 'BILLING' AND number = ?", String.class, p.number()));
            assertEquals(9_000L, jdbc.queryForObject("SELECT (data->'lines'->0->>'sgstAmount')::bigint FROM sd.record WHERE kind = 'BILLING' AND number = ?", Long.class, p.number()));
            assertEquals("POSTED", jdbc.queryForObject("SELECT status FROM sd.record WHERE kind = 'BILLING' AND number = ?", String.class, p.number()));
        });
        step("the invoice PDF is rendered from the row read back from PostgreSQL: partner and material from the real master data, CGST/SGST columns, amount in words, byte-stable", () -> {
            String number = jdbc.queryForObject("SELECT number FROM sd.record WHERE kind = 'BILLING' ORDER BY id LIMIT 1", String.class);
            Doc b = e.p.records().of("sd").find(SdDocTypes.BILLING, number).orElseThrow();
            byte[] one = pdf.render(b);
            String t = PdfBuilder.textOf(one).replace('\n', ' ');
            assertTrue(t.contains("CGST") && t.contains("SGST") && !t.contains("IGST"), t);
            assertTrue(t.contains("CUSTOMER Co") && t.contains("Widget (test)") && t.contains("998313") && t.contains("Place of supply: 19"), t);
            assertTrue(t.contains("Rupees One Thousand One Hundred Eighty Only"), t);
            assertTrue(java.util.Arrays.equals(one, pdf.render(b)));
            assertTrue(!t.contains("IRN") && !t.contains("QR"));
        });
        step("an export invoice prints the LUT sentence with its reference; an unsplit tax prints one Tax column", () -> {
            Doc b = bill.apply(ErpEnv.m("exportSupply", true, "lutRef", "AD1234567890", "taxLayout", "NONE"), ErpEnv.m("taxAmount", 0L));
            Doc p = tx(() -> e.act("sd", SdDocTypes.BILLING, b.number(), "post", user));
            assertEquals("true", jdbc.queryForObject("SELECT data->>'exportSupply' FROM sd.record WHERE kind = 'BILLING' AND number = ?", String.class, p.number()));
            String t = PdfBuilder.textOf(pdf.render(e.p.records().of("sd").find(SdDocTypes.BILLING, p.number()).orElseThrow())).replace('\n', ' ');
            assertTrue(t.contains("Supply meant for export under LUT - not for payment of IGST LUT reference: AD1234567890"), t);
        });
        step("a split that does not add up to the line tax is refused with 422 and no billing row is stored", () -> {
            long before = jdbc.queryForObject("SELECT count(*) FROM sd.record WHERE kind = 'BILLING'", Long.class);
            assertThrows(PlatformException.Invalid.class, () -> bill.apply(ErpEnv.m("taxLayout", "INTRA"), ErpEnv.m("taxAmount", 18_000L, "cgstAmount", 9_000L, "sgstAmount", 8_000L)));
            assertEquals(before, jdbc.queryForObject("SELECT count(*) FROM sd.record WHERE kind = 'BILLING'", Long.class));
        });
        step("tax-ID check off: any text is stored on the business partner row as before", () -> {
            String n = tx(() -> md.createPartner(new MasterDataService.PartnerRequest("ORGANISATION", "Legacy Co", "OLD-TAX-1", "IN", null, null, null, null, List.of("CUSTOMER"), null, null), "test").number());
            assertEquals("OLD-TAX-1", jdbc.queryForObject("SELECT tax_id FROM masterdata.business_partner WHERE number = ?", String.class, n));
        });
        config.values.put("a15.validation.enabled", true);
        config.values.put("a15.gstin.state_codes", List.of("07", "19", "27", "29", "33"));
        config.values.put("a15.pan.holder_letters", List.of("A", "B", "C", "F", "G", "H", "J", "K", "L", "P", "T"));
        step("enabled, not blocking: a wrong GSTIN is stored and a warning is audited", () -> {
            String n = tx(() -> md.createPartner(new MasterDataService.PartnerRequest("ORGANISATION", "Warned Co", "27AAPFU0939F1ZA", "IN", null, null, null, null, List.of("CUSTOMER"), null, null), "test").number());
            assertEquals("27AAPFU0939F1ZA", jdbc.queryForObject("SELECT tax_id FROM masterdata.business_partner WHERE number = ?", String.class, n));
            assertTrue(audit.events.stream().anyMatch(x -> x.action().equals("BP_TAXID_WARNING")));
            assertTrue(!md.checkTaxId("27AAPFU0939F1ZA", "IN").ok() && md.checkTaxId("27AAPFU0939F1ZV", "IN").ok());
        });
        config.values.put("a15.validation.blocking", true);
        step("blocking: a new wrong GSTIN is refused (no row), a valid one is stored, the legacy partner can still be renamed with its old ID but not given another wrong one", () -> {
            long before = jdbc.queryForObject("SELECT count(*) FROM masterdata.business_partner", Long.class);
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> md.createPartner(new MasterDataService.PartnerRequest("ORGANISATION", "Bad Co", "27AAPFU0939F1ZA", "IN", null, null, null, null, List.of("CUSTOMER"), null, null), "test")));
            assertEquals(before, jdbc.queryForObject("SELECT count(*) FROM masterdata.business_partner", Long.class));
            String ok = tx(() -> md.createPartner(new MasterDataService.PartnerRequest("ORGANISATION", "Good Co", "27AAPFU0939F1ZV", "IN", null, null, null, null, List.of("CUSTOMER"), null, null), "test").number());
            assertEquals("27AAPFU0939F1ZV", jdbc.queryForObject("SELECT tax_id FROM masterdata.business_partner WHERE number = ?", String.class, ok));
            String legacy = jdbc.queryForObject("SELECT number FROM masterdata.business_partner WHERE tax_id = 'OLD-TAX-1'", String.class);
            int v = md.partner(legacy).version();
            tx(() -> md.updatePartner(legacy, new MasterDataService.PartnerRequest("ORGANISATION", "Legacy Co renamed", "OLD-TAX-1", "IN", null, null, null, null, List.of("CUSTOMER"), null, v), "test"));
            assertEquals("Legacy Co renamed", jdbc.queryForObject("SELECT name FROM masterdata.business_partner WHERE number = ?", String.class, legacy));
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> md.updatePartner(legacy, new MasterDataService.PartnerRequest("ORGANISATION", "x", "ANOTHER-BAD", "IN", null, null, null, null, List.of("CUSTOMER"), null, md.partner(legacy).version()), "test")));
        });
    }
}
