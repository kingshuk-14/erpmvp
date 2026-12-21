package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.erp.ErpEnv;
import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiTds;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.fi.internal.service.FxConverter;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.service.PostingService;
import com.alphaxine.alphavyne.fi.internal.service.SubledgerService;
import com.alphaxine.alphavyne.fi.internal.store.JdbcDeterminationStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcLedgerStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcSubledgerStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcTdsPositionStore;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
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
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Wave 8 / WP-02 on the REAL stores and a REAL PostgreSQL (psql bridge, one session per thread): the V9 constraints, the threshold counter's row lock with TWO CONCURRENT SESSIONS, a negative control
 * that shows an unlocked read double-misses the threshold, and the cash application with TDS racing on one counter. Not run under Spring/JDBC: proves the SQL, the row lock and the transaction shape.
 */
class PostgresWave8TdsTest {
    int steps = 0;
    PgBackend pg;
    String db;

    void step(String name, Runnable r) {
        try { r.run(); } catch (Throwable t) { System.out.println("FAIL  " + name + " :: " + t); throw t; }
        steps++;
        System.out.println("PASS  " + name);
    }

    <T> T txOn(PgBackend b, Supplier<T> s) {
        JdbcTemplate.THREAD_BACKEND.set(b);
        b.begin();
        try { T v = s.get(); b.commit(); return v; } catch (RuntimeException e) { b.rollback(); throw e; } finally { JdbcTemplate.THREAD_BACKEND.remove(); }
    }

    <T> T tx(Supplier<T> s) { return txOn(pg, s); }

    void tx(Runnable r) { tx(() -> { r.run(); return null; }); }

    @Test void tdsCounterLocksAndPostsAgainstRealPostgres() throws Exception {
        db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " wave 8 TDS checks against real PostgreSQL");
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
        JdbcTdsPositionStore positions = new JdbcTdsPositionStore(jdbc);
        ErpEnv e = new ErpEnv(parts, positions);
        e.ledgerBalance = a -> PostgresCloseTest.balance(store, a);
        var user = e.user;
        config.values.put("fi.tds.enabled", true);

        // ---- V9 constraints -----------------------------------------------------------------------------------------------------------------------------
        step("V9: the rate table and the counter refuse malformed rows (negative rate, half a sign-off, negative counter, bad entry status)", () -> {
            Instant at = Instant.parse("2026-11-19T09:30:00Z");
            Map<String, Object> ok = ErpEnv.m("name", "t", "itAct2025Ref", "REF", "rateBp", 100L, "thresholdSingleMinor", 0L, "thresholdAggregateMinor", 0L, "thresholdBasis", "ANY", "baseRule", "GROSS", "effectiveFrom", "2026-01-01");
            java.util.function.Function<Map<String, Object>, Doc> raw = d -> new Doc(0, "ref.TDSCODE", "RAW", null, "ACTIVE", null, null, null, 0, d, "u", at, "u", at, 0);
            tx(() -> records.of("fi").insert(raw.apply(ok)));   // a good row is accepted (and stays unsigned: the engine refuses it, not the database)
            Map<String, Object> neg = new java.util.LinkedHashMap<>(ok); neg.put("rateBp", -1L);
            assertThrows(RuntimeException.class, () -> tx(() -> records.of("fi").insert(new Doc(0, "ref.TDSCODE", "RAW2", null, "ACTIVE", null, null, null, 0, neg, "u", at, "u", at, 0))), "negative rate");
            Map<String, Object> half = new java.util.LinkedHashMap<>(ok); half.put("signOffName", "CA");
            assertThrows(RuntimeException.class, () -> tx(() -> records.of("fi").insert(new Doc(0, "ref.TDSCODE", "RAW3", null, "ACTIVE", null, null, null, 0, half, "u", at, "u", at, 0))), "a name without a date");
            Map<String, Object> badStatus = ErpEnv.m("direction", "RECEIVABLE", "tdsCode", "C", "taxYear", "2026-27", "party", "P", "baseMinor", 1L, "deductedMinor", 1L);
            assertThrows(RuntimeException.class, () -> tx(() -> records.of("fi").insert(new Doc(0, "TDSENTRY", "TE-BAD", "1000", "BOGUS", null, null, null, 0, badStatus, "u", at, "u", at, 0))), "unknown entry status");
            tx(() -> positions.lock("1000", "CHK", "RECEIVABLE", "C", "2026-27"));
            assertThrows(RuntimeException.class, () -> tx(() -> positions.add("1000", "CHK", "RECEIVABLE", "C", "2026-27", -1, 0, 0)), "the counter cannot go negative");
            assertThrows(RuntimeException.class, () -> tx(() -> positions.lock("1000", "CHK", "SIDEWAYS", "C", "2026-27")), "a direction outside the two");
        });

        step("lock() creates the row once and is idempotent for the same key", () -> {
            tx(() -> { positions.lock("1000", "ONCE", "RECEIVABLE", "C", "2026-27"); positions.lock("1000", "ONCE", "RECEIVABLE", "C", "2026-27"); });
            assertEquals("1", pg.one("SELECT count(*) FROM fi.tds_position WHERE party = 'ONCE'"));
            assertTrue(positions.find("1000", "ONCE", "PAYABLE", "C", "2026-27").isEmpty(), "direction is part of the key: a partner can be both customer and vendor");
        });

        // ---- negative control: an unlocked read double-misses ---------------------------------------------------------------------------------------------
        step("NEGATIVE CONTROL: two sessions that only READ the counter both see 0 and both would miss the threshold (the reason for the row lock)", () -> {
            tx(() -> positions.lock("1000", "NEG", "RECEIVABLE", "C", "2026-27"));
            try (PgBackend a = open(); PgBackend b = open()) {
                long threshold = 150, payment = 100;
                a.begin(); b.begin();
                JdbcTemplate.THREAD_BACKEND.set(a);
                long seenA = positions.find("1000", "NEG", "RECEIVABLE", "C", "2026-27").orElseThrow().ytdBaseMinor();
                JdbcTemplate.THREAD_BACKEND.set(b);
                long seenB = positions.find("1000", "NEG", "RECEIVABLE", "C", "2026-27").orElseThrow().ytdBaseMinor();   // not blocked: a plain read takes no lock
                assertEquals(0, seenA); assertEquals(0, seenB);
                assertTrue(seenA + payment <= threshold && seenB + payment <= threshold, "both decided 'below the threshold'");
                JdbcTemplate.THREAD_BACKEND.set(a); positions.add("1000", "NEG", "RECEIVABLE", "C", "2026-27", payment, 0, 0); a.commit();
                JdbcTemplate.THREAD_BACKEND.set(b); positions.add("1000", "NEG", "RECEIVABLE", "C", "2026-27", payment, 0, 0); b.commit();
                assertEquals(200, positions.find("1000", "NEG", "RECEIVABLE", "C", "2026-27").orElseThrow().ytdBaseMinor(), "the total crossed the threshold although neither payment was treated as crossing it");
            } finally { JdbcTemplate.THREAD_BACKEND.remove(); }
        });

        step("lock(): the second session WAITS for the first to commit and then sees its total (exactly one of them can cross the threshold)", () -> {
            tx(() -> positions.lock("1000", "LCK", "RECEIVABLE", "C", "2026-27"));
            CountDownLatch aHolds = new CountDownLatch(1);
            AtomicReference<Long> bSaw = new AtomicReference<>(); AtomicReference<Throwable> err = new AtomicReference<>();
            long[] times = new long[3];   // a commit, b got the lock
            try (PgBackend a = open(); PgBackend b = open()) {
                Thread ta = new Thread(() -> {
                    try {
                        txOn(a, () -> { positions.lock("1000", "LCK", "RECEIVABLE", "C", "2026-27"); aHolds.countDown(); sleep(900); positions.add("1000", "LCK", "RECEIVABLE", "C", "2026-27", 100, 0, 0); times[0] = System.nanoTime(); return null; });
                    } catch (Throwable t) { err.set(t); aHolds.countDown(); }
                });
                Thread tb = new Thread(() -> {
                    try {
                        aHolds.await();
                        txOn(b, () -> { var r = positions.lock("1000", "LCK", "RECEIVABLE", "C", "2026-27"); times[1] = System.nanoTime(); bSaw.set(r.ytdBaseMinor()); positions.add("1000", "LCK", "RECEIVABLE", "C", "2026-27", 100, 0, 0); return null; });
                    } catch (Throwable t) { err.set(t); }
                });
                long start = System.nanoTime();
                ta.start(); tb.start(); ta.join(); tb.join();
                assertEquals(null, err.get());
                assertEquals(100L, bSaw.get(), "B read the counter only after A committed its 100");
                assertTrue(times[1] >= times[0], "B obtained the lock after A's commit");
                assertTrue((times[1] - start) / 1_000_000 >= 800, "B really waited for A's hold");
            } catch (Exception ex) { throw new RuntimeException(ex); }
            assertEquals(200L, positions.find("1000", "LCK", "RECEIVABLE", "C", "2026-27").orElseThrow().ytdBaseMinor(), "no lost update");
        });

        step("two first-time callers racing on a NEW counter row: ON CONFLICT DO NOTHING means neither fails on the key and both serialise", () -> {
            CountDownLatch go = new CountDownLatch(1);
            AtomicReference<Throwable> err = new AtomicReference<>();
            try (PgBackend a = open(); PgBackend b = open()) {
                Runnable ra = () -> { try { go.await(); txOn(a, () -> { positions.lock("1000", "NEW", "RECEIVABLE", "C", "2026-27"); positions.add("1000", "NEW", "RECEIVABLE", "C", "2026-27", 7, 0, 0); return null; }); } catch (Throwable t) { err.set(t); } };
                Runnable rb = () -> { try { go.await(); txOn(b, () -> { positions.lock("1000", "NEW", "RECEIVABLE", "C", "2026-27"); positions.add("1000", "NEW", "RECEIVABLE", "C", "2026-27", 7, 0, 0); return null; }); } catch (Throwable t) { err.set(t); } };
                Thread ta = new Thread(ra), tb = new Thread(rb);
                ta.start(); tb.start(); go.countDown(); ta.join(); tb.join();
            } catch (Exception ex) { throw new RuntimeException(ex); }
            assertEquals(null, err.get());
            assertEquals(14L, positions.find("1000", "NEW", "RECEIVABLE", "C", "2026-27").orElseThrow().ytdBaseMinor());
            assertEquals("1", pg.one("SELECT count(*) FROM fi.tds_position WHERE party = 'NEW'"));
        });

        // ---- the cash application with TDS on real stores -------------------------------------------------------------------------------------------------
        String customer = tx(() -> e.partner("CUSTOMER")), vendor = tx(() -> e.partner("VENDOR")), goods = tx(() -> e.material("Widget", "EA"));
        tx(() -> e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished goods")), user));
        tx(() -> e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", goods, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null));
        Doc po0 = tx(() -> e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"),
                List.of(ErpEnv.m("material", goods, "qty", 100L, "uom", "EA", "unitPrice", 4_000L))));
        tx(() -> e.act("mm", MmDocTypes.PO, po0.number(), "release", user));
        Doc gr0 = tx(() -> e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po0.number(), "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", 100L))));
        tx(() -> e.act("mm", MmDocTypes.GR, gr0.number(), "post", user));
        tx(() -> e.create("sd", SdDocTypes.CONDITION, ErpEnv.m("conditionType", "PRICE", "material", goods, "validFrom", "2026-01-01", "value", 10_000L), null));
        java.util.function.Supplier<Doc> invoice = () -> {
            Doc o = tx(() -> e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", goods, "qty", 10L, "uom", "EA"))));
            tx(() -> e.act("sd", SdDocTypes.ORDER, o.number(), "confirm", user));
            Doc dl = tx(() -> e.sdFlows.deliveryFromOrder(o.number(), null, null, user));
            tx(() -> e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", user));
            Doc b = tx(() -> e.sdFlows.billingFromDelivery(dl.number(), null, user));
            return tx(() -> e.act("sd", SdDocTypes.BILLING, b.number(), "post", user));
        };
        java.util.function.BiFunction<Long, String, Doc> receipt = (amount, ref) -> {
            Doc r = tx(() -> e.create("fi", "CUSTRECEIPT", ErpEnv.m("companyCode", "1000", "customer", customer, "postingDate", "2026-11-25", "currency", "INR", "amount", amount, "bankReference", ref), null));
            return tx(() -> e.act("fi", "CUSTRECEIPT", r.number(), "post", user));
        };
        tx(() -> e.refs.create("fi", FiTds.TDSCODE, new ReferenceService.Change("T-AGG", true, ErpEnv.m("name", "Synthetic test code", "itAct2025Ref", "TEST/AGG", "rateBp", 200L, "thresholdSingleMinor", 0L, "thresholdAggregateMinor", 150_000L,
                "thresholdBasis", "AGGREGATE", "baseRule", "EX_GST", "effectiveFrom", "2026-01-01", "signOffName", "Test CA", "signOffDate", "2026-01-02")), user));
        tx(() -> e.refs.create("fi", FiTds.TDSPARTY, new ReferenceService.Change("P-1", true, ErpEnv.m("companyCode", "1000", "party", customer, "direction", FiTds.RECEIVABLE, "tdsCode", "T-AGG", "validFrom", "2026-01-01")), user));

        step("TWO concurrent receipts of one customer: exactly one is treated as crossing the aggregate threshold, one deduction is booked, the counter has no lost update", () -> {
            Doc i1 = invoice.get(), i2 = invoice.get();
            long gross = Data.lng(i1.data(), "net") + Data.lng(i1.data(), "tax"), base = Data.lng(i1.data(), "net");
            assertEquals(100_000L, base);
            Doc r1 = receipt.apply(gross, "R1"), r2 = receipt.apply(gross - 2_000L, "R2");   // r2 is short by exactly the 2 percent of the base
            CountDownLatch aHolds = new CountDownLatch(1);
            AtomicReference<Throwable> err = new AtomicReference<>();
            long[] times = new long[2];
            try (PgBackend a = open(); PgBackend b = open()) {
                Thread ta = new Thread(() -> {
                    try { txOn(a, () -> { e.engine.transition("fi", "CUSTRECEIPT", r1.number(), "apply", Map.of("documents", String.valueOf(i1.data().get("fiNumber"))), user); aHolds.countDown(); sleep(900); return null; }); times[0] = System.nanoTime(); }
                    catch (Throwable t) { err.set(t); aHolds.countDown(); }
                });
                Thread tb = new Thread(() -> {
                    try { aHolds.await(); txOn(b, () -> e.engine.transition("fi", "CUSTRECEIPT", r2.number(), "apply", Map.of("documents", String.valueOf(i2.data().get("fiNumber"))), user)); times[1] = System.nanoTime(); }
                    catch (Throwable t) { err.set(t); }
                });
                ta.start(); tb.start(); ta.join(); tb.join();
            } catch (Exception ex) { throw new RuntimeException(ex); }
            assertEquals(null, err.get());
            assertTrue(times[1] >= times[0], "the second application finished only after the first committed (it waited on the counter row)");
            assertEquals("PAID", String.valueOf(tx(() -> e.billing.paymentStatus(i1)).get("status")));
            assertEquals("PAID", String.valueOf(tx(() -> e.billing.paymentStatus(i2)).get("status")), "the second receipt crossed the threshold on the counter the first left behind: invoice cleared with TDS");
            assertEquals("1", pg.one("SELECT count(*) FROM fi.record WHERE kind = 'TDSENTRY' AND data ->> 'party' = '" + customer + "'"), "exactly one deduction");
            var pos = positions.find("1000", customer, FiTds.RECEIVABLE, "T-AGG", "2026-27").orElseThrow();
            assertEquals(200_000L, pos.ytdBaseMinor());
            assertEquals(2_000L, pos.ytdDeductedMinor());
            assertEquals(2_000L, PostgresCloseTest.balance(store, "170500"), "the TDS receivable account carries exactly the one deduction");
            assertEquals("0", pg.one("SELECT count(*) FROM fi.record WHERE kind = 'TDSEXC'"), "no exception was raised");
        });

        step("unapply on real PostgreSQL: the TDS posting is reversed, the items reopen, the counter is given back", () -> {
            String no = pg.one("SELECT data ->> 'receiptNumber' FROM fi.record WHERE kind = 'TDSENTRY' AND status = 'OPEN' LIMIT 1");
            tx(() -> e.engine.transition("fi", "CUSTRECEIPT", no, "unapply", Map.of("reason", "test"), user));
            assertEquals(0L, PostgresCloseTest.balance(store, "170500"));
            var pos = positions.find("1000", customer, FiTds.RECEIVABLE, "T-AGG", "2026-27").orElseThrow();
            assertEquals(100_000L, pos.ytdBaseMinor());
            assertEquals(0L, pos.ytdDeductedMinor());
            assertEquals("REVERSED", pg.one("SELECT status FROM fi.record WHERE kind = 'TDSENTRY' LIMIT 1"));
        });

        // ---- WP-03: payable side on real stores (V10) ---------------------------------------------------------------------------------------------------
        config.values.put("fi.ap.payment_terms_days", 30L);
        config.values.put("fi.tds.payable_enabled", true);
        tx(() -> e.refs.create("fi", FiTds.TDSCODE, new ReferenceService.Change("T-PAY", true, ErpEnv.m("name", "Synthetic payable test code", "itAct2025Ref", "TEST/PAY", "rateBp", 1000L, "thresholdSingleMinor", 0L, "thresholdAggregateMinor", 0L,
                "thresholdBasis", "ANY", "baseRule", "EX_GST", "effectiveFrom", "2026-01-01", "signOffName", "Test CA", "signOffDate", "2026-01-02")), user));
        tx(() -> e.refs.create("fi", FiTds.TDSPARTY, new ReferenceService.Change("PV-1", true, ErpEnv.m("companyCode", "1000", "party", vendor, "direction", FiTds.PAYABLE, "tdsCode", "T-PAY", "validFrom", "2026-01-01", "panAvailable", true, "pan", "AAAPA1234A")), user));
        step("V10: a challan needs a real quarter, a positive amount and the same bank reference cannot be recorded twice", () -> {
            Instant at = Instant.parse("2026-11-19T09:30:00Z");
            Map<String, Object> ok = ErpEnv.m("tdsCode", "T-PAY", "taxYear", "2026-27", "quarter", "Q3", "challanNo", "RAW-1", "bsrCode", "0000001", "depositDate", "2026-12-20", "amountMinor", 100L);
            java.util.function.BiFunction<String, Map<String, Object>, Doc> raw = (n, d) -> new Doc(0, "TDSCHALLAN", n, "1000", "DRAFT", null, null, "INR", 0, d, "u", at, "u", at, 0);
            tx(() -> records.of("fi").insert(raw.apply("TC-RAW1", ok)));
            Map<String, Object> badQ = new java.util.LinkedHashMap<>(ok); badQ.put("quarter", "Q5"); badQ.put("challanNo", "RAW-2");
            assertThrows(RuntimeException.class, () -> tx(() -> records.of("fi").insert(raw.apply("TC-RAW2", badQ))), "quarter");
            Map<String, Object> zero = new java.util.LinkedHashMap<>(ok); zero.put("amountMinor", 0L); zero.put("challanNo", "RAW-3");
            assertThrows(RuntimeException.class, () -> tx(() -> records.of("fi").insert(raw.apply("TC-RAW3", zero))), "zero amount");
            assertThrows(RuntimeException.class, () -> tx(() -> records.of("fi").insert(raw.apply("TC-RAW4", ok))), "the same bank reference twice");
            pg.run("DELETE FROM fi.record WHERE kind = 'TDSCHALLAN'");
        });
        step("payment run with withholding on PostgreSQL: Dr AP gross, Cr bank net, Cr TDS payable; entry, counter and challan; over-allocation refused", () -> {
            Doc iv = tx(() -> e.create("mm", MmDocTypes.IV, ErpEnv.m("companyCode", "1000", "po", po0.number(), "vendor", vendor, "invoiceNumber", "PV-INV-1", "invoiceDate", "2026-11-19", "docDate", "2026-11-19", "currency", "INR", "grossAmount", 40_000L),
                    List.of(ErpEnv.m("poLine", 1L, "qty", 10L, "unitPrice", 4_000L))));
            tx(() -> e.act("mm", MmDocTypes.IV, iv.number(), "post", user));
            Doc run = tx(() -> e.create("fi", "PAYRUN", ErpEnv.m("companyCode", "1000", "dueUntil", "2026-12-19", "postingDate", "2026-12-19"), null));
            tx(() -> e.act("fi", "PAYRUN", run.number(), "propose", user));
            Doc posted = tx(() -> e.act("fi", "PAYRUN", run.number(), "post", user));
            assertEquals(-4_000L, PostgresCloseTest.balance(store, "230400"));
            assertEquals("1", pg.one("SELECT count(*) FROM fi.record WHERE kind = 'TDSENTRY' AND data ->> 'direction' = 'PAYABLE'"));
            assertEquals("4000", pg.one("SELECT ytd_deducted_minor FROM fi.tds_position WHERE direction = 'PAYABLE' AND party = '" + vendor + "'"));
            Map<String, Object> h = ErpEnv.m("companyCode", "1000", "tdsCode", "T-PAY", "taxYear", "2026-27", "quarter", "Q3", "challanNo", "CH-PG-1", "bsrCode", "0000001", "depositDate", "2026-12-20", "currency", "INR", "amountMinor", 4_001L);
            assertTrue(assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.create("fi", "TDSCHALLAN", h, null))).getMessage().contains("exceeds the open payable"));
            h.put("amountMinor", 4_000L);
            Doc c = tx(() -> e.create("fi", "TDSCHALLAN", h, null));
            tx(() -> e.act("fi", "TDSCHALLAN", c.number(), "deposit", user));
            assertEquals(0L, PostgresCloseTest.balance(store, "230400"), "the deposit discharged the liability");
            assertEquals(c.number(), pg.one("SELECT data ->> 'challan' FROM fi.record WHERE kind = 'TDSENTRY' AND data ->> 'direction' = 'PAYABLE'"));
            assertTrue(assertThrows(PlatformException.Conflict.class, () -> tx(() -> e.engine.transition("fi", "PAYRUN", posted.number(), "reverse", Map.of("reason", "t"), user))).getMessage().contains("deposited"));
        });
        step("payment run reversal on PostgreSQL gives back posting, clearing, entry and counter", () -> {
            Doc iv = tx(() -> e.create("mm", MmDocTypes.IV, ErpEnv.m("companyCode", "1000", "po", po0.number(), "vendor", vendor, "invoiceNumber", "PV-INV-2", "invoiceDate", "2026-11-19", "docDate", "2026-11-19", "currency", "INR", "grossAmount", 20_000L),
                    List.of(ErpEnv.m("poLine", 1L, "qty", 5L, "unitPrice", 4_000L))));
            tx(() -> e.act("mm", MmDocTypes.IV, iv.number(), "post", user));
            Doc run = tx(() -> e.create("fi", "PAYRUN", ErpEnv.m("companyCode", "1000", "dueUntil", "2026-12-19", "postingDate", "2026-12-19"), null));
            tx(() -> e.act("fi", "PAYRUN", run.number(), "propose", user));
            tx(() -> e.act("fi", "PAYRUN", run.number(), "post", user));
            assertEquals(-2_000L, PostgresCloseTest.balance(store, "230400"));
            long deducted = Long.parseLong(pg.one("SELECT ytd_deducted_minor FROM fi.tds_position WHERE direction = 'PAYABLE' AND party = '" + vendor + "'"));
            assertEquals(6_000L, deducted);
            tx(() -> e.engine.transition("fi", "PAYRUN", run.number(), "reverse", Map.of("reason", "wrong run"), user));
            assertEquals(0L, PostgresCloseTest.balance(store, "230400"));
            assertEquals("4000", pg.one("SELECT ytd_deducted_minor FROM fi.tds_position WHERE direction = 'PAYABLE' AND party = '" + vendor + "'"));
            assertEquals("REVERSED", pg.one("SELECT status FROM fi.record WHERE kind = 'PAYRUN' AND number = '" + run.number() + "'"));
        });
        step("V15 (A-725): a linked vendor credit note reduces THAT invoice's base on real PostgreSQL; the link table refuses a self-link and a second active link of one credit note", () -> {
            Doc iv3 = tx(() -> e.create("mm", MmDocTypes.IV, ErpEnv.m("companyCode", "1000", "po", po0.number(), "vendor", vendor, "invoiceNumber", "PV-INV-3", "invoiceDate", "2026-11-19", "docDate", "2026-11-19", "currency", "INR", "grossAmount", 40_000L),
                    List.of(ErpEnv.m("poLine", 1L, "qty", 10L, "unitPrice", 4_000L))));
            Doc ivp = tx(() -> e.act("mm", MmDocTypes.IV, iv3.number(), "post", user));
            String cn = tx(() -> posting.post(new com.alphaxine.alphavyne.fi.api.PostingRequest("VENDOR_PAYMENT", "1000", java.time.LocalDate.of(2026, 11, 20), "INR", "fi", "TEST", "CN-PG-1", vendor, "Credit note", "CN-PG-1", Map.of(),
                    List.of(new com.alphaxine.alphavyne.fi.api.PostingRequest.Item("AMOUNT", 4_000L)), List.of(), "test")).documentNumber());
            Map<String, Object> link = ErpEnv.m("companyCode", "1000", "party", vendor, "creditEntry", cn, "invoiceEntry", String.valueOf(ivp.data().get("fiNumber")));
            tx(() -> e.create("fi", FiTds.TDSCREDITLINK, link, null));
            assertThrows(PlatformException.Conflict.class, () -> tx(() -> e.create("fi", FiTds.TDSCREDITLINK, link, null)), "linked once");
            Instant at = Instant.parse("2026-11-19T09:30:00Z");
            java.util.function.BiFunction<String, Map<String, Object>, Doc> raw = (n, d) -> new Doc(0, FiTds.TDSCREDITLINK, n, "1000", "ACTIVE", null, null, null, 0, d, "u", at, "u", at, 0);
            assertThrows(RuntimeException.class, () -> tx(() -> records.of("fi").insert(raw.apply("TL-RAW1", ErpEnv.m("party", vendor, "creditEntry", "X1", "invoiceEntry", "X1")))), "a document cannot be linked to itself (CHECK)");
            assertThrows(RuntimeException.class, () -> tx(() -> records.of("fi").insert(raw.apply("TL-RAW2", ErpEnv.m("party", vendor, "creditEntry", cn, "invoiceEntry", "OTHER")))), "one active link per credit note (unique index), even past the Java check");
            Doc run = tx(() -> e.create("fi", "PAYRUN", ErpEnv.m("companyCode", "1000", "dueUntil", "2026-12-19", "postingDate", "2026-12-19"), null));
            Doc prop = tx(() -> e.act("fi", "PAYRUN", run.number(), "propose", user));
            @SuppressWarnings("unchecked") Map<String, Object> pay0 = ((List<Map<String, Object>>) prop.data().get("payments")).get(0);
            assertEquals(60_000L - 4_000L, Data.lng(pay0, "amount"), "open items: INV-2 20,000 + INV-3 40,000 less the credit note 4,000");
            assertEquals(5_600L, Data.lng(pay0, "tds"), "base 20,000 + (40,000 - 4,000) = 56,000 at 10 percent; unlinked it would be 6,000");
            tx(() -> e.act("fi", "PAYRUN", run.number(), "post", user));
            assertEquals("9600", pg.one("SELECT ytd_deducted_minor FROM fi.tds_position WHERE direction = 'PAYABLE' AND party = '" + vendor + "'"));
        });
        step("V15 (A-726): an entry belongs to at most one challan - the database refuses to move it to another challan or to clear the link; setting it once is fine", () -> {
            String entry = pg.one("SELECT number FROM fi.record WHERE kind = 'TDSENTRY' AND data ->> 'direction' = 'PAYABLE' AND data ->> 'challan' IS NOT NULL LIMIT 1");
            String ch = pg.one("SELECT data ->> 'challan' FROM fi.record WHERE number = '" + entry + "'");
            assertTrue(entry != null && ch != null);
            assertThrows(RuntimeException.class, () -> pg.run("UPDATE fi.record SET data = jsonb_set(data, '{challan}', '\"TC-OTHER\"') WHERE number = '" + entry + "'"), "another challan");
            assertThrows(RuntimeException.class, () -> pg.run("UPDATE fi.record SET data = data - 'challan' WHERE number = '" + entry + "'"), "clearing the link");
            pg.run("UPDATE fi.record SET data = jsonb_set(data, '{note}', '\"x\"') WHERE number = '" + entry + "'");   // any other change is allowed
            assertEquals(ch, pg.one("SELECT data ->> 'challan' FROM fi.record WHERE number = '" + entry + "'"));
            // a second challan cannot take an entry that is already deposited, and an amount above the open payable is refused (not warned)
            Map<String, Object> h = ErpEnv.m("companyCode", "1000", "tdsCode", "T-PAY", "taxYear", "2026-27", "quarter", "Q3", "challanNo", "CH-PG-2", "bsrCode", "0000002", "depositDate", "2026-12-21", "currency", "INR", "amountMinor", 4_000L, "entries", entry);
            Doc c2 = tx(() -> e.create("fi", "TDSCHALLAN", h, null));
            assertTrue(assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.act("fi", "TDSCHALLAN", c2.number(), "deposit", user))).getMessage().contains("not an undeposited payable entry"));
            h.put("amountMinor", 99_999_999L); h.put("challanNo", "CH-PG-3"); h.remove("entries");
            assertTrue(assertThrows(PlatformException.Invalid.class, () -> tx(() -> e.create("fi", "TDSCHALLAN", h, null))).getMessage().contains("exceeds the open payable"), "over-allocation is refused");
            String open = pg.one("SELECT number FROM fi.record WHERE kind = 'TDSENTRY' AND data ->> 'direction' = 'PAYABLE' AND status = 'OPEN' AND data ->> 'challan' IS NULL LIMIT 1");
            pg.run("UPDATE fi.record SET data = jsonb_set(data, '{challan}', '\"TC-FIRST\"') WHERE number = '" + open + "'");
            assertThrows(RuntimeException.class, () -> pg.run("UPDATE fi.record SET data = jsonb_set(data, '{challan}', '\"TC-SECOND\"') WHERE number = '" + open + "'"), "a second challan");
        });
        step("A-720 on PostgreSQL: a vendor without a valid PAN is paid net at the higher rate (default 2000 bp) and Finance gets a NO_VALID_PAN exception", () -> {
            tx(() -> e.refs.update("fi", FiTds.TDSPARTY, "PV-1", new ReferenceService.Change("PV-1", true, ErpEnv.m("companyCode", "1000", "party", vendor, "direction", FiTds.PAYABLE, "tdsCode", "T-PAY", "validFrom", "2026-01-01", "pan", "TESTPAN01", "panAvailable", true)), user));
            config.values.put("fi.tds.higher_rate_no_pan_bp", 2000L);
            Doc iv = tx(() -> e.create("mm", MmDocTypes.IV, ErpEnv.m("companyCode", "1000", "po", po0.number(), "vendor", vendor, "invoiceNumber", "PV-INV-4", "invoiceDate", "2026-11-19", "docDate", "2026-11-19", "currency", "INR", "grossAmount", 20_000L),
                    List.of(ErpEnv.m("poLine", 1L, "qty", 5L, "unitPrice", 4_000L))));
            tx(() -> e.act("mm", MmDocTypes.IV, iv.number(), "post", user));
            long before = Long.parseLong(pg.one("SELECT ytd_deducted_minor FROM fi.tds_position WHERE direction = 'PAYABLE' AND party = '" + vendor + "'"));
            Doc run = tx(() -> e.create("fi", "PAYRUN", ErpEnv.m("companyCode", "1000", "dueUntil", "2026-12-19", "postingDate", "2026-12-19"), null));
            Doc prop = tx(() -> e.act("fi", "PAYRUN", run.number(), "propose", user));
            @SuppressWarnings("unchecked") Map<String, Object> pay0 = ((List<Map<String, Object>>) prop.data().get("payments")).get(0);
            assertEquals(4_000L, Data.lng(pay0, "tds"), "20 percent of 20,000, not 10 percent");
            assertEquals(16_000L, Data.lng(pay0, "bank"));
            tx(() -> e.act("fi", "PAYRUN", run.number(), "post", user));
            assertEquals(before + 4_000L, Long.parseLong(pg.one("SELECT ytd_deducted_minor FROM fi.tds_position WHERE direction = 'PAYABLE' AND party = '" + vendor + "'")));
            assertEquals("1", pg.one("SELECT count(*) FROM fi.record WHERE kind = 'TDSEXC' AND data ->> 'reasonCode' = 'NO_VALID_PAN' AND data ->> 'party' = '" + vendor + "'"));
        });
    }

    private PgBackend open() { try { return new PgBackend(db); } catch (java.io.IOException ex) { throw new IllegalStateException(ex); } }

    private static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); } }
}
