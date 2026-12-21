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

/** Gap wave 2 Finance on a REAL PostgreSQL: the payment-difference posting events of migration V35, bank statement lines posted by rules through the real ledger, and a saved report over the real ledger balances. */
class PostgresW2FinCoTest {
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

    @Test void gapWave2WorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " gap wave 2 FI/CO/PS checks against real PostgreSQL");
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

        step("FI-081 migration V35: the two payment-difference events and their template lines exist", () -> {
            assertEquals("2", pg.one("SELECT count(*) FROM fi.posting_event WHERE code IN ('PAYMENT_DIFFERENCE_WRITEOFF','BANK_CHARGE_DEDUCTION')"));
            assertEquals("4", pg.one("SELECT count(*) FROM fi.posting_event_line WHERE event_code IN ('PAYMENT_DIFFERENCE_WRITEOFF','BANK_CHARGE_DEDUCTION')"));
        });

        step("FI-094: open statement lines that a rule names are posted as journals on the bank account, once; the lines are marked matched to the journal", () -> {
            FiBankW2Service w2 = new FiBankW2Service(store, ledger, records, config);
            pg.run(rec("fi", "ref." + FiW2.BANK_POSTING_RULE, "R1", "ACTIVE", null, null, 0, "{\"phrase\":\"bank charges\",\"direction\":\"OUT\",\"counterAccount\":\"550100\"}"));
            pg.run(rec("fi", FiDocTypes.BANKSTMT, "BS-W2", "IMPORTED", "1000", "2026-12-10", 0,
                    "{\"bankAccount\":\"160200\",\"currency\":\"INR\",\"openingBalance\":100000,\"closingBalance\":88200,\"stmtLines\":[{\"n\":1,\"date\":\"2026-12-09\",\"reference\":\"CHG-1\",\"description\":\"Bank charges\",\"amount\":-11800,\"status\":\"OPEN\"}]}"));
            Doc stmt = records.of("fi").find(FiDocTypes.BANKSTMT, "BS-W2").orElseThrow();
            boolean refused = false;
            try { w2.postByRules(stmt, admin); } catch (RuntimeException e) { refused = true; }
            assertTrue(refused, "switched off");
            config.values.put(FiW2.CFG_POSTING_RULES, true);
            Doc posted = tx(() -> w2.postByRules(stmt, admin));
            Map<String, Object> line = ((List<Map<String, Object>>) posted.data().get("stmtLines")).get(0);
            assertEquals("MATCHED", line.get("status"));
            var bal = store.balances("1000", com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null).get("550100");
            assertEquals(11_800L, bal.debit() - bal.credit());
        });

        step("FI-135: a saved report totals the real ledger by account", () -> {
            FiW2Service svc = new FiW2Service(store, records, config, ledger);
            pg.run(rec("fi", "ref." + FiW2.REPORT_DEF, "EXP", "ACTIVE", null, null, 0, "{\"name\":\"Expenses\",\"accounts\":\"550000-559999\",\"groupBy\":\"ACCOUNT\",\"measure\":\"NET_DEBIT\"}"));
            Map<String, Object> r = svc.run("1000", "EXP", null, null);
            assertEquals(11_800L, ((Number) r.get("total")).longValue());
        });

        step("FI-045: old GR/IR balances are cleared once through the real ledger and the cleared lines are recorded", () -> {
            com.alphaxine.alphavyne.fi.api.GrIrBalanceProvider mm = (c, d) -> List.of(new com.alphaxine.alphavyne.fi.api.GrIrBalanceProvider.Item("PO-1", 1, "V1", "INR", 40_000L, LocalDate.parse("2026-06-01"), 200));
            com.alphaxine.alphavyne.fi.internal.service.FiGrIrService svc = new com.alphaxine.alphavyne.fi.internal.service.FiGrIrService(List.of(mm), records, config, org, ledger);
            config.values.put(FiW2.CFG_GRIR_MIN_AGE, 90L);
            config.values.put(FiW2.CFG_GRIR_ENABLED, true);
            config.values.put(FiW2.CFG_GRIR_ACCOUNT, "230600");
            config.values.put(FiW2.CFG_GRIR_OFFSET, "510500");
            LocalDate asOf = LocalDate.parse("2026-12-10");
            String j = tx(() -> svc.post("1000", asOf, "u"));
            assertTrue(j != null);
            assertEquals("1", pg.one("SELECT count(*) FROM fi.record WHERE kind = 'ref." + FiW2.GRIR_CLEARING + "' AND status = 'ACTIVE' AND data->>'po' = 'PO-1'"));
            boolean refused = false;
            try { svc.post("1000", asOf, "u"); } catch (RuntimeException e) { refused = true; }
            assertTrue(refused, "not twice");
        });
    }
}
