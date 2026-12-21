package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.erp.ErpEnv;
import com.alphaxine.alphavyne.erp.QmExtEnv;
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
import com.alphaxine.alphavyne.platform.audit.internal.AuditService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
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
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import com.alphaxine.alphavyne.qm.internal.config.QmConfig;
import com.alphaxine.alphavyne.qm.internal.service.QmExtFlows;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.internal.service.SourcingService;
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

/**
 * Quality management, wave 9b, with the REAL stores on a REAL PostgreSQL: migration V2 (status sets, key checks, indexes), the whole chain plan -> goods receipt -> inspection lot -> results -> usage decision -> stock /
 * NCR / claim -> scorecard with stock and ledger consistency, sample-size tables, dynamic modification and skipped receipts, results sheet atomicity, SPC rule sets, dashboard and worklist over JSONB, certificate PDF,
 * statistical clustering and the audit export over the real audit store.
 */
class PostgresQmTest {
    int steps = 0;
    PgBackend pg;
    QmExtEnv e;
    JdbcLedgerStore store;
    String vendor, part;

    void step(String name, Runnable r) {
        try { r.run(); } catch (Throwable t) { System.out.println("FAIL  " + name + " :: " + t); throw t; }
        steps++;
        System.out.println("PASS  " + name);
    }

    <T> T tx(Supplier<T> s) {
        pg.begin();
        try { T v = s.get(); pg.commit(); return v; } catch (RuntimeException ex) { pg.rollback(); throw ex; }
    }

    void tx(Runnable r) { tx(() -> { r.run(); return null; }); }

    @Test void qualityWave9bWorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " quality wave 9b checks against real PostgreSQL");
    }

    Doc receipt(long qty) {
        Doc po = tx(() -> e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", part, "qty", qty, "uom", "EA", "unitPrice", 1_000L))));
        tx(() -> e.act("mm", MmDocTypes.PO, po.number(), "release", e.user));
        Doc gr = tx(() -> e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", qty))));
        return tx(() -> e.act("mm", MmDocTypes.GR, gr.number(), "post", e.user));
    }

    Doc lotOf(Doc gr) { return tx(() -> e.engine.get("qm", QmDocTypes.LOT, Data.str(Data.lines(e.engine.get("mm", MmDocTypes.GR, gr.number(), e.user).data()).get(0), "qmLot"), e.user)); }

    Doc lot(String n) { return tx(() -> e.engine.get("qm", QmDocTypes.LOT, n, e.user)); }

    Doc decide(Doc lot, String action, String comment) { return tx(() -> e.engine.transition("qm", QmDocTypes.LOT, lot.number(), action, comment == null ? Map.of() : Map.of("comment", comment), e.approver)); }

    long on(String sloc) { return tx(() -> e.stock.onHand(part, "1010", sloc)); }

    long sql(String q) { return Long.parseLong(pg.one(q)); }

    static Map<String, Object> band(long from, long to, long n, long ac, long re) { return ErpEnv.m("lotFrom", from, "lotTo", to, "sampleSize", n, "acceptNumber", ac, "rejectNumber", re); }

    void scenario() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate();
        Clock clock = Clock.fixed(Instant.parse("2026-11-19T09:30:00.123456789Z"), ZoneOffset.UTC);
        var auditStore = (com.alphaxine.alphavyne.platform.audit.internal.AuditStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.audit.internal.JdbcAuditStore", jdbc);
        AuditService audit = new AuditService(auditStore, clock);
        JdbcRecordStores records = new JdbcRecordStores(jdbc);
        var mdStore = (com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.masterdata.internal.JdbcMasterDataStore", jdbc);
        var numStore = (com.alphaxine.alphavyne.platform.numbering.internal.NumberRangeStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.numbering.internal.JdbcNumberRangeStore", jdbc);
        var linkStore = (com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.documents.internal.JdbcDocumentLinkStore", jdbc);
        NumberingService numbering = new NumberingService(numStore, audit);
        MasterDataService md = new MasterDataService(mdStore, numbering, audit, clock);
        DocumentLinkService links = new DocumentLinkService(linkStore, clock);
        store = new JdbcLedgerStore(jdbc);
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

        e = new QmExtEnv(new ErpEnv.Parts(clock, audit, records, numbering, links, md, org, posting, subledger, new P2pEnv.FakeConfig()));
        e.ledgerBalance = a -> balance(store, a);
        e.ledgerHead = () -> { var h = store.lockHead("1000"); return h.lastSeq() + ":" + h.lastHash(); };
        var user = e.user;
        e.p.config().values.put(MmConfigKeys.INSPECT_AT_GR, true);
        vendor = tx(() -> e.partner("VENDOR"));
        part = tx(() -> e.material("Shaft (pg qm)", "EA"));
        tx(() -> e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("RM", true, Map.of("name", "Raw")), user));
        tx(() -> e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", part, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), null));
        String[] ids = new String[8];

        step("migration V2: status sets and key checks of the new kinds are enforced by the database, the lookup indexes exist, older kinds are untouched", () -> {
            String cols = "(kind, number, status, created_by, created_at, updated_by, updated_at, data, amount)";
            String now = "'system', now(), 'system', now()";
            assertThrows(RuntimeException.class, () -> pg.run("INSERT INTO qm.record " + cols + " VALUES ('SAMPLETABLE', 'ZZ-1', 'BOGUS', " + now + ", '{}', 0)"), "unknown status of a sample table");
            assertThrows(RuntimeException.class, () -> pg.run("INSERT INTO qm.record " + cols + " VALUES ('DYNMOD', 'ZZ-2', 'SENT', " + now + ", '{}', 0)"), "unknown status of a rule set");
            assertThrows(RuntimeException.class, () -> pg.run("INSERT INTO qm.record " + cols + " VALUES ('SKIPLOT', 'ZZ-3', 'DRAFT', " + now + ", '{\"reference\":\"G\",\"material\":\"M\",\"rule\":\"R\"}', 0)"), "a skipped receipt is RECORDED");
            assertThrows(RuntimeException.class, () -> pg.run("INSERT INTO qm.record " + cols + " VALUES ('SKIPLOT', 'ZZ-4', 'RECORDED', " + now + ", '{\"material\":\"M\"}', 0)"), "a skipped receipt names its receipt and rule");
            assertThrows(RuntimeException.class, () -> pg.run("INSERT INTO qm.record " + cols + " VALUES ('SUPCLAIM', 'ZZ-5', 'DRAFT', " + now + ", '{\"ncr\":\"NC-1\"}', -5)"), "a claim never carries a negative amount");
            assertThrows(RuntimeException.class, () -> pg.run("INSERT INTO qm.record " + cols + " VALUES ('SUPCLAIM', 'ZZ-6', 'DRAFT', " + now + ", '{}', 0)"), "a claim names its report");
            assertThrows(RuntimeException.class, () -> pg.run("INSERT INTO qm.record " + cols + " VALUES ('SUPCLAIM', 'ZZ-7', 'CLOSED', " + now + ", '{\"ncr\":\"NC-1\"}', 0)"), "unknown status of a claim");
            for (String st : new String[] {"DRAFT", "SUBMITTED", "SETTLED", "DECLINED", "CANCELLED"}) pg.run("INSERT INTO qm.record " + cols + " VALUES ('SUPCLAIM', 'ZZ-OK-" + st + "', '" + st + "', " + now + ", '{\"ncr\":\"NC-1\"}', 100)");
            for (String st : new String[] {"DRAFT", "ACTIVE", "INACTIVE"}) { pg.run("INSERT INTO qm.record " + cols + " VALUES ('SAMPLETABLE', 'ZZ-ST-" + st + "', '" + st + "', " + now + ", '{}', 0)"); pg.run("INSERT INTO qm.record " + cols + " VALUES ('DYNMOD', 'ZZ-DM-" + st + "', '" + st + "', " + now + ", '{}', 0)"); }
            pg.run("INSERT INTO qm.record " + cols + " VALUES ('SKIPLOT', 'ZZ-SK', 'RECORDED', " + now + ", '{\"reference\":\"G\",\"material\":\"M\",\"rule\":\"R\"}', 0)");
            pg.run("INSERT INTO qm.record " + cols + " VALUES ('INSPLOT', 'ZZ-IL', 'ANY_STATUS_OF_AN_OLDER_KIND', " + now + ", '{}', 0)");
            assertEquals(5 + 3 + 3 + 1 + 1, sql("SELECT count(*) FROM qm.record WHERE number LIKE 'ZZ-%'"));
            pg.run("DELETE FROM qm.record WHERE number LIKE 'ZZ-%'");
            assertEquals(3, sql("SELECT count(*) FROM pg_indexes WHERE schemaname = 'qm' AND indexname IN ('record_data_supplier_material', 'record_data_reference', 'record_data_ncr')"));
            assertEquals(3, sql("SELECT count(*) FROM pg_constraint WHERE conrelid = 'qm.record'::regclass AND conname IN ('record_status_wave9b', 'record_skiplot_keys', 'record_supclaim_keys')"));
        });

        Doc[] table = new Doc[1];
        step("a sample-size table is validated, activated and drives the sample, the acceptance number and the usage decision on Postgres", () -> {
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.create("qm", QmDocTypes.SAMPLETABLE, ErpEnv.m("name", "bad"), List.of(band(1, 50, 5, 0, 1), band(40, 100, 8, 0, 1)))));
            table[0] = tx(() -> e.create("qm", QmDocTypes.SAMPLETABLE, ErpEnv.m("name", "Demo table (fictional)", "source", "Demo values, not a standard"), List.of(band(1, 150, 20, 1, 2), band(151, 500, 50, 3, 4))));
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.create("qm", QmDocTypes.PLAN, ErpEnv.m("material", part, "plant", "1010", "origin", "GOODS_RECEIPT", "sampleType", "TABLE", "sampleTable", table[0].number()), List.of(ErpEnv.m("characteristic", "Surface", "type", "QUALITATIVE")))), "draft table");
            tx(() -> e.act("qm", QmDocTypes.SAMPLETABLE, table[0].number(), "activate", user));
            Doc plan = tx(() -> e.create("qm", QmDocTypes.PLAN, ErpEnv.m("material", part, "plant", "1010", "origin", "GOODS_RECEIPT", "sampleType", "TABLE", "sampleTable", table[0].number()), List.of(ErpEnv.m("characteristic", "Diameter", "type", "QUANTITATIVE", "lower", 9L, "upper", 11L, "unit", "mm"), ErpEnv.m("characteristic", "Surface", "type", "QUALITATIVE"))));
            tx(() -> e.act("qm", QmDocTypes.PLAN, plan.number(), "activate", user));
            assertEquals("TABLE", Data.str(tx(() -> e.engine.get("qm", QmDocTypes.PLAN, plan.number(), user)).data(), "sampleType"));
        });

        Doc[] gr = new Doc[3], lots = new Doc[3];
        step("goods receipt: valued stock in quality inspection, lot with the table sample and Ac/Re, document flow, ledger and stock agree", () -> {
            tx(() -> e.p.config().values.put(QmConfig.Keys.AUTO_NCR, true));
            gr[0] = receipt(200);
            lots[0] = lotOf(gr[0]);
            assertEquals(50_000L, Data.lng(lots[0].data(), "sampleQtyMilli")); assertEquals(3L, Data.lng(lots[0].data(), "acceptNumber")); assertEquals(4L, Data.lng(lots[0].data(), "rejectNumber")); assertEquals(vendor, Data.str(lots[0].data(), "supplier"));
            assertEquals(200_000L, on("QI")); assertEquals(0L, on("0001")); assertEquals(200_000L, balance(store, "140100"));
            assertEquals(sql("SELECT count(*) FROM qm.record WHERE kind = 'INSPLOT' AND data ->> 'reference' = '" + gr[0].number() + "'"), 1L, "the lot is found by its source document (V2 index)");
        });

        step("results sheet is all or nothing: a bad line rolls the whole sheet back; a good sheet records every result", () -> {
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.ext.recordResults(lots[0].number(), List.of(new QmExtFlows.Result(1, "10.1", null, null, null, 2L), new QmExtFlows.Result(9, null, "PASS", null, null, null)), user)));
            assertEquals("CREATED", lot(lots[0].number()).status(), "nothing of the refused sheet was kept");
            assertEquals(0L, sql("SELECT count(*) FROM audit.event WHERE object_id = '" + lots[0].number() + "' AND action LIKE '%RECORD%'"), "and nothing was audited for it");
            Doc d = tx(() -> e.ext.recordResults(lots[0].number(), List.of(new QmExtFlows.Result(1, "10.1", null, "bench 2", null, 5L), new QmExtFlows.Result(2, null, "PASS", null, null, null)), user));
            assertEquals("IN_INSPECTION", d.status()); assertEquals(5L, Data.lng(d.data(), "defectiveUnits"));
        });

        String[] ncr = new String[1];
        step("usage decision: 5 defective units exceed the rejection number, plain accept is refused, reject blocks the stock, opens the NCR, posts nothing", () -> {
            assertThrows(PlatformException.Invalid.class, () -> decide(lots[0], "accept", null));
            String head = tx(() -> e.ledgerHead.get());
            Doc r = decide(lots[0], "reject", "5 defective units in the sample");
            assertEquals("REJECTED", r.status());
            ncr[0] = Data.str(r.data(), "ncr");
            assertNotNull(ncr[0]);
            assertEquals(0L, on("QI")); assertEquals(200_000L, on("BL"));
            assertEquals(200_000L, balance(store, "140100"), "inventory value unchanged by the decision");
            assertEquals(head, tx(() -> e.ledgerHead.get()), "the usage decision posts nothing");
            Doc n = tx(() -> e.engine.get("qm", QmDocTypes.NCR, ncr[0], user));
            assertEquals(lots[0].number(), Data.str(n.data(), "lot")); assertEquals(vendor, n.partnerId());
        });

        step("NCR to CAPA to supplier claim to settled claim; the claim moves no stock and posts nothing; the receipt is reversed through MM", () -> {
            tx(() -> e.engine.transition("qm", QmDocTypes.NCR, ncr[0], "analyse", Map.of("rootCause", "Worn tool at the supplier"), user));
            tx(() -> e.engine.transition("qm", QmDocTypes.NCR, ncr[0], "plan_action", Map.of("action", "Replace tool", "owner", "qa.lead", "dueDate", "2026-11-30"), user));
            assertEquals(1, tx(() -> e.capa.due(java.time.LocalDate.parse("2026-11-27"))).size());
            assertEquals("OVERDUE", tx(() -> e.capa.due(java.time.LocalDate.parse("2026-12-05"))).get(0).get("state"));
            long before = on("BL"); long bal = balance(store, "140100");
            Doc claim = tx(() -> e.ext.claimFromNcr(ncr[0], Map.of("claimType", "CREDIT_NOTE", "claimAmount", 200_000L, "currency", "INR"), user));
            assertEquals(200_000L, claim.amount());
            tx(() -> e.engine.transition("qm", QmDocTypes.SUPCLAIM, claim.number(), "submit", Map.of("supplierReference", "RMA-DEMO-9"), user));
            Doc done = tx(() -> e.engine.transition("qm", QmDocTypes.SUPCLAIM, claim.number(), "settle", Map.of("settlementRef", "CN-DEMO-9", "settledAmount", 190_000L), user));
            assertEquals("SETTLED", done.status());
            assertEquals(before, on("BL")); assertEquals(bal, balance(store, "140100"));
            assertEquals(1L, sql("SELECT count(*) FROM qm.record WHERE kind = 'SUPCLAIM' AND data ->> 'ncr' = '" + ncr[0] + "' AND status = 'SETTLED'"));
            assertEquals("REVERSED", tx(() -> e.engine.transition("mm", MmDocTypes.GR, gr[0].number(), "reverse", Map.of("reason", "Returned to vendor"), user)).status());
            assertEquals(0L, on("BL")); assertEquals(0L, balance(store, "140100"));
            tx(() -> e.engine.transition("qm", QmDocTypes.NCR, ncr[0], "close", Map.of("effectiveness", "Tightened inspection of the next lots"), user));
        });

        step("a good receipt is accepted: free stock valued 100 x 10.00, quantity and ledger agree; supplier scorecard from the decided lots", () -> {
            gr[1] = receipt(100);
            lots[1] = lotOf(gr[1]);
            tx(() -> e.ext.recordResults(lots[1].number(), List.of(new QmExtFlows.Result(1, "10.0", null, null, null, 0L), new QmExtFlows.Result(2, null, "PASS", null, null, null)), user));
            assertEquals("ACCEPTED", decide(lots[1], "accept", null).status());
            assertEquals(100_000L, on("0001")); assertEquals(100_000L, balance(store, "140100"));
            var row = tx(() -> e.supplierQuality.scorecards(null, null)).get(0);
            assertEquals(2, row.lots()); assertEquals(1, row.rejected()); assertEquals(666_666L, row.ppm());
        });

        step("dynamic modification on Postgres: a SKIP rule skips every 3rd receipt, writes the skip log and leaves the ledger as an inspected receipt would", () -> {
            Doc rule = tx(() -> e.create("qm", QmDocTypes.DYNMOD, ErpEnv.m("name", "Demo rule set (fictional)", "minLots", 1L), List.of(ErpEnv.m("scoreFromBp", 0L, "scoreToBp", 10_000L, "level", "SKIP", "skipEvery", 3L))));
            tx(() -> e.act("qm", QmDocTypes.DYNMOD, rule.number(), "activate", user));
            tx(() -> e.act("qm", QmDocTypes.PLAN, tx(() -> e.engine.list("qm", QmDocTypes.PLAN, RecordStore.Query.of(QmDocTypes.PLAN).status("ACTIVE"), user)).get(0).number(), "deactivate", user));
            Doc p2 = tx(() -> e.create("qm", QmDocTypes.PLAN, ErpEnv.m("material", part, "plant", "1010", "origin", "GOODS_RECEIPT", "sampleType", "PERCENT", "sampleValue", 10L), List.of(ErpEnv.m("characteristic", "Surface", "type", "QUALITATIVE"))));
            tx(() -> e.act("qm", QmDocTypes.PLAN, p2.number(), "activate", user));
            long freeBefore = on("0001");
            tx(() -> e.p.config().values.put(QmConfig.Keys.DYNMOD_ENABLED, false));
            Doc off = receipt(10);
            assertEquals(10_000L, on("QI"), "flag off: inspected as the plan says"); assertEquals(0L, sql("SELECT count(*) FROM qm.record WHERE kind = 'SKIPLOT'"));
            tx(() -> e.ext.recordResults(lotOf(off).number(), List.of(new QmExtFlows.Result(1, null, "PASS", null, null, null)), user)); decide(lotOf(off), "accept", null);
            tx(() -> e.p.config().values.put(QmConfig.Keys.DYNMOD_ENABLED, true));
            long valueBefore = balance(store, "140100");
            Doc s1 = receipt(10), s2 = receipt(10);
            assertEquals(0L, on("QI")); assertEquals(freeBefore + 10_000L + 20_000L, on("0001"), "two skipped receipts are free stock at once");
            assertEquals(2L, sql("SELECT count(*) FROM qm.record WHERE kind = 'SKIPLOT' AND data ->> 'supplier' = '" + vendor + "' AND data ->> 'material' = '" + part + "'"));
            assertEquals(valueBefore + 20_000L, balance(store, "140100"), "valued like any receipt");
            Doc third = receipt(10);
            assertNotNull(Data.str(Data.lines(tx(() -> e.engine.get("mm", MmDocTypes.GR, third.number(), user)).data()).get(0), "qmLot"), "every 3rd receipt is inspected");
            assertEquals("SKIP", Data.str(lotOf(third).data(), "dynLevel"));
        });

        step("SPC rule set as reference data on Postgres: a run of eight is a signal under the configured set and none under the default", () -> {
            Doc p = tx(() -> e.create("qm", QmDocTypes.SPCPARAM, ErpEnv.m("name", "Bore (pg)", "unit", "mm", "subgroupSize", 2L, "baseline", 4L), List.of()));
            java.util.function.BiConsumer<String, String> sample = (a, b) -> tx(() -> e.create("qm", QmDocTypes.SPCSAMPLE, ErpEnv.m("parameter", p.number()), List.of(ErpEnv.m("value", new java.math.BigDecimal(a)), ErpEnv.m("value", new java.math.BigDecimal(b)))));
            for (String[] s : new String[][] {{"10.0", "10.2"}, {"9.8", "10.0"}, {"10.2", "10.4"}, {"9.9", "10.1"}}) sample.accept(s[0], s[1]);
            for (int i = 0; i < 8; i++) sample.accept("10.1", "10.2");
            tx(() -> e.p.config().values.put(QmConfig.Keys.SPC_RULES, "2"));
            assertEquals("IN_CONTROL", tx(() -> e.spc.chart(p.number())).get("status"));
            tx(() -> e.refs.create("qm", QmDocTypes.SPC_RULESET, new ReferenceService.Change("WE-DEMO", true, Map.of("name", "Demo preset", "rules", "1,2,5,6", "runLength", 8L)), user));
            tx(() -> e.p.config().values.put(QmConfig.Keys.SPC_RULESET, "WE-DEMO"));
            assertEquals("SIGNALS", tx(() -> e.spc.chart(p.number())).get("status"));
            tx(() -> e.p.config().values.put(QmConfig.Keys.SPC_RULESET, "GONE"));
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.spc.chart(p.number())), "fail closed");
            tx(() -> e.p.config().values.put(QmConfig.Keys.SPC_RULESET, ""));
        });

        step("dashboard, worklist and NCR ageing over the stored documents; every figure agrees with a direct query", () -> {
            Map<String, Object> d = tx(() -> e.dashboard.dashboard(null, null));
            @SuppressWarnings("unchecked") Map<String, Object> k = (Map<String, Object>) d.get("kpi");
            assertEquals(sql("SELECT count(*) FROM qm.record WHERE kind = 'INSPLOT' AND status IN ('ACCEPTED', 'ACCEPTED_DEVIATION', 'REJECTED')"), ((Number) k.get("lotsDecided")).longValue());
            assertEquals(1L, ((Number) k.get("lotsRejected")).longValue());
            assertEquals(sql("SELECT count(*) FROM qm.record WHERE kind = 'SKIPLOT'"), ((Number) k.get("skippedReceipts")).longValue());
            assertEquals(0L, ((Number) k.get("openNcr")).longValue());
            Map<String, Object> w = tx(() -> e.dashboard.worklist());
            assertEquals(sql("SELECT count(*) FROM qm.record WHERE kind = 'INSPLOT' AND status IN ('CREATED', 'IN_INSPECTION')"), ((List<?>) w.get("lotsToInspect")).size() + ((List<?>) w.get("lotsToDecide")).size());
        });

        step("certificate PDF from an accepted lot on Postgres; the audit export runs over the real audit store with its events, checks and digest", () -> {
            Doc mtc = tx(() -> e.create("qm", QmDocTypes.CERT, ErpEnv.m("certType", "MTC", "lot", lots[1].number(), "recipient", "Customer A (fictional)"), List.of()));
            String text = com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.textOf(tx(() -> e.certificates.pdf(mtc.number())));
            assertTrue(text.contains("MATERIAL TEST CERTIFICATE") && text.contains(lots[1].number()) && text.contains(Data.str(mtc.data(), "seal")), text);
            tx(() -> e.refs.create("qm", QmDocTypes.AUDITPROFILE, new ReferenceService.Change("DEMO-PG", true, Map.of("name", "Demo audit (pg)", "scope", "qm.INSPLOT,qm.NCR,qm.CERT,mm.GR", "checkDecisionAttributed", true, "checkFourEyes", true, "checkNcrClosure", true, "checkCertificateSeal", true, "checkAuditComplete", true)), user));
            Map<String, Object> x = tx(() -> e.auditExport.export("DEMO-PG", null, null, "auditor"));
            assertTrue(((Number) x.get("eventCount")).intValue() >= 8, "events of lots, NCR, certificate and receipts: " + x.get("eventCount"));
            assertEquals(64, String.valueOf(x.get("eventDigest")).length());
            assertEquals(true, x.get("allChecksPassed"), String.valueOf(x.get("checks")));
        });

        step("statistical defect clustering on Postgres: similar claims group, the Pareto ends at 100 percent", () -> {
            for (String[] c : new String[][] {{"Bearing noise and overheating after two weeks", "2026-09-01"}, {"Overheated bearing, noisy operation", "2026-09-10"}, {"Bearing overheating and noise", "2026-10-05"}, {"Paint scratched on delivery", "2026-10-09"}})
                tx(() -> e.create("qm", QmDocTypes.WARRANTY, ErpEnv.m("material", part, "deliveredOn", "2026-01-15", "claimedOn", c[1], "description", c[0]), null));
            tx(() -> e.p.config().values.put(QmConfig.Keys.NLP_PROVIDER, "TFIDF"));
            tx(() -> e.p.config().values.put(QmConfig.Keys.NLP_SIMILARITY, 2500L));
            Map<String, Object> r = tx(() -> e.warrantyBoth.clusters(null, null, null));
            assertEquals("TFIDF", r.get("provider")); assertEquals(1, ((List<?>) r.get("clusters")).size()); assertEquals(1, ((List<?>) r.get("unclustered")).size());
            @SuppressWarnings("unchecked") List<Map<String, Object>> pareto = (List<Map<String, Object>>) tx(() -> e.warrantyAnalysis.analysis(null, null, null)).get("pareto");
            assertEquals(10_000L, pareto.get(pareto.size() - 1).get("cumulativeBp"));
        });
    }

    static long balance(JdbcLedgerStore store, String account) {
        return store.entries("1000").stream().flatMap(en -> en.lines().stream()).filter(l -> l.account().equals(account)).mapToLong(l -> l.debit() - l.credit()).sum();
    }
}
