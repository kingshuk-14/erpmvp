package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.fi.internal.domain.PeriodStatus;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.fi.internal.service.DemoData;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.fi.internal.service.FxConverter;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.service.PostingService;
import com.alphaxine.alphavyne.fi.internal.service.ReportService;
import com.alphaxine.alphavyne.fi.internal.service.RevaluationService;
import com.alphaxine.alphavyne.fi.internal.service.SubledgerService;
import com.alphaxine.alphavyne.fi.internal.service.YearEndService;
import com.alphaxine.alphavyne.fi.internal.store.JdbcDeterminationStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcLedgerStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcSubledgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkService;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingService;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import java.lang.reflect.Constructor;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The REAL Jdbc* repositories (SQL, row mapping, parameter types, triggers) and the REAL services against a REAL PostgreSQL, through
 * harness.PgBackend (one persistent psql session). Transactions are issued by this test (BEGIN / COMMIT / ROLLBACK) exactly where
 * Spring's @Transactional would issue them: this proves the data-side behaviour (everything FI writes shares the caller's
 * transaction), NOT Spring's proxying. Run via db-tests/pg-stores.sh (needs AV_PG_DB = a database with all migrations applied).
 */
class PostgresStoreTest {
    static final String C = "1000";
    int steps = 0;
    PgBackend pg;

    @SuppressWarnings("unchecked")
    static <T> T make(Class<T> c, JdbcTemplate jdbc) throws Exception {
        Constructor<?> k = c.getDeclaredConstructor(JdbcTemplate.class);
        k.setAccessible(true);
        return (T) k.newInstance(jdbc);
    }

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

    @Test void everyStoreAndServiceWorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " checks against real PostgreSQL");
    }

    void scenario() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate();
        Clock clock = Clock.fixed(Instant.parse("2026-11-19T09:30:00.123456789Z"), ZoneOffset.UTC);
        RecordingAudit audit = new RecordingAudit();
        var mdStore = make((Class<com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataStore>) (Class<?>) Class.forName("com.alphaxine.alphavyne.platform.masterdata.internal.JdbcMasterDataStore"), jdbc);
        var numStore = make((Class<com.alphaxine.alphavyne.platform.numbering.internal.NumberRangeStore>) (Class<?>) Class.forName("com.alphaxine.alphavyne.platform.numbering.internal.JdbcNumberRangeStore"), jdbc);
        var linkStore = make((Class<com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkStore>) (Class<?>) Class.forName("com.alphaxine.alphavyne.platform.documents.internal.JdbcDocumentLinkStore"), jdbc);
        MasterDataService md = new MasterDataService(mdStore, new NumberingService(numStore, audit), audit, clock);
        DocumentLinkService links = new DocumentLinkService(linkStore, clock);
        JdbcLedgerStore store = new JdbcLedgerStore(jdbc);
        JdbcSubledgerStore subStore = new JdbcSubledgerStore(jdbc);
        JdbcDeterminationStore detStore = new JdbcDeterminationStore(jdbc);
        FiEnv.FakeOrg org = new FiEnv.FakeOrg();
        FxConverter fx = new FxConverter(md, md);
        LedgerService ledger = new LedgerService(store, subStore, fx, md, clock);
        ReportService reports = new ReportService(store);
        CompanyService companies = new CompanyService(store, ledger, org, md);
        DeterminationService det = new DeterminationService(detStore, store, audit, clock);
        PostingService posting = new PostingService(detStore, det, ledger, store, links, clock);
        SubledgerService subledger = new SubledgerService(subStore, store, ledger, links, clock, det);
        YearEndService yearEnd = new YearEndService(store, ledger, clock);
        RevaluationService reval = new RevaluationService(store, subStore, detStore, det, ledger, fx, clock);

        pg.rows("CREATE SCHEMA IF NOT EXISTS mm_test");
        pg.rows("CREATE TABLE mm_test.goods_receipt (id TEXT PRIMARY KEY, value BIGINT NOT NULL, fi_document TEXT)");

        step("bootstrap: chart of accounts, starter determination rules and company 1000 + 2000", () -> {
            assertTrue(tx(() -> ledger.bootstrapIfEmpty()));
            assertFalse(tx(() -> ledger.bootstrapIfEmpty()));
            assertTrue(tx(() -> det.seedDefaultsIfEmpty("system")) > 15);
            org.companies.put(C, "INR");
            org.companies.put("2000", "USD");
            tx(() -> companies.enable(new CompanyService.EnableRequest(C, null, null, 2026, null, null), "test"));
            tx(() -> companies.enable(new CompanyService.EnableRequest("2000", "EUR", null, 2026, null, null), "test"));
            assertEquals(2, store.companies().size());
            assertEquals("EUR", store.company("2000").orElseThrow().groupCurrency());
            assertEquals(12, store.periods(C).size());
            assertTrue(store.assignedAccounts(C).contains("160200"));
            assertTrue(store.accounts().stream().anyMatch(a -> a.code().equals("150100") && "AR".equals(a.reconType())));
        });

        step("master data on Postgres: exchange rates (history, inverse) and partners with roles", () -> {
            tx(() -> md.createRate(new MasterDataService.RateRequest("USD", "INR", null, LocalDate.parse("2026-04-01"), new BigDecimal("83.25")), "u"));
            tx(() -> md.createRate(new MasterDataService.RateRequest("USD", "EUR", null, LocalDate.parse("2026-04-01"), new BigDecimal("0.92")), "u"));
            assertEquals(new BigDecimal("83.2500000000"), md.rate("USD", "INR", "M", LocalDate.parse("2026-05-01")).orElseThrow());
            assertEquals(0, new BigDecimal("0.012012012012").compareTo(md.rate("INR", "USD", "M", LocalDate.parse("2026-05-01")).orElseThrow()));
            assertThrows(PlatformException.Conflict.class, () -> tx(() -> md.createRate(new MasterDataService.RateRequest("USD", "INR", null, LocalDate.parse("2026-04-01"), new BigDecimal("1")), "u")));
        });
        String cust = tx(() -> md.createPartner(new MasterDataService.PartnerRequest("ORGANISATION", "Cust Co", null, "IN", null, null, null, null, List.of("CUSTOMER"), null, null), "u")).number();
        String vend = tx(() -> md.createPartner(new MasterDataService.PartnerRequest("ORGANISATION", "Vend Co", null, "IN", null, null, null, null, List.of("VENDOR"), null, null), "u")).number();

        step("PostingApi on Postgres: caller's row and FI document commit together; hash chain verifies after read-back", () -> {
            PostingResult r = tx(() -> {
                pg.rows("INSERT INTO mm_test.goods_receipt (id, value) VALUES ('5000001', 250000)");
                PostingResult p = posting.post(new PostingRequest(BusinessEvents.GR_FOR_PO, C, LocalDate.parse("2026-06-10"), "INR", "mm", "MM_GR", "5000001", null,
                        null, null, Map.of("materialGroup", "RM"), List.of(new PostingRequest.Item("VALUE", 250000)), List.of(new DocumentRef("MM_PO", "4500001")), "mm.user"));
                pg.rows("UPDATE mm_test.goods_receipt SET fi_document = '" + p.documentNumber() + "' WHERE id = '5000001'");
                return p;
            });
            assertEquals("JV/26-27/000001", r.documentNumber());
            assertEquals("140100", r.lines().get(0).account());
            assertEquals(r.documentNumber(), pg.one("SELECT fi_document FROM mm_test.goods_receipt WHERE id='5000001'"));
            assertTrue(ledger.verifyChain(C).ok());
            JournalEntry e = store.findEntry(C, r.documentNumber()).orElseThrow();
            assertEquals(Instant.parse("2026-11-19T09:30:00.123456Z"), e.postedAt());
            assertEquals(2, e.hashVersion());
            assertEquals(2, links.flow(new DocumentRef("MM_PO", "4500001"), 20).size());
        });

        step("a failed posting rolls back the caller's own row, the FI counters, the chain head and the registers (real ROLLBACK)", () -> {
            long rule = detStore.rules("GR_FOR_PO").stream().filter(x -> x.accountKey().equals("INVENTORY") && x.materialGroup().equals("*")).findFirst().orElseThrow().id();
            tx(() -> det.updateRule(rule, null, null, false, "admin"));
            String headBefore = pg.one("SELECT last_seq || '/' || last_hash FROM fi.ledger_head WHERE company_code='1000'");
            String counterBefore = pg.one("SELECT last_value FROM fi.number_counter WHERE company_code='1000' AND key='JV/26-27'");
            assertThrows(LedgerException.class, () -> tx(() -> {
                pg.rows("INSERT INTO mm_test.goods_receipt (id, value) VALUES ('5000002', 100)");
                posting.post(new PostingRequest(BusinessEvents.GR_FOR_PO, C, LocalDate.parse("2026-06-10"), "INR", "mm", "MM_GR", "5000002", null,
                        null, null, Map.of(), List.of(new PostingRequest.Item("VALUE", 100)), List.of(), "mm.user"));
            }));
            assertEquals("0", pg.one("SELECT count(*) FROM mm_test.goods_receipt WHERE id='5000002'"));
            assertEquals(headBefore, pg.one("SELECT last_seq || '/' || last_hash FROM fi.ledger_head WHERE company_code='1000'"));
            assertEquals(counterBefore, pg.one("SELECT last_value FROM fi.number_counter WHERE company_code='1000' AND key='JV/26-27'"));
            assertEquals("0", pg.one("SELECT count(*) FROM fi.posting_ref WHERE source_id='5000002'"));
            assertEquals("0", pg.one("SELECT count(*) FROM documents.document_link WHERE source_id='5000002'"));
            // the same, but the failure happens AFTER FI wrote everything: the caller throws after a successful post
            tx(() -> det.updateRule(rule, null, null, true, "admin"));
            assertThrows(IllegalStateException.class, () -> tx(() -> {
                pg.rows("INSERT INTO mm_test.goods_receipt (id, value) VALUES ('5000003', 100)");
                posting.post(new PostingRequest(BusinessEvents.GR_FOR_PO, C, LocalDate.parse("2026-06-10"), "INR", "mm", "MM_GR", "5000003", null,
                        null, null, Map.of(), List.of(new PostingRequest.Item("VALUE", 100)), List.of(), "mm.user"));
                throw new IllegalStateException("caller fails after FI posted");
            }));
            assertEquals("0", pg.one("SELECT count(*) FROM mm_test.goods_receipt WHERE id='5000003'"));
            assertEquals("0", pg.one("SELECT count(*) FROM fi.journal_entry WHERE company_code='1000' AND narration LIKE '%5000003%'"));
            assertEquals(headBefore, pg.one("SELECT last_seq || '/' || last_hash FROM fi.ledger_head WHERE company_code='1000'"));
            assertEquals("0", pg.one("SELECT count(*) FROM fi.posting_ref WHERE source_id='5000003'"));
            // numbering stayed gapless: the next document gets the next number
            PostingResult next = tx(() -> posting.post(new PostingRequest(BusinessEvents.GR_FOR_PO, C, LocalDate.parse("2026-06-11"), "INR", "mm", "MM_GR", "5000004", null,
                    null, null, Map.of(), List.of(new PostingRequest.Item("VALUE", 5000)), List.of(), "mm.user")));
            assertEquals("JV/26-27/000002", next.documentNumber());
            assertEquals(2L, next.sequence());
        });

        step("idempotency on Postgres: the same business document cannot be posted twice", () -> {
            assertThrows(PlatformException.Conflict.class, () -> tx(() -> posting.post(new PostingRequest(BusinessEvents.GR_FOR_PO, C, LocalDate.parse("2026-06-10"), "INR", "mm", "MM_GR", "5000001", null,
                    null, null, Map.of(), List.of(new PostingRequest.Item("VALUE", 250000)), List.of(), "mm.user"))));
            assertEquals("2", pg.one("SELECT count(*) FROM fi.journal_entry WHERE company_code='1000'"));
        });

        step("foreign-currency posting: stored rate, txn/local/group amounts and hash survive the round trip", () -> {
            PostingResult r = tx(() -> posting.post(new PostingRequest(BusinessEvents.SALES_BILLING, C, LocalDate.parse("2026-06-12"), "USD", "sd", "SD_BILLING", "B1", cust, null, null,
                    Map.of(), List.of(new PostingRequest.Item("GROSS", 100_00), new PostingRequest.Item("NET", 100_00)), List.of(), "sd.user")));
            JournalEntry e = store.findEntry(C, r.documentNumber()).orElseThrow();
            assertEquals(8_325_00, e.lines().get(0).debit());
            assertEquals(100_00, e.lines().get(0).txnDebit());
            assertEquals(new BigDecimal("83.2500000000"), e.lines().get(0).rate());
            assertEquals("USD", e.lines().get(0).currency());
            assertEquals(8_325_00, e.lines().get(0).groupDebit());
            assertEquals(cust, e.lines().get(0).partner());
            assertTrue(ledger.verifyChain(C).ok());
            assertEquals(1, subledger.openItems(C, "AR", cust, true).size());
            assertEquals(100_00, subledger.openItems(C, "AR", cust, true).get(0).residualTxn());
        });

        step("company 2000 (USD local, EUR group): separate numbering, chain and group amounts from the rate table", () -> {
            JournalEntry e = tx(() -> ledger.post(new Draft("2000", LocalDate.parse("2026-06-12"), EntryType.STANDARD, EntryScope.ALL, "t", "",
                    List.of(new Draft.DraftLine("160200", 1_000_00L, null, ""), new Draft.DraftLine("310100", null, 1_000_00L, "")), null), "u"));
            assertEquals("JV/26-27/000001", e.number());
            assertEquals(1L, e.seq());
            assertEquals(920_00, e.lines().get(0).groupDebit());
            assertTrue(ledger.verifyChain("2000").ok());
            assertTrue(ledger.verifyChain(C).ok());
            assertEquals(920_00, reports.trialBalance("2000", Ledger.IND_AS, null, null, true).totalDebit());
        });

        step("rounding residual is absorbed and the entry commits (DB checks local and group balance)", () -> {
            md.createRate(new MasterDataService.RateRequest("EUR", "INR", null, LocalDate.parse("2026-04-01"), new BigDecimal("83.333333")), "u");
            JournalEntry e = tx(() -> ledger.post(new Draft(C, LocalDate.parse("2026-06-13"), EntryType.STANDARD, EntryScope.ALL, "t", "",
                    List.of(new Draft.DraftLine("160200", 1L, null, "", "EUR", null, null), new Draft.DraftLine("160200", 1L, null, "", "EUR", null, null),
                            new Draft.DraftLine("160200", 1L, null, "", "EUR", null, null), new Draft.DraftLine("310100", null, 3L, "", "EUR", null, null)), null), "u"));
            assertEquals(e.totalDebit(), e.totalCredit());
            assertTrue(ledger.verifyChain(C).ok());
        });

        step("sub-ledger on Postgres: clear invoice against receipt, reconciliation agrees with the GL, DB trigger demands a partner", () -> {
            PostingResult b = tx(() -> posting.post(new PostingRequest(BusinessEvents.SALES_BILLING, C, LocalDate.parse("2026-06-14"), "INR", "sd", "SD_BILLING", "B2", cust, null, null,
                    Map.of(), List.of(new PostingRequest.Item("GROSS", 500_00), new PostingRequest.Item("NET", 500_00)), List.of(), "sd.user")));
            PostingResult p = tx(() -> posting.post(new PostingRequest(BusinessEvents.CUSTOMER_RECEIPT, C, LocalDate.parse("2026-06-15"), "INR", "sd", "SD_RECEIPT", "R2", cust, null, null,
                    Map.of(), List.of(new PostingRequest.Item("AMOUNT", 200_00)), List.of(), "sd.user")));
            List<OpenItem> items = subledger.openItems(C, "AR", cust, true);
            long inv = items.stream().filter(i -> i.entryNumber().equals(b.documentNumber())).findFirst().orElseThrow().id();
            long pay = items.stream().filter(i -> i.entryNumber().equals(p.documentNumber())).findFirst().orElseThrow().id();
            tx(() -> subledger.clear(C, List.of(inv, pay), "part payment", "fin"));
            OpenItem rest = subledger.openItems(C, "AR", cust, true).stream().filter(i -> i.id() == inv).findFirst().orElseThrow();
            assertEquals(300_00, rest.residualLocal());
            assertEquals(500_00, rest.amountLocal());
            assertTrue(subledger.reconciliation(C).stream().allMatch(x -> x.difference() == 0), String.valueOf(subledger.reconciliation(C)));
            assertEquals(1, links.flow(new DocumentRef("FI_DOC", C + ":" + b.documentNumber()), 30).stream().filter(l -> l.kind().name().equals("CLEARING")).count());
            // manual journals may not touch reconciliation accounts; and the database itself refuses a partner-less line
            assertThrows(LedgerException.class, () -> tx(() -> ledger.post(new Draft(C, LocalDate.parse("2026-06-14"), EntryType.STANDARD, EntryScope.ALL, "x", "",
                    List.of(new Draft.DraftLine("150100", 5L, null, ""), new Draft.DraftLine("310100", null, 5L, "")), null), "u")));
            DataAccessException ex = assertThrows(DataAccessException.class, () -> tx(() -> {
                pg.rows("INSERT INTO fi.journal_entry (company_code,seq,number,entry_date,period_id,fy,type,scope,narration,posted_by,posted_at,prev_hash,hash,local_currency,group_currency,hash_version) "
                        + "VALUES ('1000',99,'X1','2026-06-14','2026-06',2026,'STANDARD','ALL','t','u',now(),'p','h','INR','INR',2)");
                pg.rows("INSERT INTO fi.journal_line (company_code,entry_number,line_no,account_code,debit,credit,txn_currency,txn_debit,txn_credit,rate,group_debit,group_credit) VALUES "
                        + "('1000','X1',1,'150100',5,0,'INR',5,0,1,5,0),('1000','X1',2,'310100',0,5,'INR',0,5,1,0,5)");
            }));
            assertTrue(ex.getMessage().contains("business partner is required"), ex.getMessage());
        });

        step("reversal on Postgres: reversal links, open items cleared, cleared documents refuse reversal", () -> {
            PostingResult b = tx(() -> posting.post(new PostingRequest(BusinessEvents.SALES_BILLING, C, LocalDate.parse("2026-06-16"), "INR", "sd", "SD_BILLING", "B3", cust, null, null,
                    Map.of(), List.of(new PostingRequest.Item("GROSS", 40_00), new PostingRequest.Item("NET", 40_00)), List.of(), "sd.user")));
            PostingResult rev = tx(() -> posting.reverse(new ReversalRequest(C, b.documentNumber(), null, "wrong customer", "sd", "sd.user")));
            assertTrue(rev.documentNumber().startsWith("RV/"));
            assertEquals(0, subledger.openItems(C, "AR", cust, true).stream().filter(i -> i.entryNumber().equals(b.documentNumber())).count());
            assertTrue(ledger.verifyChain(C).ok());
            assertThrows(LedgerException.class, () -> tx(() -> posting.reverse(new ReversalRequest(C, b.documentNumber(), null, "again", "sd", "u"))));
            assertThrows(LedgerException.class, () -> tx(() -> posting.reverse(new ReversalRequest(C, rev.documentNumber(), null, "x", "sd", "u"))));
        });

        step("FX revaluation on Postgres: gain booked, reversed next day, reconciliation unchanged", () -> {
            md.createRate(new MasterDataService.RateRequest("USD", "INR", null, LocalDate.parse("2026-06-30"), new BigDecimal("85")), "u");
            var res = tx(() -> reval.run(C, LocalDate.parse("2026-06-30"), "fin"));
            assertEquals(175_00, res.preview().arDifference());   // USD 100.00: 8,325.00 INR booked, 8,500.00 at the key-date rate
            assertTrue(res.reversalNumber() != null && res.reversalNumber().startsWith("RV/"));
            assertTrue(ledger.verifyChain(C).ok());
            assertTrue(subledger.reconciliation(C).stream().allMatch(x -> x.difference() == 0));
        });

        step("realised FX on Postgres: foreign clearing at a different rate posts the gain, the balancing item is cleared and the sub-ledger still agrees", () -> {
            md.createRate(new MasterDataService.RateRequest("USD", "INR", null, LocalDate.parse("2026-07-02"), new BigDecimal("90")), "u");
            PostingResult b = tx(() -> posting.post(new PostingRequest(BusinessEvents.SALES_BILLING, C, LocalDate.parse("2026-06-30"), "USD", "sd", "SD_BILLING", "BX1", cust, null, null,
                    Map.of(), List.of(new PostingRequest.Item("GROSS", 50_00), new PostingRequest.Item("NET", 50_00)), List.of(), "sd.user")));
            PostingResult p = tx(() -> posting.post(new PostingRequest(BusinessEvents.CUSTOMER_RECEIPT, C, LocalDate.parse("2026-07-02"), "USD", "sd", "SD_RECEIPT", "RX1", cust, null, null,
                    Map.of(), List.of(new PostingRequest.Item("AMOUNT", 50_00)), List.of(), "sd.user")));
            List<OpenItem> items = subledger.openItems(C, "AR", cust, true);
            long inv = items.stream().filter(i -> i.entryNumber().equals(b.documentNumber())).findFirst().orElseThrow().id();
            long pay = items.stream().filter(i -> i.entryNumber().equals(p.documentNumber())).findFirst().orElseThrow().id();
            long before = reports.trialBalance(C, Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals("420500")).mapToLong(r -> r.credit() - r.debit()).sum();
            tx(() -> subledger.clear(C, List.of(inv, pay), "rate difference", "fin"));
            long after = reports.trialBalance(C, Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals("420500")).mapToLong(r -> r.credit() - r.debit()).sum();
            assertEquals(250_00, after - before);   // 50.00 USD: 4,250.00 INR booked, 4,500.00 collected
            assertEquals(0, subledger.openItems(C, "AR", cust, true).stream().filter(i -> i.id() == inv || i.id() == pay || i.entryNumber().startsWith("JV") && i.currency().equals("INR") && i.amountLocal() == -250_00).count());
            assertTrue(subledger.reconciliation(C).stream().allMatch(x -> x.difference() == 0), String.valueOf(subledger.reconciliation(C)));
            assertTrue(ledger.verifyChain(C).ok());
        });

        step("year-end close on Postgres: closing entry, carry-forward rows, periods closed for good (trigger)", () -> {
            tx(() -> ledger.postFromModule(new Draft(C, LocalDate.parse("2026-07-01"), EntryType.STANDARD, EntryScope.ALL, "salaries", "",
                    List.of(new Draft.DraftLine("520100", 30_000L, null, ""), new Draft.DraftLine("160200", null, 30_000L, "")), null), "u"));
            var pre = yearEnd.preview(C, 2026);
            assertTrue(pre.blockers().isEmpty(), String.valueOf(pre.blockers()));
            var res = tx(() -> yearEnd.close(C, 2026, "fin"));
            assertFalse(res.closingEntries().isEmpty());
            assertTrue(ledger.verifyChain(C).ok());
            for (Ledger l : Ledger.values()) {
                assertTrue(reports.trialBalance(C, l, null, null, false).balanced());
                assertEquals(0, reports.balanceSheet(C, l, LocalDate.parse("2027-03-31")).difference());
                var rows = yearEnd.carryForward(C, 2026, l);
                assertEquals(rows.stream().mapToLong(r -> r.debit()).sum(), rows.stream().mapToLong(r -> r.credit()).sum());
            }
            assertEquals("12", pg.one("SELECT count(*) FROM fi.fiscal_period WHERE company_code='1000' AND status='CLOSED'"));
            DataAccessException ex = assertThrows(DataAccessException.class, () -> tx(() -> pg.rows("UPDATE fi.fiscal_period SET status='OPEN' WHERE company_code='1000' AND id='2026-05'")));
            assertTrue(ex.getMessage().contains("closed for good"), ex.getMessage());
            assertThrows(LedgerException.class, () -> tx(() -> ledger.setPeriodStatus(C, "2026-05", PeriodStatus.OPEN, "u")));
            assertEquals(1, yearEnd.closes(C).size());
        });

        step("demo journal on Postgres: company 2000 loads, both frameworks balance, income difference is the capitalised development cost", () -> {
            tx(() -> DemoData.entries("2000", cust, vend).forEach(d -> {
                if (d.lines().stream().anyMatch(x -> x.partner() != null)) return;   // 2000 has no AR/AP recon accounts used by the demo here
                ledger.postFromModule(d, "demo");
            }));
            assertTrue(ledger.verifyChain("2000").ok());
            for (Ledger l : Ledger.values()) assertTrue(reports.trialBalance("2000", l, null, null, false).balanced());
            tx(() -> {
                var rest = DemoData.entries("2000", cust, vend).stream().filter(d -> d.lines().stream().anyMatch(x -> x.partner() != null)).toList();
                rest.forEach(d -> ledger.postFromModule(d, "demo"));
            });
            assertTrue(ledger.verifyChain("2000").ok());
            long ind = reports.incomeStatement("2000", Ledger.IND_AS, LocalDate.parse("2026-04-01"), LocalDate.parse("2027-03-31")).profit();
            long gaap = reports.incomeStatement("2000", Ledger.US_GAAP, LocalDate.parse("2026-04-01"), LocalDate.parse("2027-03-31")).profit();
            assertEquals(50_000_000L, ind - gaap);
            assertTrue(subledger.reconciliation("2000").stream().allMatch(x -> x.difference() == 0));
        });
    }
}
