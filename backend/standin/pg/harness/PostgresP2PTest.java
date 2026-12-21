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
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** Procure-to-pay (PO, goods receipt, invoice with three-way match, payment run) with the REAL stores on a REAL PostgreSQL. */
class PostgresP2PTest {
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

    @Test void procureToPayWorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " procure-to-pay checks against real PostgreSQL");
    }

    @SuppressWarnings("unchecked")
    static <T> T make(String cls, JdbcTemplate jdbc) throws Exception {
        var k = Class.forName(cls).getDeclaredConstructor(JdbcTemplate.class);
        k.setAccessible(true);
        return (T) k.newInstance(jdbc);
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
        List<DocTypeProvider> types = List.of(new FiDocTypes(), new MmDocTypes(), new WmDocTypes(), new SrcDocTypes());
        OutboxService outbox = new OutboxService(records, new ArrayList<>(), clock);
        WorkflowService wf = new WorkflowService(records, numbering, audit, clock, List.of(new WorkflowPermissions()));
        SourcingService sourcing = new SourcingService(records, numbering, links, md, md, config, audit, clock);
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
        List<DocHook> hooks = List.of(new SrcHooks.Router(sourcing, srcKit), new MmHooks.SetupHook(stock), new MmHooks.PrHook(rules), new MmHooks.PoHook(rules), new MmHooks.GrHook(receiving), new MmHooks.IvHook(invoices),
                new MmHooks.MoveHook(movements), new MmHooks.ResvHook(reservations), new FiPayRunHook(payruns),
                new MmHooks.StoHook(new com.alphaxine.alphavyne.mm.internal.service.TransferOrderService(stock, org)));
        DocEngineImpl engine = new DocEngineImpl(types, hooks, records, numbering, links, audit, wf, outbox, md, org, clock);
        ReferenceService refs = new ReferenceService(types, records, engine, audit, clock);
        for (DocTypeProvider p : types) for (var t : p.docTypes()) tx(() -> numbering.ensureRange(t.numberKey(), "*", 0, t.prefix() + "-", 7, "test"));
        tx(() -> numbering.ensureRange(StockService.MATDOC_RANGE, "*", 0, "MD-", 9, "test"));
        tx(() -> numbering.ensureRange(WorkflowService.CHAIN_RANGE, "*", 0, "CH-", 6, "t"));
        tx(() -> numbering.ensureRange(WorkflowService.REQUEST_RANGE, "*", 0, "AR-", 8, "t"));

        Set<String> all = new java.util.LinkedHashSet<>();
        for (var p : List.of(new com.alphaxine.alphavyne.src.api.SrcPermissions(), new com.alphaxine.alphavyne.fi.api.FiPermissions(), new com.alphaxine.alphavyne.fi.api.FiAssetPermissions(), new com.alphaxine.alphavyne.mm.api.MmPermissions(), new com.alphaxine.alphavyne.platform.records.api.RecordPermissions()))
            p.permissions().forEach(d -> all.add(d.code()));
        Principal user = new Principal("u1", "buyer", "Buyer", all, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));

        String vendor = tx(() -> md.createPartner(new MasterDataService.PartnerRequest("ORGANISATION", "Vendor Co", null, "IN", null, null, null, null, List.of("VENDOR"), null, null), "test").number());
        String material = tx(() -> md.createMaterial(new MasterDataService.MaterialRequest("Steel sheet (pg test)", "RAW", "KG", null, null), "test").number());
        tx(() -> refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("RM", true, Map.of("name", "Raw material")), user));

        String[] po = new String[1];
        step("material plant setup and a purchase order are created and released through the engine", () -> {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("material", material); s.put("companyCode", "1000"); s.put("plant", "1010"); s.put("currency", "INR"); s.put("valuationClass", "RM");
            tx(() -> engine.create("mm", MmDocTypes.MATPLANT, s, null, user));
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("vendor", vendor); h.put("docDate", "2026-11-19"); h.put("currency", "INR");
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("material", material); l.put("qty", 100L); l.put("uom", "KG"); l.put("unitPrice", 5_000L);
            Doc d = tx(() -> engine.create("mm", MmDocTypes.PO, h, List.of(l), user));
            po[0] = d.number();
            assertEquals(500_000, d.amount());
            assertEquals("RELEASED", tx(() -> engine.transition("mm", MmDocTypes.PO, po[0], "release", Map.of(), user)).status());
        });

        step("goods receipt posts GR/IR and stock valuation in one transaction", () -> {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("storageLocation", "0001"); h.put("po", po[0]); h.put("docDate", "2026-11-19");
            Map<String, Object> l = new LinkedHashMap<>(); l.put("poLine", 1L); l.put("qty", 60L);
            Doc g = tx(() -> engine.create("mm", MmDocTypes.GR, h, List.of(l), user));
            assertEquals("POSTED", tx(() -> engine.transition("mm", MmDocTypes.GR, g.number(), "post", Map.of(), user)).status());
            assertEquals(300_000, balance(store, "140100"));
            assertEquals(-300_000, balance(store, "230600"));
            assertEquals(60_000, stock.overview(material, "1010").get(0).qtyMilli());
        });

        Map<String, Object> ivHead = new LinkedHashMap<>();
        step("an invoice for more than was received is refused and leaves nothing behind (rollback)", () -> {
            ivHead.put("companyCode", "1000"); ivHead.put("po", po[0]); ivHead.put("vendor", vendor); ivHead.put("invoiceNumber", "V-1"); ivHead.put("invoiceDate", "2026-11-19"); ivHead.put("docDate", "2026-11-19"); ivHead.put("currency", "INR");
            Map<String, Object> h = new LinkedHashMap<>(ivHead); h.put("grossAmount", 500_000L);
            Map<String, Object> l = new LinkedHashMap<>(); l.put("poLine", 1L); l.put("qty", 100L); l.put("unitPrice", 5_000L);
            Doc bad = tx(() -> engine.create("mm", MmDocTypes.IV, h, List.of(l), user));
            long entries = store.entries("1000").size();
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> engine.transition("mm", MmDocTypes.IV, bad.number(), "post", Map.of(), user)));
            assertEquals(entries, store.entries("1000").size());
            assertEquals("DRAFT", engine.get("mm", MmDocTypes.IV, bad.number(), user).status());
        });

        step("a clean invoice with tax posts AP, input tax and clears GR/IR; a duplicate vendor invoice number is refused", () -> {
            Map<String, Object> h = new LinkedHashMap<>(ivHead); h.put("invoiceNumber", "V-2"); h.put("grossAmount", 354_000L);
            Map<String, Object> l = new LinkedHashMap<>(); l.put("poLine", 1L); l.put("qty", 60L); l.put("unitPrice", 5_000L); l.put("taxAmount", 54_000L);
            Doc iv = tx(() -> engine.create("mm", MmDocTypes.IV, h, List.of(l), user));
            assertEquals("POSTED", tx(() -> engine.transition("mm", MmDocTypes.IV, iv.number(), "post", Map.of(), user)).status());
            assertEquals(0, balance(store, "230600"));
            assertEquals(54_000, balance(store, "170100"));
            assertEquals(-354_000, balance(store, "220100"));
            Doc dup = tx(() -> engine.create("mm", MmDocTypes.IV, h, List.of(l), user));
            assertTrue(assertThrows(PlatformException.Invalid.class, () -> tx(() -> engine.transition("mm", MmDocTypes.IV, dup.number(), "post", Map.of(), user))).getMessage().contains("duplicate"));
        });

        step("payment run proposes the due invoice, posts the payment and clears the open item", () -> {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("companyCode", "1000"); h.put("dueUntil", "2026-12-19"); h.put("postingDate", "2026-12-19");
            Doc run = tx(() -> engine.create("fi", FiDocTypes.PAYRUN, h, null, user));
            Doc proposed = tx(() -> engine.transition("fi", FiDocTypes.PAYRUN, run.number(), "propose", Map.of(), user));
            assertEquals(354_000, proposed.amount());
            assertEquals("POSTED", tx(() -> engine.transition("fi", FiDocTypes.PAYRUN, run.number(), "post", Map.of(), user)).status());
            assertEquals(0, balance(store, "220100"));
            assertEquals(-354_000, balance(store, "160200"));
            assertTrue(subledger.openItems("1000", "AP", vendor, true).isEmpty());
            var flow = links.flow(new com.alphaxine.alphavyne.platform.documents.api.DocumentRef("MM_PO", po[0]), 100);
            assertTrue(flow.stream().anyMatch(x -> x.target().type().equals("MM_GR")));
            assertTrue(flow.stream().anyMatch(x -> x.kind().name().equals("CLEARING")));
        });


        // ---- sourcing depth on the real record store: JSONB filters, partial unique indexes, immutable bids, portal isolation -------------------------------
        String[] rfp = new String[1], resp = new String[1];
        String vendor2 = tx(() -> md.createPartner(new MasterDataService.PartnerRequest("ORGANISATION", "Vendor Two", null, "IN", null, null, null, null, List.of("VENDOR"), null, null), "test").number());
        step("questionnaire RFP: the template is copied into the event, a response is auto-scored and evaluated through JSONB queries", () -> {
            Doc t = tx(() -> engine.create("src", SrcDocTypes.QNAIRE, Map.of("name", "Fit (pg)"), List.of(
                    Data.mapOf("section", "A", "question", "Certified?", "qtype", "YESNO", "weight", 60L, "mandatory", true, "knockout", true, "scoring", "YES"),
                    Data.mapOf("section", "A", "question", "OTD", "qtype", "NUMBER", "weight", 40L, "mandatory", true, "knockout", false, "scoring", ">=95")), user));
            tx(() -> engine.transition("src", SrcDocTypes.QNAIRE, t.number(), "activate", Map.of(), user));
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("title", "RFP pg"); h.put("currency", "INR"); h.put("docDate", "2026-11-19"); h.put("deadline", "2026-12-01"); h.put("rfxType", "RFP"); h.put("questionnaire", t.number());
            rfp[0] = tx(() -> engine.create("src", SrcDocTypes.RFQ, h, List.of(Data.mapOf("material", material, "qty", 10L, "uom", "KG")), user)).number();
            tx(() -> engine.transition("src", SrcDocTypes.RFQ, rfp[0], "invite", Map.of("vendor", vendor), user));
            tx(() -> engine.transition("src", SrcDocTypes.RFQ, rfp[0], "invite", Map.of("vendor", vendor2), user));
            Doc pub = tx(() -> engine.transition("src", SrcDocTypes.RFQ, rfp[0], "publish", Map.of(), user));
            assertEquals(2, ((List<?>) pub.data().get("questions")).size());
            Doc r = tx(() -> engine.create("src", SrcDocTypes.RFXRESP, Data.mapOf("rfq", rfp[0], "vendor", vendor, "companyCode", "1000"), List.of(Data.mapOf("qNo", 1L, "answer", "YES"), Data.mapOf("qNo", 2L, "answer", "99")), user));
            resp[0] = r.number();
            tx(() -> engine.transition("src", SrcDocTypes.RFXRESP, resp[0], "submit", Map.of(), user));
            Doc scored = tx(() -> engine.transition("src", SrcDocTypes.RFXRESP, resp[0], "score", Map.of(), user));
            assertEquals(10_000L, Data.lng(scored.data(), "scoreBp"));
            assertEquals(1, srcKit.questionnaires().evaluationView(engine.get("src", SrcDocTypes.RFQ, rfp[0], user)).get("responses") instanceof List<?> l ? l.size() : 0);
        });
        step("an auction records bids that nobody can rewrite, ranks them and awards a contract", () -> {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("title", "Auction pg"); h.put("companyCode", "1000"); h.put("currency", "INR"); h.put("material", material); h.put("qty", 10L); h.put("uom", "KG"); h.put("startAt", "2026-11-19T12:00:00Z"); h.put("durationMinutes", 30L);
            h.put("startPrice", 6_000L); h.put("visibility", "RANK");
            String au = tx(() -> engine.create("src", SrcDocTypes.AUCTION, h, null, user)).number();
            tx(() -> engine.transition("src", SrcDocTypes.AUCTION, au, "invite", Map.of("vendor", vendor), user));
            tx(() -> engine.transition("src", SrcDocTypes.AUCTION, au, "invite", Map.of("vendor", vendor2), user));
            tx(() -> engine.transition("src", SrcDocTypes.AUCTION, au, "schedule", Map.of(), user));
            tx(() -> engine.transition("src", SrcDocTypes.AUCTION, au, "open_now", Map.of(), user));
            tx(() -> srcKit.auctions().bid(au, vendor, 5_500L, "v1"));
            tx(() -> srcKit.auctions().bid(au, vendor2, 5_400L, "v2"));
            assertEquals(vendor2, srcKit.auctions().ranking(engine.get("src", SrcDocTypes.AUCTION, au, user)).get(0).get("vendor"));
            tx(() -> engine.transition("src", SrcDocTypes.AUCTION, au, "close_now", Map.of(), user));
            Doc won = tx(() -> engine.transition("src", SrcDocTypes.AUCTION, au, "award", Map.of("contractValidTo", "2027-12-31", "justification", "best bid"), user));
            assertEquals("AWARDED", won.status());
            String bidNo = srcKit.core().all(SrcDocTypes.AUCBID).get(0).number();
            assertThrows(RuntimeException.class, () -> tx(() -> srcKit.core().save(srcKit.core().store().find(SrcDocTypes.AUCBID, bidNo).orElseThrow().put("price", 1L), "attacker")), "the database refuses to change a recorded bid");
        });
        step("portal: a login sees only its own vendor's order; the unique indexes refuse a second login name and a second current scorecard", () -> {
            String a1 = tx(() -> engine.create("src", SrcDocTypes.PORTALACCT, Data.mapOf("username", "sup.pg", "displayName", "S", "email", "s@example.test", "vendor", vendor), null, user)).number();
            tx(() -> engine.transition("src", SrcDocTypes.PORTALACCT, a1, "provision", Map.of("initialPassword", "Supplier-Pw-123456"), user));
            Principal sup = new Principal("u-s", "sup.pg", "S", Set.of("src.portal.access", "src.portal.orders", "src.portal.rfx"), Map.of());
            PortalService portal = new PortalService(srcKit, engine, new ProcurementFactsService(records));
            assertEquals(List.of(po[0]), portal.orders(sup).stream().map(o -> (String) o.get("po")).toList());
            String p2 = tx(() -> {
                Map<String, Object> h = new LinkedHashMap<>();
                h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("vendor", vendor2); h.put("docDate", "2026-11-19"); h.put("currency", "INR");
                Doc d = engine.create("mm", MmDocTypes.PO, h, List.of(Data.mapOf("material", material, "qty", 5L, "uom", "KG", "unitPrice", 5_000L)), user);
                return engine.transition("mm", MmDocTypes.PO, d.number(), "release", Map.of(), user).number();
            });
            assertThrows(PlatformException.NotFound.class, () -> portal.orderDetail(sup, p2));
            // a second scorecard run supersedes the first inside one transaction, so the partial unique index never sees two current rows
            tx(() -> srcKit.performance().runScorecards(java.time.LocalDate.parse("2026-11-01"), java.time.LocalDate.parse("2026-12-31"), null, "t"));
            tx(() -> srcKit.performance().runScorecards(java.time.LocalDate.parse("2026-11-01"), java.time.LocalDate.parse("2026-12-31"), null, "t"));
            assertEquals(1, srcKit.core().byField(SrcDocTypes.SCORECARD, "vendor", vendor).stream().filter(c -> "CURRENT".equals(c.status())).count());
            Doc dupe = srcKit.core().byField(SrcDocTypes.SCORECARD, "vendor", vendor).stream().filter(c -> "CURRENT".equals(c.status())).findFirst().orElseThrow();
            assertThrows(RuntimeException.class, () -> tx(() -> srcKit.core().insert(SrcDocTypes.SCORECARD, "CURRENT", null, vendor, null, 0, Map.of("vendor", vendor, "overall", 1L, "tier", "C", "from", "x", "to", "y"), "t")), "a second current scorecard of the vendor is refused by the database");
            assertThrows(RuntimeException.class, () -> tx(() -> srcKit.core().insert(SrcDocTypes.PORTALACCT, "PENDING", null, null, null, 0, Map.of("username", "sup.pg", "vendor", vendor2), "t")), "a second portal account with the same login name is refused by the database");
        });

        // ---- inventory depth on the real record store: FIFO layers, batches with FEFO, reservations (JSONB filters on data fields) ------------------------------
        step("stock transfer order between two plants on real PostgreSQL: in transit, then received at the value it carried", () -> {
            String m3 = tx(() -> md.createMaterial(new MasterDataService.MaterialRequest("Transfer item (pg test)", "RAW", "EA", null, null), "test").number());
            for (String plant : new String[] {"1010", "1020"}) {
                Map<String, Object> s3 = new LinkedHashMap<>();
                s3.put("material", m3); s3.put("companyCode", "1000"); s3.put("plant", plant); s3.put("currency", "INR"); s3.put("valuationClass", "RM");
                tx(() -> engine.create("mm", MmDocTypes.MATPLANT, s3, null, user));
            }
            Map<String, Object> ih = new LinkedHashMap<>();
            ih.put("movementType", "INITIAL_STOCK"); ih.put("companyCode", "1000"); ih.put("plant", "1010"); ih.put("storageLocation", "0001"); ih.put("docDate", "2026-11-19"); ih.put("currency", "INR");
            Doc init = tx(() -> engine.create("mm", MmDocTypes.MOVE, ih, List.of(Data.mapOf("material", m3, "qty", 50L, "unitPrice", 2_000L)), user));
            tx(() -> engine.transition("mm", MmDocTypes.MOVE, init.number(), "post", Map.of(), user));
            Map<String, Object> oh = new LinkedHashMap<>();
            oh.put("companyCode", "1000"); oh.put("fromPlant", "1010"); oh.put("fromStorageLocation", "0001"); oh.put("toPlant", "1020"); oh.put("toStorageLocation", "0001"); oh.put("docDate", "2026-11-20");
            Doc sto = tx(() -> engine.create("mm", MmDocTypes.STO, oh, List.of(Data.mapOf("material", m3, "qty", 20L)), user));
            tx(() -> engine.transition("mm", MmDocTypes.STO, sto.number(), "ship", Map.of(), user));
            assertEquals(20_000, stock.onHand(m3, "1010", "TR"));
            assertEquals(30_000, stock.atp(m3, "1010"), "in-transit goods are not available to promise");
            tx(() -> engine.transition("mm", MmDocTypes.STO, sto.number(), "receive", Map.of(), user));
            assertEquals(20_000, stock.onHand(m3, "1020", "0001"));
            assertEquals(0, stock.onHand(m3, "1010", "TR"));
            assertEquals(30 * 2_000, stock.overview(m3, "1010").get(0).valuePlant());
            assertEquals(20 * 2_000, stock.overview(m3, "1020").get(0).valuePlant());
            assertEquals("RECEIVED", engine.get("mm", MmDocTypes.STO, sto.number(), user).status());
        });

        step("FIFO layers, batch stock with earliest-expiry selection and a reservation behave on real PostgreSQL", () -> {
            String m2 = tx(() -> md.createMaterial(new MasterDataService.MaterialRequest("Fifo batch (pg test)", "RAW", "KG", null, null), "test").number());
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("material", m2); s.put("companyCode", "1000"); s.put("plant", "1010"); s.put("currency", "INR"); s.put("valuationClass", "RM"); s.put("priceControl", "FIFO"); s.put("tracking", "BATCH");
            tx(() -> engine.create("mm", MmDocTypes.MATPLANT, s, null, user));
            long[] prices = {5_000L, 6_000L};
            String[] batches = {"PG-B1", "PG-B2"}, expiry = {"2027-06-30", "2027-01-31"};
            for (int i = 0; i < 2; i++) {
                final int n = i;
                Map<String, Object> ph = new LinkedHashMap<>();
                ph.put("companyCode", "1000"); ph.put("plant", "1010"); ph.put("vendor", vendor); ph.put("docDate", "2026-11-19"); ph.put("currency", "INR");
                Doc p = tx(() -> engine.create("mm", MmDocTypes.PO, ph, List.of(Data.mapOf("material", m2, "qty", 10L, "uom", "KG", "unitPrice", prices[n])), user));
                tx(() -> engine.transition("mm", MmDocTypes.PO, p.number(), "release", Map.of(), user));
                Map<String, Object> gh = new LinkedHashMap<>();
                gh.put("companyCode", "1000"); gh.put("plant", "1010"); gh.put("storageLocation", "0001"); gh.put("po", p.number()); gh.put("docDate", "2026-11-19");
                Doc g = tx(() -> engine.create("mm", MmDocTypes.GR, gh, List.of(Data.mapOf("poLine", 1L, "qty", 10L, "batch", batches[n], "expiryDate", expiry[n])), user));
                assertEquals("POSTED", tx(() -> engine.transition("mm", MmDocTypes.GR, g.number(), "post", Map.of(), user)).status());
            }
            assertEquals(5_000, stock.unitPrice(m2, "1010"), "FIFO price is the oldest layer");
            Map<String, Object> ih = new LinkedHashMap<>();
            ih.put("movementType", "ISSUE_COST_OBJECT"); ih.put("companyCode", "1000"); ih.put("plant", "1010"); ih.put("storageLocation", "0001"); ih.put("docDate", "2026-11-19"); ih.put("currency", "INR"); ih.put("costObject", "CC1000");
            Doc iss = tx(() -> engine.create("mm", MmDocTypes.MOVE, ih, List.of(Data.mapOf("material", m2, "qty", 15L)), user));
            long before = balance(store, "510600");
            tx(() -> engine.transition("mm", MmDocTypes.MOVE, iss.number(), "post", Map.of(), user));
            assertEquals(10 * 5_000 + 5 * 6_000, balance(store, "510600") - before, "FIFO layers consumed oldest first");
            var left = stock.history(m2, "1010", 50).stream().filter(d -> "GI_COST_OBJECT".equals(d.data().get("movementType"))).map(d -> d.data().get("batch") + ":" + d.data().get("qtyMilli")).sorted().toList();
            assertEquals(List.of("PG-B1:-5000", "PG-B2:-10000"), left, "the batch that expires first (B2) was emptied first");
            Map<String, Object> rh = new LinkedHashMap<>();
            rh.put("companyCode", "1000"); rh.put("plant", "1010"); rh.put("costObjectType", "COST_CENTER"); rh.put("costObject", "CC1000"); rh.put("requiredDate", "2026-12-01");
            Doc r = tx(() -> engine.create("mm", MmDocTypes.RESV, rh, List.of(Data.mapOf("material", m2, "qty", 3L)), user));
            assertEquals(2_000, stock.atp(m2, "1010"));
            Map<String, Object> ih2 = new LinkedHashMap<>(ih);
            Doc other = tx(() -> engine.create("mm", MmDocTypes.MOVE, ih2, List.of(Data.mapOf("material", m2, "qty", 3L)), user));
            assertTrue(assertThrows(PlatformException.Invalid.class, () -> tx(() -> engine.transition("mm", MmDocTypes.MOVE, other.number(), "post", Map.of(), user))).getMessage().contains("reserved"));
            Map<String, Object> ih3 = new LinkedHashMap<>(ih); ih3.put("reservation", r.number());
            Doc own = tx(() -> engine.create("mm", MmDocTypes.MOVE, ih3, List.of(Data.mapOf("material", m2, "qty", 3L)), user));
            tx(() -> engine.transition("mm", MmDocTypes.MOVE, own.number(), "post", Map.of(), user));
            assertEquals("ISSUED", engine.get("mm", MmDocTypes.RESV, r.number(), user).status());
        });

    }

    static long balance(JdbcLedgerStore store, String account) {
        return store.entries("1000").stream().flatMap(e -> e.lines().stream()).filter(l -> l.account().equals(account)).mapToLong(l -> l.debit() - l.credit()).sum();
    }
}
