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
import com.alphaxine.alphavyne.src.internal.service.SrcCore;
import com.alphaxine.alphavyne.src.internal.service.SrcHooks;
import com.alphaxine.alphavyne.src.internal.service.SrcKit;
import com.alphaxine.alphavyne.src.internal.service.PortalService;
import com.alphaxine.alphavyne.p2p.FakeLogins;
import com.alphaxine.alphavyne.mm.internal.service.ProcurementFactsService;
import com.alphaxine.alphavyne.qm.internal.service.QualityFactsService;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import com.alphaxine.alphavyne.wm.internal.service.WarehouseService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import com.alphaxine.alphavyne.mm.api.MmB2;
import com.alphaxine.alphavyne.mm.api.MmB2Types;
import com.alphaxine.alphavyne.src.api.SrcB2;
import com.alphaxine.alphavyne.src.internal.service.SrcB2Reports;
import com.alphaxine.alphavyne.src.internal.service.SrcB2Service;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
/** Wave B2 purchasing and sourcing (sealed bids, total cost of ownership, best and final offers, evaluator scoring, constraints) with the REAL stores on a REAL PostgreSQL. */
class PostgresWaveB2Test {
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

    @Test void waveB2WorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " wave B2 checks against real PostgreSQL");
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
        config.values.put(MmConfigKeys.PRICE_CONTROL, "MOVING_AVERAGE");
        config.values.put(MmConfigKeys.PRICE_TOL, 0L); config.values.put(MmConfigKeys.VALUE_TOL, 0L); config.values.put(MmConfigKeys.QTY_TOL, 0L); config.values.put(MmConfigKeys.OVER_DELIVERY, 0L);
        config.values.put("fi.ap.payment_terms_days", 30L);
        for (var k : new MmConfigKeys().keys()) if (k.defaultValue() != null) config.values.putIfAbsent(k.key(), k.defaultValue());
        config.values.put(MmConfigKeys.PRICE_CONTROL, "MOVING_AVERAGE");
        List<DocTypeProvider> types = List.of(new FiDocTypes(), new MmDocTypes(), new WmDocTypes(), new SrcDocTypes(), new com.alphaxine.alphavyne.mm.api.MmAwardTypes());
        OutboxService outbox = new OutboxService(records, new ArrayList<>(), clock);
        WorkflowService wf = new WorkflowService(records, numbering, audit, clock, List.of(new WorkflowPermissions()));
        SourcingService sourcing = new SourcingService(records, numbering, links, md, md, config, audit, clock);
        for (var k : new com.alphaxine.alphavyne.src.internal.config.SrcB2Config().keys()) config.values.putIfAbsent(k.key(), k.defaultValue());
        for (var k : new com.alphaxine.alphavyne.mm.internal.config.MmB2Config().keys()) config.values.putIfAbsent(k.key(), k.defaultValue());
        for (var k : new com.alphaxine.alphavyne.src.internal.config.SrcConfigKeys().keys()) if (k.defaultValue() != null) config.values.putIfAbsent(k.key(), k.defaultValue());
        FakeLogins logins = new FakeLogins();
        SrcKit srcKit = SrcKit.build(new SrcCore(records, numbering, config, audit, links, md, clock), new ProcurementFactsService(records), new QualityFactsService(records, config), logins);
        WarehouseService warehouse = new WarehouseService(records, numbering, audit, clock);
        StockService stock = new StockService(records, numbering, config, audit, warehouse, clock);
        PurchaseRules rules = new PurchaseRules(records, org, sourcing, audit, clock);
        ReceivingService receiving = new ReceivingService(records, posting, links, stock, rules, config, null, new com.alphaxine.alphavyne.mm.internal.service.QualityReceipt(records, stock, config, clock));
        InvoiceService invoices = new InvoiceService(records, posting, links, rules, config, md, new com.alphaxine.alphavyne.fi.internal.service.TaxService(records, config), new com.alphaxine.alphavyne.fi.internal.service.GstService(records, config, new com.alphaxine.alphavyne.fi.internal.service.TaxService(records, config), clock));
        com.alphaxine.alphavyne.mm.internal.service.ReservationService reservations = new com.alphaxine.alphavyne.mm.internal.service.ReservationService(records, stock, config, org, List.of(), links, numbering, audit, clock);
        MovementService movements = new MovementService(stock, posting, reservations);
        PaymentRunService payruns = new PaymentRunService(subledger, posting, config, org, records);
        SrcB2Service srcB2 = new SrcB2Service(srcKit.core());
        sourcing.setB2(srcB2);
        SrcHooks.Router router = new SrcHooks.Router(sourcing, srcKit);
        router.setB2(srcB2);
        com.alphaxine.alphavyne.mm.internal.service.MmB2Rules mmB2 = new com.alphaxine.alphavyne.mm.internal.service.MmB2Rules(records, config);
        rules.setB2(mmB2);
        com.alphaxine.alphavyne.mm.internal.service.MmB2Docs mmDocs = new com.alphaxine.alphavyne.mm.internal.service.MmB2Docs(records, config, rules);
        List<DocHook> hooks = List.of(router, new MmHooks.B2DocHook(mmDocs), new MmHooks.SetupHook(stock), new MmHooks.PrHook(rules, mmB2), new MmHooks.PoHook(rules, List.of(), mmB2), new MmHooks.GrHook(receiving), new MmHooks.IvHook(invoices),
                new MmHooks.MoveHook(movements), new MmHooks.ResvHook(reservations), new FiPayRunHook(payruns),
                new MmHooks.StoHook(new com.alphaxine.alphavyne.mm.internal.service.TransferOrderService(stock, org)));
        DocEngineImpl engine = new DocEngineImpl(types, hooks, records, numbering, links, audit, wf, outbox, md, org, clock);
        ReferenceService refs = new ReferenceService(types, records, engine, audit, clock);
        for (DocTypeProvider p : types) for (var t : p.docTypes()) tx(() -> numbering.ensureRange(t.numberKey(), "*", 0, t.prefix() + "-", 7, "test"));
        tx(() -> numbering.ensureRange(StockService.MATDOC_RANGE, "*", 0, "MD-", 9, "test"));
        tx(() -> numbering.ensureRange(WorkflowService.CHAIN_RANGE, "*", 0, "CH-", 6, "t"));
        tx(() -> numbering.ensureRange(WorkflowService.REQUEST_RANGE, "*", 0, "AR-", 8, "t"));

        Set<String> all = new java.util.LinkedHashSet<>();
        for (var p : List.of(new com.alphaxine.alphavyne.src.api.SrcPermissions(), new com.alphaxine.alphavyne.src.api.SrcB2Permissions(), new com.alphaxine.alphavyne.mm.api.MmAwardPermissions(), new com.alphaxine.alphavyne.mm.api.MmB2Permissions(), new com.alphaxine.alphavyne.fi.api.FiPermissions(), new com.alphaxine.alphavyne.fi.api.FiAssetPermissions(), new com.alphaxine.alphavyne.mm.api.MmPermissions(), new com.alphaxine.alphavyne.platform.records.api.RecordPermissions()))
            p.permissions().forEach(d -> all.add(d.code()));
        Principal user = new Principal("u1", "buyer", "Buyer", all, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));

        String vendor = tx(() -> md.createPartner(new MasterDataService.PartnerRequest("ORGANISATION", "Vendor Co", null, "IN", null, null, null, null, List.of("VENDOR"), null, null), "test").number());
        String material = tx(() -> md.createMaterial(new MasterDataService.MaterialRequest("Steel sheet (pg test)", "RAW", "KG", null, null), "test").number());
        String vendor2 = tx(() -> md.createPartner(new MasterDataService.PartnerRequest("ORGANISATION", "Vendor Two", null, "IN", null, null, null, null, List.of("VENDOR"), null, null), "test").number());
        Principal second = new Principal("u2", "second", "Second", all, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
        config.values.put(SrcB2.CFG_SEALED, true); config.values.put(SrcB2.CFG_TCO, true); config.values.put(SrcB2.CFG_BAFO, true); config.values.put(SrcB2.CFG_TEAM, true); config.values.put(SrcB2.CFG_CONTRACT, true);
        String[] rfq = new String[1];
        String[] bids = new String[2];
        step("sealed event: bids are hidden by the JSONB-backed visibility check until two different people open them", () -> {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("title", "Sealed pg"); h.put("currency", "INR"); h.put("docDate", "2026-11-19"); h.put("deadline", "2026-11-19"); h.put("sealed", true);
            rfq[0] = tx(() -> engine.create("src", SrcDocTypes.RFQ, h, List.of(Data.mapOf("material", material, "qty", 10L, "uom", "KG")), user)).number();
            tx(() -> engine.transition("src", SrcDocTypes.RFQ, rfq[0], "invite", Map.of("vendor", vendor), user));
            tx(() -> engine.transition("src", SrcDocTypes.RFQ, rfq[0], "invite", Map.of("vendor", vendor2), user));
            tx(() -> engine.transition("src", SrcDocTypes.RFQ, rfq[0], "publish", Map.of(), user));
            int i = 0;
            for (String v : new String[] {vendor, vendor2}) {
                Map<String, Object> bh = new LinkedHashMap<>();
                bh.put("rfq", rfq[0]); bh.put("companyCode", "1000"); bh.put("vendor", v); bh.put("docDate", "2026-11-19"); bh.put("currency", "INR"); bh.put("validUntil", "2027-01-31"); bh.put("leadTimeDays", 10L);
                if (i == 1) bh.put("freight", 2_000L);
                Doc b = tx(() -> engine.create("src", SrcDocTypes.BID, bh, List.of(Data.mapOf("rfqLine", 1L, "unitPrice", 5_000L)), user));
                bids[i++] = tx(() -> engine.transition("src", SrcDocTypes.BID, b.number(), "submit", Map.of(), user)).number();
            }
            tx(() -> engine.transition("src", SrcDocTypes.RFQ, rfq[0], "close", Map.of(), user));
            assertThrows(PlatformException.NotFound.class, () -> engine.get("src", SrcDocTypes.BID, bids[0], second));
            assertThrows(PlatformException.Conflict.class, () -> sourcing.compare(rfq[0]));
            tx(() -> engine.transition("src", SrcDocTypes.RFQ, rfq[0], "open_bids", Map.of("envelope", "COMMERCIAL"), user));
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> engine.transition("src", SrcDocTypes.RFQ, rfq[0], "open_bids", Map.of("envelope", "COMMERCIAL"), user)));
            tx(() -> engine.transition("src", SrcDocTypes.RFQ, rfq[0], "open_bids", Map.of("envelope", "COMMERCIAL"), second));
            SourcingService.Comparison c = sourcing.compare(rfq[0]);
            assertEquals(2, c.bids().size());
            assertEquals(bids[0], c.recommendedBid(), "total cost of ownership: the second supplier's freight makes it dearer");
        });
        step("best and final offer starts another round; only the latest bid of a vendor is compared", () -> {
            tx(() -> engine.transition("src", SrcDocTypes.RFQ, rfq[0], "request_bafo", Map.of("newDeadline", "2026-11-30"), user));
            Map<String, Object> bh = new LinkedHashMap<>();
            bh.put("rfq", rfq[0]); bh.put("companyCode", "1000"); bh.put("vendor", vendor2); bh.put("docDate", "2026-11-19"); bh.put("currency", "INR"); bh.put("validUntil", "2027-01-31"); bh.put("leadTimeDays", 10L);
            Doc b = tx(() -> engine.create("src", SrcDocTypes.BID, bh, List.of(Data.mapOf("rfqLine", 1L, "unitPrice", 4_500L)), user));
            tx(() -> engine.transition("src", SrcDocTypes.BID, b.number(), "submit", Map.of(), user));
            tx(() -> engine.transition("src", SrcDocTypes.RFQ, rfq[0], "close", Map.of(), user));
            config.values.put(SrcB2.CFG_SEALED, false);   // the fixed test clock never reaches the new deadline, so the opening cannot be recorded; the round logic is what is checked here
            assertEquals(b.number(), sourcing.compare(rfq[0]).recommendedBid());
            assertEquals(2, sourcing.compare(rfq[0]).bids().size());
        });
        step("evaluator scoring: one live scoring per evaluator (unique index), a second is refused", () -> {
            String ev = tx(() -> engine.create("src", SrcB2.EVAL, Map.of("rfq", rfq[0], "coi", "NONE"), List.of(Data.mapOf("bid", bids[0], "score", 80L)), user)).number();
            tx(() -> engine.transition("src", SrcB2.EVAL, ev, "submit", Map.of(), user));
            assertThrows(RuntimeException.class, () -> tx(() -> engine.create("src", SrcB2.EVAL, Map.of("rfq", rfq[0], "coi", "NONE"), List.of(Data.mapOf("bid", bids[0], "score", 70L)), user)));
            assertEquals(80L, srcB2.teamScore(engine.get("src", SrcDocTypes.RFQ, rfq[0], user), bids[0]));
        });
        step("check constraints refuse malformed attestation, corrective action and service catalogue rows", () -> {
            assertThrows(RuntimeException.class, () -> tx(() -> srcKit.core().insert(SrcB2.ATTEST, "ACTIVE", null, null, null, 0, Map.of("attestType", "OTHER", "person", "x"), "t")));
            assertThrows(RuntimeException.class, () -> tx(() -> srcKit.core().insert(SrcB2.CAR, "OPEN", null, vendor, null, 0, Map.of("vendor", vendor, "issue", "x", "severity", "EXTREME"), "t")));
            assertThrows(RuntimeException.class, () -> tx(() -> refs.create("src", SrcB2.R_SVC, new ReferenceService.Change("CONS1", true, Map.of("name", "Consulting", "uom", " ")), user)));
            tx(() -> refs.create("src", SrcB2.R_SVC, new ReferenceService.Change("CONS1", true, Map.of("name", "Consulting", "uom", "HR", "indicativeRate", 9_000L)), user));
            assertEquals(1, new SrcB2Reports(srcKit.core(), new ProcurementFactsService(records)).serviceCatalogue().size());
        });
        step("purchasing: source list rows are checked by the database and a blocked vendor is refused on an order", () -> {
            assertThrows(RuntimeException.class, () -> tx(() -> refs.create("mm", MmB2Types.SOURCE_LIST, new ReferenceService.Change("SL-BAD", true, Map.of("material", material, "plant", "1010", "vendor", vendor, "usage", "ALLOWED", "validFrom", "2026-02-01", "validTo", "2026-01-01")), user)));
            tx(() -> refs.create("mm", MmB2Types.SOURCE_LIST, new ReferenceService.Change("SL-1", true, Map.of("material", material, "plant", "1010", "vendor", vendor2, "usage", "BLOCKED", "validFrom", "2026-01-01", "validTo", "2026-12-31")), user));
            config.values.put(MmB2.CFG_SOURCE_LIST, true);
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("vendor", vendor2); h.put("docDate", "2026-11-19"); h.put("currency", "INR");
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> engine.create("mm", MmDocTypes.PO, h, List.of(Data.mapOf("material", material, "qty", 5L, "uom", "KG", "unitPrice", 5_000L)), user)));
            config.values.put(MmB2.CFG_SOURCE_LIST, false);
        });
    }
}
