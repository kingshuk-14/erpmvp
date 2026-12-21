package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiW1;
import com.alphaxine.alphavyne.fi.api.ScheduledReportSource;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.service.BankReconciliationService;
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

/** Gap wave 1 Finance and Projects on a REAL PostgreSQL: bank line clearing against G/L items (real ledger), budget by fiscal year (JSONB filters) and the report schedule with its idempotent mail. No migration was added by this wave. */
class PostgresW1FinCoTest {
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

    @Test void gapWave1WorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " gap wave 1 FI/CO/PS checks against real PostgreSQL");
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

        step("FI-095: a bank statement line clears against the posting on the bank account, once, and a cleared item is no longer outstanding", () -> {
            BankReconciliationService bank = new BankReconciliationService(records, config, org, store);
            FiBankHook hook = new FiBankHook(bank);
            String entry = tx(() -> ledger.post(new Draft("1000", LocalDate.parse("2026-12-09"), EntryType.STANDARD, EntryScope.ALL, "Bank charges December", "",
                    List.of(new Draft.DraftLine("160200", null, 11_800L, ""), new Draft.DraftLine("550100", 11_800L, null, "")), null), "u").number());
            assertTrue(bank.glOutstanding("1000", "160200").isEmpty(), "switched off: no items");
            config.values.put(FiW1.CFG_BANK_GL_ITEMS, true);
            config.values.put("fi.bank.match_days", 3L);
            assertEquals(1, bank.glOutstanding("1000", "160200").size());
            pg.run(rec("fi", FiDocTypes.BANKSTMT, "BS-1", "IMPORTED", "1000", "2026-12-10", 0,
                    "{\"bankAccount\":\"160200\",\"currency\":\"INR\",\"openingBalance\":100000,\"closingBalance\":88200,\"stmtLines\":[{\"n\":1,\"date\":\"2026-12-09\",\"reference\":\"CHG-1\",\"description\":\"Bank charges\",\"amount\":-11800,\"status\":\"OPEN\"}]}"));
            Doc stmt = records.of("fi").find(FiDocTypes.BANKSTMT, "BS-1").orElseThrow();
            Doc matched = hook.onTransition(stmt, "automatch", Map.of(), admin);
            Map<String, Object> line = ((List<Map<String, Object>>) matched.data().get("stmtLines")).get(0);
            assertEquals("MATCHED", line.get("status"));
            assertTrue(String.valueOf(line.get("item")).startsWith("GL:" + entry + "#"), String.valueOf(line.get("item")));
            // a stored clearance takes the item out of the list (JSONB lookup over the statements)
            pg.run("UPDATE fi.record SET data = '{\"bankAccount\":\"160200\",\"stmtLines\":[{\"n\":1,\"date\":\"2026-12-09\",\"reference\":\"CHG-1\",\"description\":\"Bank charges\",\"amount\":-11800,\"status\":\"MATCHED\",\"item\":\"" + line.get("item") + "\"}]}'::jsonb WHERE kind = '" + FiDocTypes.BANKSTMT + "' AND number = 'BS-1'");
            assertTrue(bank.glOutstanding("1000", "160200").isEmpty());
        });

        step("PS-013: the budget is split by fiscal year from the stored year rows and the cost of the posting date, read through JSONB filters", () -> {
            PsW1Service ps = new PsW1Service(records, config);
            config.values.put(PsW1.CFG_BUDGET_YEARS, true);
            config.values.put(PsW1.CFG_FY_START_MONTH, 4L);
            pg.run(rec("ps", "PROJECT", "PJ-W1", "RELEASED", "1000", "2026-04-01", 0, "{\"lines\":[{\"wbs\":\"1.1\",\"leaf\":true,\"budget\":100000},{\"wbs\":\"1\",\"leaf\":false}]}"));
            pg.run(rec("ps", "ref." + PsW1.BUDGET_YEAR, "BY1", "ACTIVE", null, null, 0, "{\"project\":\"PJ-W1\",\"wbs\":\"1.1\",\"fiscalYear\":2026,\"amount\":60000}"));
            pg.run(rec("ps", "ref." + PsW1.BUDGET_YEAR, "BY2", "ACTIVE", null, null, 0, "{\"project\":\"PJ-W1\",\"wbs\":\"1.1\",\"fiscalYear\":2027,\"amount\":40000}"));
            pg.run(rec("ps", "PSCOST", "PC-1", "POSTED", "1000", "2027-02-10", 70000, "{\"project\":\"PJ-W1\",\"wbs\":\"1.1\"}"));
            Map<String, Object> r = ps.budgetByYear("PJ-W1");
            Map<String, Object> row = ((List<Map<String, Object>>) r.get("rows")).get(0);
            assertEquals(100000L, ((Number) row.get("budget")).longValue());
            assertEquals(100000L, ((Number) row.get("assignedToYears")).longValue());
            assertEquals(1L, ((Number) r.get("yearsOverBudget")).longValue(), "70,000 of cost against 60,000 set aside for the fiscal year starting April 2026");
        });

        step("FI report schedule: a due schedule mails the CSV once per month to the internal addresses (idempotency key) and mail off sends nothing", () -> {
            List<MailRequest> sent = new ArrayList<>();
            boolean[] on = {false};
            MailApi mail = new MailApi() {
                public boolean enabled() { return on[0]; }
                public MailResult send(MailRequest q) {
                    if (sent.stream().anyMatch(x -> x.idempotencyKey().equals(q.idempotencyKey()))) return new MailResult(1, "SENT", "dup", "already sent", false);
                    sent.add(q); return new MailResult(sent.size(), "SENT", "m", "", false);
                }
            };
            ScheduledReportSource src = new ScheduledReportSource() {
                public String id() { return "PG_TEST"; }
                public String title() { return "Test report"; }
                public Output render(String company, YearMonth p) { return new Output("t-" + p + ".csv", "text/csv", ("company,period\n" + company + "," + p + "\n").getBytes()); }
            };
            ScheduledReportService svc = new ScheduledReportService(List.of(src), records, config, mail);
            pg.run(rec("fi", "ref." + FiW1.REPORT_SCHEDULE, "S1", "ACTIVE", null, null, 0, "{\"companyCode\":\"1000\",\"report\":\"PG_TEST\",\"recipients\":\"cfo@example.com, ctrl@example.com\",\"dayOfMonth\":5}"));
            LocalDate day = LocalDate.parse("2026-12-06");
            assertTrue(svc.runDue(day).isEmpty(), "switch off");
            config.values.put(FiW1.CFG_REPORT_SCHEDULE, true);
            assertTrue(svc.runDue(day).get(0).contains("mail is switched off"));
            on[0] = true;
            assertTrue(svc.runDue(day).get(0).contains("SENT"));
            svc.runDue(day);
            assertEquals(1, sent.size());
            assertEquals(List.of("cfo@example.com", "ctrl@example.com"), sent.get(0).to());
        });
    }
}
