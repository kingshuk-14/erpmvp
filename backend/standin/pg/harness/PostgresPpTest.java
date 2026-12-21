package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.erp.ErpEnv;
import com.alphaxine.alphavyne.erp.PpChainFlow;
import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.fi.internal.service.FxConverter;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.service.PostingService;
import com.alphaxine.alphavyne.fi.internal.service.SubledgerService;
import com.alphaxine.alphavyne.fi.internal.store.JdbcDeterminationStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcLedgerStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcSubledgerStore;
import com.alphaxine.alphavyne.p2p.P2pEnv;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkService;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingService;
import com.alphaxine.alphavyne.platform.records.internal.JdbcRecordStores;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.pp.internal.service.OrderCostSheet;
import com.alphaxine.alphavyne.pp.internal.service.TerminalService;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Production planning (wave 9b) with the REAL stores on a REAL PostgreSQL: the whole customer-order chain (plan, MRP, firm, convert, schedule, release, issue, clock confirmation, backflush receipt,
 * settle, close) with the ledger balance check, then every new status, column of the order document and CHECK of migration pp V2 against the database, reversals, terminal, exceptions, levelling and trend.
 * Fictional demo data only.
 */
class PostgresPpTest {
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

    @Test void productionPlanningWorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " production-planning checks against real PostgreSQL");
    }

    static long balance(JdbcLedgerStore store, String account) {
        return store.entries("1000").stream().flatMap(e -> e.lines().stream()).filter(l -> l.account().equals(account)).mapToLong(l -> l.debit() - l.credit()).sum();
    }

    @SuppressWarnings("unchecked")
    void scenario() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate();
        java.time.Clock fixed = java.time.Clock.fixed(Instant.parse("2026-11-19T09:30:00.123456789Z"), java.time.ZoneOffset.UTC);
        TestEnv.MutableClock clock = new TestEnv.MutableClock(Instant.parse("2026-11-19T10:00:00Z"));
        RecordingAudit audit = new RecordingAudit();
        JdbcRecordStores records = new JdbcRecordStores(jdbc);
        var mdStore = (com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.masterdata.internal.JdbcMasterDataStore", jdbc);
        var numStore = (com.alphaxine.alphavyne.platform.numbering.internal.NumberRangeStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.numbering.internal.JdbcNumberRangeStore", jdbc);
        var linkStore = (com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.documents.internal.JdbcDocumentLinkStore", jdbc);
        NumberingService numbering = new NumberingService(numStore, audit);
        MasterDataService md = new MasterDataService(mdStore, numbering, audit, fixed);
        DocumentLinkService links = new DocumentLinkService(linkStore, fixed);
        JdbcLedgerStore store = new JdbcLedgerStore(jdbc);
        JdbcSubledgerStore subStore = new JdbcSubledgerStore(jdbc);
        JdbcDeterminationStore detStore = new JdbcDeterminationStore(jdbc);
        FiEnv.FakeOrg org = new FiEnv.FakeOrg();
        LedgerService ledger = new LedgerService(store, subStore, new FxConverter(md, md), md, fixed);
        CompanyService companies = new CompanyService(store, ledger, org, md);
        DeterminationService det = new DeterminationService(detStore, store, audit, fixed);
        PostingService posting = new PostingService(detStore, det, ledger, store, links, fixed);
        SubledgerService subledger = new SubledgerService(subStore, store, ledger, links, fixed, det);
        tx(() -> ledger.bootstrapIfEmpty());
        tx(() -> det.seedDefaultsIfEmpty("system"));
        org.companies.put("1000", "INR");
        tx(() -> companies.enable(new CompanyService.EnableRequest("1000", null, null, 2026, null, null), "test"));

        ErpEnv e = new ErpEnv(new ErpEnv.Parts(clock, audit, records, numbering, links, md, org, posting, subledger, new P2pEnv.FakeConfig()));
        e.ledgerBalance = a -> balance(store, a);
        e.ledgerNet = () -> store.entries("1000").stream().flatMap(x -> x.lines().stream()).mapToLong(l -> l.debit() - l.credit()).sum();
        var user = e.user;
        PpChainFlow.Tx ptx = new PpChainFlow.Tx() { @Override public <T> T run(Supplier<T> s) { return tx(s); } };
        PpChainFlow.Result[] res = new PpChainFlow.Result[1];

        step("the customer-order chain on PostgreSQL: MRP, firm, collective convert, schedule, release, clock confirmation, backflush receipt, settle, close; the ledger balances and work in progress is empty", () -> {
            res[0] = PpChainFlow.run(e, ptx, clock, true);
            PpChainFlow.Result r = res[0];
            assertEquals("CLOSED", r.finalOrder().status());
            assertEquals(0L, r.ledgerNet(), "debits equal credits over the whole ledger");
            assertEquals(0L, r.delta().get("140300"));
            assertEquals(75_000L, r.delta().get("140200"));
            assertEquals(-25_000L, r.delta().get("140100"));
            assertEquals(-48_000L, r.delta().get("510400"));
            assertEquals(-2_000L, r.delta().get("510900"));
            assertEquals(List.of(20_000L, 10_000L), List.copyOf(PpChainFlow.issued(r.finalOrder()).values()));
        });

        step("the new statuses and JSON columns are stored: CLOSED order, CONVERTED planned order, clock origin, issue journal", () -> {
            PpChainFlow.Result r = res[0];
            assertEquals("CLOSED", pg.one("SELECT status FROM pp.record WHERE kind = 'PRODORDER' AND number = '" + r.order() + "'"));
            assertEquals("CONVERTED", pg.one("SELECT status FROM pp.record WHERE kind = 'PLANORDER' AND number = '" + r.planned() + "'"));
            assertEquals("3", pg.one("SELECT jsonb_array_length(data->'issues') FROM pp.record WHERE kind = 'PRODORDER' AND number = '" + r.order() + "'"));
            assertEquals("2026-11-19T10:00:00Z", pg.one("SELECT data->'operations'->0->'log'->0->>'clockFrom' FROM pp.record WHERE kind = 'PRODORDER' AND number = '" + r.order() + "'"));
            assertEquals("true", pg.one("SELECT (data->'issues'->2->>'backflush') FROM pp.record WHERE kind = 'PRODORDER' AND number = '" + r.order() + "'"));
            assertTrue(Integer.parseInt(pg.one("SELECT count(*) FROM pp.record WHERE kind = 'MRPRUN' AND data ? 'exceptions'")) >= 1, "the run stored its exception list");
        });

        step("migration pp V2: the CHECK constraints exist, accept every status of the life cycle and refuse any other", () -> {
            assertEquals("2", pg.one("SELECT count(*) FROM pg_constraint WHERE conname IN ('record_status_planorder', 'record_status_prodorder') AND conrelid = 'pp.record'::regclass"));
            for (String st : new String[] {"CREATED", "RELEASED", "IN_PROGRESS", "TECO", "SETTLED", "CLOSED", "CANCELLED"}) {
                pg.run("INSERT INTO pp.record (kind, number, status, created_by, created_at, updated_by, updated_at) VALUES ('PRODORDER', 'CHK-P-" + st + "', '" + st + "', 't', now(), 't', now())");
            }
            for (String st : new String[] {"OPEN", "FIRMED", "CONVERTED", "CANCELLED"}) {
                pg.run("INSERT INTO pp.record (kind, number, status, created_by, created_at, updated_by, updated_at) VALUES ('PLANORDER', 'CHK-L-" + st + "', '" + st + "', 't', now(), 't', now())");
            }
            assertThrows(RuntimeException.class, () -> pg.run("INSERT INTO pp.record (kind, number, status, created_by, created_at, updated_by, updated_at) VALUES ('PRODORDER', 'CHK-BAD1', 'DONE', 't', now(), 't', now())"));
            assertThrows(RuntimeException.class, () -> pg.run("INSERT INTO pp.record (kind, number, status, created_by, created_at, updated_by, updated_at) VALUES ('PLANORDER', 'CHK-BAD2', 'CLOSED', 't', now(), 't', now())"), "CLOSED belongs to production orders only");
            assertThrows(RuntimeException.class, () -> pg.run("UPDATE pp.record SET status = 'FIRMED' WHERE kind = 'PRODORDER' AND number = 'CHK-P-CREATED'"), "FIRMED belongs to planned orders only");
            pg.run("INSERT INTO pp.record (kind, number, status, created_by, created_at, updated_by, updated_at) VALUES ('ALERT', 'CHK-OTHER', 'ANYTHING', 't', now(), 't', now())");   // other kinds are not constrained by V2
            pg.run("DELETE FROM pp.record WHERE number LIKE 'CHK-%'");
        });

        String fg = res[0].ids().get("fg"), a = res[0].ids().get("a"), b = res[0].ids().get("b");
        java.util.function.Function<Object[], Doc> mk = kv -> tx(() -> e.create("pp", PpDocTypes.PRODORDER, ErpEnv.m("material", fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", kv[0], "docDate", "2026-11-19", "currency", "INR", "dueDate", kv[1]), null));
        java.util.function.BiFunction<String, Object[], Doc> act = (n, kv) -> tx(() -> e.engine.transition("pp", PpDocTypes.PRODORDER, (String) kv[0], n, ErpEnv.m(java.util.Arrays.copyOfRange(kv, 1, kv.length)), user));

        step("firmed planned orders survive a run, unfirmed ones are replaced; the FIRMED status is stored", () -> {
            e.p.config().values.put("pp.mrp.firming_enabled", true);
            Doc so = tx(() -> e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", e.partner("CUSTOMER"), "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR", "requestedDate", "2026-12-20"), List.of(ErpEnv.m("material", fg, "qty", 30L, "uom", "EA", "unitPrice", 10_000L))));
            tx(() -> e.act("sd", SdDocTypes.ORDER, so.number(), "confirm", user));
            Doc run = tx(() -> e.mrp.run("1010", "1000", "0001", user));
            String pl = (String) ((Map<?, ?>) ((List<?>) run.data().get("planned")).get(0)).get("plannedOrder");
            tx(() -> e.engine.transition("pp", PpDocTypes.PLANORDER, pl, "firm", Map.of(), user));
            assertEquals("FIRMED", pg.one("SELECT status FROM pp.record WHERE kind = 'PLANORDER' AND number = '" + pl + "'"));
            Doc run2 = tx(() -> e.mrp.run("1010", "1000", "0001", user));
            assertTrue(((List<?>) run2.data().get("planned")).isEmpty(), "the firmed order is supply");
            assertEquals("FIRMED", pg.one("SELECT status FROM pp.record WHERE kind = 'PLANORDER' AND number = '" + pl + "'"));
            tx(() -> e.engine.transition("pp", PpDocTypes.PLANORDER, pl, "unfirm", Map.of(), user));
            Doc run3 = tx(() -> e.mrp.run("1010", "1000", "0001", user));
            assertEquals("CANCELLED", pg.one("SELECT status FROM pp.record WHERE kind = 'PLANORDER' AND number = '" + pl + "'"));
            assertEquals(1, ((List<?>) run3.data().get("planned")).size());
            String again = (String) ((Map<?, ?>) ((List<?>) run3.data().get("planned")).get(0)).get("plannedOrder");
            tx(() -> e.engine.transition("pp", PpDocTypes.PLANORDER, again, "cancel", Map.of(), user));
        });

        step("MRP exception messages over stored production orders: reschedule in, reschedule out, cancel", () -> {
            e.p.config().values.put("pp.mrp.exceptions_enabled", true);
            Doc so = tx(() -> e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", e.partner("CUSTOMER"), "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR", "requestedDate", "2026-12-15"), List.of(ErpEnv.m("material", fg, "qty", 10L, "uom", "EA", "unitPrice", 10_000L))));
            tx(() -> e.act("sd", SdDocTypes.ORDER, so.number(), "confirm", user));
            // open demand in this database is 50 pumps (10 of the chain, 30 of the firming step, 10 here): 5 early, 20 on the day, 30 late, and 40 more that nothing needs
            Doc early = mk.apply(new Object[] {5L, "2026-12-01"}), cover = mk.apply(new Object[] {20L, "2026-12-15"}), late = mk.apply(new Object[] {30L, "2026-12-30"}), spare = mk.apply(new Object[] {40L, "2026-12-31"});
            Doc run = tx(() -> e.mrp.run("1010", "1000", "0001", user));
            Map<String, String> t = new java.util.HashMap<>();
            for (Object x : (List<?>) run.data().get("exceptions")) { Map<String, Object> m = (Map<String, Object>) x; t.put((String) m.get("supplyNumber"), (String) m.get("type")); }
            assertEquals("RESCHEDULE_OUT", t.get(early.number()));
            assertEquals("RESCHEDULE_IN", t.get(late.number()));
            assertEquals("CANCEL", t.get(spare.number()));
            assertFalse(t.containsKey(cover.number()), "dated on the need date");
            for (Doc d : List.of(early, cover, late, spare)) act.apply("cancel", new Object[] {d.number()});
            e.p.config().values.put("pp.mrp.exceptions_enabled", false);
        });

        step("shop-floor terminal on PostgreSQL: scan resolves order and operation, the queue lists the running operation, the clock measures, the correction path and refusals", () -> {
            e.p.config().values.put("pp.terminal.enabled", true);
            TerminalService t = new TerminalService(records, e.production, e.p.config(), clock);
            Doc o = mk.apply(new Object[] {10L, "2026-12-20"});
            act.apply("release", new Object[] {o.number()});
            act.apply("issue", new Object[] {o.number()});
            Map<String, Object> r = tx(() -> t.resolve(o.number() + "/10", p -> true));
            assertEquals("OPERATION", r.get("kind"));
            act.apply("op_start", new Object[] {o.number(), "operation", 10L});
            assertThrows(PlatformException.Conflict.class, () -> act.apply("op_start", new Object[] {o.number(), "operation", 10L}));
            List<Map<String, Object>> q = tx(() -> t.queue("1010", "WC1"));
            assertEquals(1, q.size());
            assertEquals(user.username(), ((Map<?, ?>) q.get(0).get("running")).get("by"));
            assertEquals(1, Integer.parseInt(pg.one("SELECT count(*) FROM pp.record WHERE kind = 'PRODORDER' AND number = '" + o.number() + "' AND data->'operations'->0 ? 'clock'")));
            clock.advance(Duration.ofSeconds(150));
            Doc done = act.apply("op_stop", new Object[] {o.number(), "operation", 10L, "qty", 10L});
            assertEquals(2_500L, Data.lng(Data.lines(Map.of("lines", done.data().get("operations"))).get(0), "confirmedMinutesMilli"));
            assertEquals(0, Integer.parseInt(pg.one("SELECT count(*) FROM pp.record WHERE kind = 'PRODORDER' AND number = '" + o.number() + "' AND data->'operations'->0 ? 'clock'")), "the clock is gone after the stop");
            e.p.config().values.put("pp.terminal.enabled", false);
            assertThrows(PlatformException.Invalid.class, () -> tx(() -> t.queue("1010", null)));
            assertThrows(PlatformException.Conflict.class, () -> act.apply("cancel", new Object[] {o.number()}), "activity is booked: cancel is refused");
        });

        step("reversals on PostgreSQL: a confirmation and a component issue are reversed through FI; refused with the flag off and after receipt", () -> {
            Doc o = mk.apply(new Object[] {10L, "2026-12-20"});
            act.apply("release", new Object[] {o.number()});
            act.apply("issue", new Object[] {o.number()});
            act.apply("confirm", new Object[] {o.number(), "operation", 10L, "minutes", 20L, "qty", 10L});
            e.p.config().values.put("pp.reversal.enabled", false);
            assertThrows(PlatformException.Invalid.class, () -> act.apply("reverse_confirm", new Object[] {o.number(), "operation", 10L, "reason", "x"}), "flag off");
            e.p.config().values.put("pp.reversal.enabled", true);
            long wip = balance(store, "140300"), act510 = balance(store, "510400"), inv = balance(store, "140100");
            act.apply("reverse_confirm", new Object[] {o.number(), "operation", 10L, "reason", "Wrong operator"});
            assertEquals(wip - 20_000L, balance(store, "140300"));
            assertEquals(act510 + 20_000L, balance(store, "510400"));
            assertEquals("true", pg.one("SELECT data->'operations'->0->'log'->0->>'reversed' FROM pp.record WHERE kind = 'PRODORDER' AND number = '" + o.number() + "'"));
            act.apply("reverse_issue", new Object[] {o.number(), "reason", "Wrong lot"});
            assertEquals(inv + 25_000L, balance(store, "140100"), "stock value is back");
            assertEquals(wip - 20_000L - 25_000L, balance(store, "140300"));
            act.apply("issue", new Object[] {o.number()});
            act.apply("receive", new Object[] {o.number(), "qty", 3L});
            assertThrows(PlatformException.Conflict.class, () -> act.apply("reverse_issue", new Object[] {o.number(), "reason", "late"}));
            assertEquals(0L, e.ledgerNet.getAsLong());
            e.p.config().values.put("pp.reversal.enabled", false);
        });

        step("cost sheet, levelling suggestions and the OEE trend read the stored documents", () -> {
            Doc o = mk.apply(new Object[] {10L, "2026-12-20"});
            act.apply("release", new Object[] {o.number()});
            act.apply("issue", new Object[] {o.number()});
            act.apply("confirm", new Object[] {o.number(), "operation", 10L, "minutes", 48L, "qty", 10L});
            Doc fresh = tx(() -> e.engine.get("pp", PpDocTypes.PRODORDER, o.number(), user));
            Map<String, Object> cs = OrderCostSheet.of(fresh);
            assertEquals(73_000L, Data.lng(cs, "costToDate"));
            for (String n : new String[] {mk.apply(new Object[] {10L, "2026-12-23"}).number(), mk.apply(new Object[] {10L, "2026-12-24"}).number()}) tx(() -> e.scheduling.scheduleOrder(n, java.time.LocalDate.parse("2026-11-30"), "t"));
            e.p.config().values.put("pp.sched.default_hours_per_day", 1L);
            Map<String, Object> lv = tx(() -> e.scheduling.levelling("1010", java.time.LocalDate.parse("2026-11-30"), 5));
            assertTrue(!((List<?>) lv.get("suggestions")).isEmpty(), "two orders of 50 minutes on a one-hour day");
            e.p.config().values.put("pp.sched.default_hours_per_day", 8L);
            Map<String, Object> tr = tx(() -> e.oee.trend("1010", java.time.LocalDate.parse("2026-11-09"), java.time.LocalDate.parse("2026-11-29"), 7));
            assertEquals(3, ((List<?>) tr.get("buckets")).size());
        });
    }
}
