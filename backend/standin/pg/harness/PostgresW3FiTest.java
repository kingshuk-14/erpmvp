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

/** Gap wave 3 Finance on a REAL PostgreSQL: the asset and lease posting events of migration V36, the non-leading ledger (hash chain, idempotence, V37 immutability trigger and source index) through the real JSON record store. */
class PostgresW3FiTest {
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

    @Test void gapWave3WorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " gap wave 3 FI checks against real PostgreSQL");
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

        step("migration V36: the nine asset and lease events and their template lines exist and carry no account mapping", () -> {
            assertEquals("9", pg.one("SELECT count(*) FROM fi.posting_event WHERE code IN ('ASSET_AUC_CAPEX','ASSET_AUC_SETTLEMENT','ASSET_SCRAP','ASSET_IMPAIRMENT','ASSET_IMPAIRMENT_REVERSAL','ASSET_REVALUATION_NET','LEASE_COMMENCEMENT','LEASE_PAYMENT','LEASE_REMEASUREMENT')"));
            assertTrue(Integer.parseInt(pg.one("SELECT count(*) FROM fi.posting_event_line WHERE event_code LIKE 'LEASE_%'")) >= 6);
            assertEquals("0", pg.one("SELECT count(*) FROM fi.determination_rule WHERE event_code IN ('LEASE_COMMENCEMENT','LEASE_PAYMENT','LEASE_REMEASUREMENT','ASSET_SCRAP')"));
        });

        com.alphaxine.alphavyne.fi.api.PostingApi posting = (com.alphaxine.alphavyne.fi.api.PostingApi) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {com.alphaxine.alphavyne.fi.api.PostingApi.class},
                (p, m, a) -> new com.alphaxine.alphavyne.fi.api.PostingPreview(true, List.of(), List.of(
                        new com.alphaxine.alphavyne.fi.api.PostingPreview.Line("D", "DEPRECIATION_EXPENSE", "AMOUNT", "540100", "Depreciation", 50_000L, "INR", null, null, null),
                        new com.alphaxine.alphavyne.fi.api.PostingPreview.Line("C", "ACCUMULATED_DEPRECIATION", "AMOUNT", "110900", "Accumulated", 50_000L, "INR", null, null, null))));
        com.alphaxine.alphavyne.fi.internal.service.NonLeadingLedgerService nl = new com.alphaxine.alphavyne.fi.internal.service.NonLeadingLedgerService(records, posting, config, store, clock);
        config.values.put(com.alphaxine.alphavyne.fi.api.FiW3Ledgers.CFG_NONLEADING, true);
        pg.run(rec("fi", "ref." + com.alphaxine.alphavyne.fi.api.FiW3Ledgers.LEDGER, "L1", "ACTIVE", null, null, 0, "{\"name\":\"Group\",\"ledgerType\":\"NON_LEADING\"}"));
        com.alphaxine.alphavyne.fi.api.PostingRequest req = new com.alphaxine.alphavyne.fi.api.PostingRequest("DEPRECIATION_RUN", "1000", LocalDate.parse("2026-12-10"), "INR", "fi", "T", "S1", null, "x", null, Map.of(), List.of(), List.of(), "t");

        step("FI-039: a non-leading posting writes an immutable chained entry once and leaves the leading journal alone", () -> {
            String before = pg.one("SELECT count(*) FROM fi.journal_entry");
            var r1 = tx(() -> nl.post("L1", req));
            var r2 = tx(() -> nl.post("L1", req));
            assertEquals(r1.documentNumber(), r2.documentNumber(), "idempotent on the source");
            assertEquals("1", pg.one("SELECT count(*) FROM fi.record WHERE kind = 'NLE'"));
            assertEquals(before, pg.one("SELECT count(*) FROM fi.journal_entry"));
            assertEquals(50_000L, r1.totalDebit());
            assertEquals(true, nl.verify("1000", "L1").get("ok"));
        });

        step("V37: an NLE row cannot be updated or deleted, and a second row for the same source is refused", () -> {
            boolean updated = false, deleted = false, dup = false;
            try { pg.run("UPDATE fi.record SET amount = 1 WHERE kind = 'NLE'"); updated = true; } catch (RuntimeException e) { /* refused */ }
            try { pg.run("DELETE FROM fi.record WHERE kind = 'NLE'"); deleted = true; } catch (RuntimeException e) { /* refused */ }
            try { pg.run(rec("fi", "NLE", "NL-DUP", "POSTED", "1000", "2026-12-10", 1, "{\"ledger\":\"L1\",\"sourceKey\":\"L1|T|S1|DEPRECIATION_RUN\"}")); dup = true; } catch (RuntimeException e) { /* refused */ }
            assertTrue(!updated && !deleted && !dup, "updated=" + updated + " deleted=" + deleted + " dup=" + dup);
        });

        step("FI-039: the trial balance of the non-leading ledger balances on real data", () -> assertEquals(true, nl.trialBalance("1000", "L1", null).get("balanced")));
    }
}
