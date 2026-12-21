package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiW2;
import com.alphaxine.alphavyne.fi.api.ScheduledReportSource;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.service.FiBankW2Service;
import com.alphaxine.alphavyne.fi.internal.service.FiW2Service;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.fi.internal.service.FiBankHook;
import com.alphaxine.alphavyne.fi.internal.service.FxConverter;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.service.ScheduledReportService;
import com.alphaxine.alphavyne.fi.internal.store.JdbcLedgerStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcSubledgerStore;
import com.alphaxine.alphavyne.p2p.P2pEnv;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.mail.api.MailApi;
import com.alphaxine.alphavyne.platform.mail.api.MailRequest;
import com.alphaxine.alphavyne.platform.mail.api.MailResult;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingService;
import com.alphaxine.alphavyne.platform.records.internal.JdbcRecordStores;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import com.alphaxine.alphavyne.ps.api.PsW1;
import com.alphaxine.alphavyne.ps.internal.service.PsW1Service;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** Gap wave 3 Finance, second slice, on a REAL PostgreSQL: V38 events, statutory workings, payment files, registers, equity statement, archive manifest, account currency report and virtual accounts through the real JSON record store and the real ledger store. */
class PostgresW3FiBTest {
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

    @Test void gapWave3SecondSliceWorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " gap wave 3 FI (second slice) checks against real PostgreSQL");
    }

    static String rec(String schema, String kind, String number, String status, String company, String date, long amount, String data) {
        return "INSERT INTO " + schema + ".record (kind, number, company_code, status, doc_date, currency, amount, data, created_by, created_at, updated_by, updated_at) VALUES ('" + kind + "', '" + number + "', "
                + (company == null ? "NULL" : "'" + company + "'") + ", '" + status + "', " + (date == null ? "NULL" : "'" + date + "'") + ", 'INR', " + amount + ", '" + data + "'::jsonb, 't', now(), 't', now())";
    }

    @SuppressWarnings("unchecked")
    void scenario() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate();
        Clock clock = Clock.fixed(Instant.parse("2026-12-10T09:30:00Z"), ZoneOffset.UTC);
        RecordingAudit audit = new RecordingAudit();
        JdbcRecordStores records = new JdbcRecordStores(jdbc);
        var mdStore = (com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.masterdata.internal.JdbcMasterDataStore", jdbc);
        var numStore = (com.alphaxine.alphavyne.platform.numbering.internal.NumberRangeStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.numbering.internal.JdbcNumberRangeStore", jdbc);
        NumberingService numbering = new NumberingService(numStore, audit);
        MasterDataService md = new MasterDataService(mdStore, numbering, audit, clock);
        JdbcLedgerStore store = new JdbcLedgerStore(jdbc);
        JdbcSubledgerStore subStore = new JdbcSubledgerStore(jdbc);
        FiEnv.FakeOrg org = new FiEnv.FakeOrg();
        LedgerService ledger = new LedgerService(store, subStore, new FxConverter(md, md), md, clock);
        CompanyService companies = new CompanyService(store, ledger, org, md);
        tx(() -> ledger.bootstrapIfEmpty());
        org.companies.put("1000", "INR");
        tx(() -> companies.enable(new CompanyService.EnableRequest("1000", null, null, 2026, null, null), "test"));
        P2pEnv.FakeConfig config = new P2pEnv.FakeConfig();
        Principal admin = new Principal("u-user", "fi.user", "Finance user", java.util.Set.of("*"), Map.of("COMPANY_CODE", java.util.Set.of("*"), "PLANT", java.util.Set.of("*")));

        step("migration V38: the advance, payroll, netting and exempt-lease events exist and carry no account mapping", () -> {
            assertEquals("6", pg.one("SELECT count(*) FROM fi.posting_event WHERE code IN ('CUSTOMER_ADVANCE','CUSTOMER_ADVANCE_TAX_ADJUST','CUSTOMER_ADVANCE_REFUND','PAYROLL_JOURNAL','LEASE_EXEMPT_PAYMENT','PARTNER_NETTING')"));
            assertTrue(Integer.parseInt(pg.one("SELECT count(*) FROM fi.posting_event_line WHERE event_code IN ('CUSTOMER_ADVANCE','PAYROLL_JOURNAL','PARTNER_NETTING')")) >= 12);
            assertEquals("0", pg.one("SELECT count(*) FROM fi.determination_rule WHERE event_code IN ('CUSTOMER_ADVANCE','PAYROLL_JOURNAL','PARTNER_NETTING','LEASE_EXEMPT_PAYMENT')"));
        });

        config.values.put(com.alphaxine.alphavyne.fi.api.FiW3Statutory.CFG_ENABLED, true);
        pg.run(rec("fi", "ref.FI_STAT_RULE", "T1", "ACTIVE", null, null, 0, "{\"engine\":\"TCS\",\"section\":\"TEST\",\"rateBp\":100,\"thresholdMinor\":5000,\"signOffName\":\"A\",\"signOffMembership\":\"1\",\"signOffDate\":\"2026-04-01\"}"));
        com.alphaxine.alphavyne.fi.internal.service.FiStatutoryService stat = new com.alphaxine.alphavyne.fi.internal.service.FiStatutoryService(records, config, store, clock);
        step("FI-127: a saved TCS working is stored once as JSON and counted in the cumulative value of the next one (data filter on the real store)", () -> {
            Map<String, Object> w1 = tx(() -> stat.tcs("1000", "T1", "C1", LocalDate.parse("2026-06-01"), 4000, false, false));
            assertEquals(0L, ((Number) w1.get("tax")).longValue());
            w1.put("reference", "INV-1");
            var s1 = tx(() -> stat.commit(w1, admin)); var s2 = tx(() -> stat.commit(w1, admin));
            assertEquals(s1.number(), s2.number());
            assertEquals("1", pg.one("SELECT count(*) FROM fi.record WHERE kind = 'STATWORK'"));
            Map<String, Object> w2 = tx(() -> stat.tcs("1000", "T1", "C1", LocalDate.parse("2026-07-01"), 3000, false, false));
            assertEquals(2000L, ((Number) w2.get("taxableAmount")).longValue());
            assertEquals(20L, ((Number) w2.get("tax")).longValue());
            assertEquals(1, stat.list("1000", "TCS").size());
        });

        step("FI-063: a payment file is generated once from a posted run and stored with its hash", () -> {
            config.values.put(com.alphaxine.alphavyne.fi.api.FiW3Bank.CFG_PAYFILE, true);
            pg.run(rec("fi", "PAYRUN", "PY-1", "POSTED", "1000", "2026-12-10", 100000, "{\"postingDate\":\"2026-12-10\",\"payments\":[{\"vendor\":\"V1\",\"currency\":\"INR\",\"amount\":100000,\"bank\":98000}]}"));
            pg.run(rec("fi", "ref.VENDOR_BANK", "B1", "ACTIVE", null, null, 0, "{\"vendor\":\"V1\",\"accountName\":\"Acme\",\"accountNumber\":\"1234567890\",\"ifsc\":\"TEST0000001\",\"isDefault\":true}"));
            pg.run(rec("fi", "ref.FI_PAYFILE_FORMAT", "F1", "ACTIVE", null, null, 0, "{\"name\":\"F1\",\"fileType\":\"PAIN001\",\"paymentMode\":\"NEFT\",\"companyCode\":\"1000\",\"debtorName\":\"Co\",\"debtorAccount\":\"555\"}"));
            com.alphaxine.alphavyne.fi.internal.service.FiPayFileService pf = new com.alphaxine.alphavyne.fi.internal.service.FiPayFileService(records, config, clock);
            var f1 = tx(() -> pf.generate("PY-1", "F1", admin)); var f2 = tx(() -> pf.generate("PY-1", "F1", admin));
            assertEquals(f1.number(), f2.number());
            assertTrue(((String) f1.data().get("content")).contains("<InstdAmt Ccy=\"INR\">980.00</InstdAmt>"));
            assertEquals("1", pg.one("SELECT count(*) FROM fi.record WHERE kind = 'PAYFILE'"));
        });

        step("FI-165, 134, 147, 016: register, equity statement, archive manifest and currency report over the real ledger store", () -> {
            com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine d1 = new com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine("160200", 10_000L, 0L, "cap");
            java.util.function.BiFunction<String, com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine[], Object> post = (date, ls) -> tx(() -> ledger.post(new com.alphaxine.alphavyne.fi.internal.domain.Draft("1000", LocalDate.parse(date),
                    com.alphaxine.alphavyne.fi.internal.domain.EntryType.STANDARD, com.alphaxine.alphavyne.fi.internal.domain.EntryScope.ALL, "t", "", List.of(ls), null), "t"));
            tx(() -> { ledger.addFiscalYear("1000", 2025, "t"); return null; });
            post.apply("2025-10-10", new com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine[] {new com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine("160200", 7_000L, 0L, null), new com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine("310100", 0L, 7_000L, null)});
            post.apply("2026-04-10", new com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine[] {d1, new com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine("310100", 0L, 10_000L, null)});
            post.apply("2026-06-10", new com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine[] {new com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine("160200", 5_000L, 0L, null), new com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine("410100", 0L, 5_000L, null)});
            config.values.put(com.alphaxine.alphavyne.fi.api.FiW3Report.CFG_REPORTS, true); config.values.put(com.alphaxine.alphavyne.fi.api.FiW3Report.CFG_ARCHIVE, true);
            pg.run(rec("fi", "ref.FI_REGISTER", "R1", "ACTIVE", null, null, 0, "{\"title\":\"Income\",\"accounts\":\"410100\"}"));
            pg.run(rec("fi", "ref.FI_EQUITY_COMPONENT", "CAP", "ACTIVE", null, null, 0, "{\"name\":\"Capital\",\"kind\":\"CAPITAL\",\"accounts\":\"310100\",\"sort\":1}"));
            pg.run(rec("fi", "ref.FI_EQUITY_COMPONENT", "RET", "ACTIVE", null, null, 0, "{\"name\":\"Retained\",\"kind\":\"RETAINED\",\"accounts\":\"320100\",\"sort\":2}"));
            com.alphaxine.alphavyne.fi.internal.service.FiDisclosureService dis = new com.alphaxine.alphavyne.fi.internal.service.FiDisclosureService(records, config, store, clock);
            Map<String, Object> reg = dis.register("1000", "R1", LocalDate.parse("2026-04-01"), LocalDate.parse("2026-12-31"));
            assertEquals(5_000L, ((Number) reg.get("totalCredit")).longValue());
            Map<String, Object> eq = dis.equityStatement("1000", 2026);
            assertEquals(5_000L, ((Number) eq.get("profitForTheYear")).longValue());
            assertEquals(22_000L, ((Number) eq.get("totalClosing")).longValue(), "7000 + 10000 capital, 5000 profit");
            var m = tx(() -> dis.createManifest("1000", 2025, admin));
            assertEquals(1L, ((Number) m.data().get("entries")).longValue());
            assertEquals(true, dis.verifyManifest("1000", 2025).get("ok"));
            assertEquals("1", pg.one("SELECT count(*) FROM fi.record WHERE kind = 'ARCHIVEMANIFEST'"));
            config.values.put(com.alphaxine.alphavyne.fi.api.FiW3Currency.CFG_ACCOUNT_CURRENCY, true);
            com.alphaxine.alphavyne.fi.internal.service.FiTranslationService tr = new com.alphaxine.alphavyne.fi.internal.service.FiTranslationService(store, config, md, md);
            Map<String, Object> cur = tr.accountCurrencyBalances("1000", "160200", LocalDate.parse("2026-12-31"), a -> null);
            assertEquals(1, ((List<?>) cur.get("rows")).size());
            assertEquals(22_000L, ((Number) ((Map<?, ?>) ((List<?>) cur.get("rows")).get(0)).get("localBalance")).longValue());
        });

        step("FI-090: a statement credit is matched to a customer through its virtual account", () -> {
            config.values.put(com.alphaxine.alphavyne.fi.api.FiW3Bank.CFG_VIRTUAL, true);
            pg.run(rec("fi", "BANKSTMT", "BS-1", "IMPORTED", "1000", "2026-12-10", 0, "{\"bankAccount\":\"160200\",\"stmtLines\":[{\"n\":1,\"date\":\"2026-12-10\",\"reference\":\"NEFT VA77\",\"description\":\"x\",\"amount\":5000}]}"));
            pg.run(rec("fi", "ref.FI_VIRTUAL_ACCOUNT", "VA77", "ACTIVE", null, null, 0, "{\"customer\":\"BP1\",\"companyCode\":\"1000\"}"));
            com.alphaxine.alphavyne.fi.internal.service.FiVirtualAccountService va = new com.alphaxine.alphavyne.fi.internal.service.FiVirtualAccountService(records, config, org, clock);
            Map<String, Object> p = va.propose("BS-1");
            assertEquals(1, ((List<?>) p.get("matched")).size());
        });
    }
}
