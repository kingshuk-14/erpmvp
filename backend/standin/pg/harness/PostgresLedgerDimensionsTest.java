package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.AssetEnv;
import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiLedgerDims;
import com.alphaxine.alphavyne.fi.api.LedgerDimensionProvider;
import com.alphaxine.alphavyne.fi.api.LineDimensions;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.Hashing;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.JournalLine;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.fi.internal.service.FxConverter;
import com.alphaxine.alphavyne.fi.internal.service.GoLiveGate;
import com.alphaxine.alphavyne.fi.internal.service.LedgerDimensionReportService;
import com.alphaxine.alphavyne.fi.internal.service.LedgerDimensionService;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.store.JdbcLedgerStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcSubledgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkService;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingService;
import com.alphaxine.alphavyne.platform.records.internal.JdbcRecordStores;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Wave A2 ledger dimensions (A-1300, fi V21) on a REAL PostgreSQL through the real Jdbc stores: the new nullable columns, the hash version 3 check, the guard trigger, the shape constraint of a dimension,
 * the identical ledger with the switch off (every column NULL, every entry version 2), derivation and read-back with the switch on, the reversal, the chain verification of a mixed v2/v3 ledger, and the reports.
 */
class PostgresLedgerDimensionsTest {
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

    void refusedBy(String why, String contains, String sql) {
        try { pg.run(sql); } catch (RuntimeException e) {
            if (String.valueOf(e.getMessage()).contains(contains)) return;
            throw new AssertionError("Refused for the wrong reason (" + why + "): " + e.getMessage());
        }
        throw new AssertionError("PostgreSQL accepted: " + why);
    }

    /** One master the test provider knows for every kind; anything else does not exist. */
    static final class Masters implements LedgerDimensionProvider {
        @Override public Set<LineDimensions.Kind> kinds() { return Set.of(LineDimensions.Kind.values()); }
        @Override public Check check(String company, LineDimensions.Kind k, String code, LocalDate date) {
            return Set.of("CC1", "CC2", "PC1", "SEG1", "PJ1", "PJ1/1.1").contains(code) ? Check.OK : Check.missing(k.label() + " " + code + " does not exist.");
        }
        @Override public Optional<String> derive(String company, LineDimensions.Kind from, String code, LineDimensions.Kind to, LocalDate date) {
            if (from == LineDimensions.Kind.COST_CENTRE && to == LineDimensions.Kind.PROFIT_CENTRE) return Optional.of("PC1");
            if (from == LineDimensions.Kind.PROFIT_CENTRE && to == LineDimensions.Kind.SEGMENT) return Optional.of("SEG1");
            return Optional.empty();
        }
    }

    @Test void ledgerDimensionsWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " ledger dimension checks against real PostgreSQL");
    }

    static Draft draft(String date, Draft.DraftLine... lines) {
        return new Draft("1000", LocalDate.parse(date), EntryType.STANDARD, EntryScope.ALL, "Dimension test " + date, "REF-" + date, List.of(lines), null);
    }

    static Draft.DraftLine dr(String a, long v, LineDimensions d) { return new Draft.DraftLine(a, v, null, "t", null, null, null, d); }

    static Draft.DraftLine cr(String a, long v, LineDimensions d) { return new Draft.DraftLine(a, null, v, "t", null, null, null, d); }

    void scenario() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate();
        Clock clock = Clock.fixed(Instant.parse("2026-11-19T09:30:00Z"), ZoneOffset.UTC);
        RecordingAudit audit = new RecordingAudit();
        var mdStore = (com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.masterdata.internal.JdbcMasterDataStore", jdbc);
        var numStore = (com.alphaxine.alphavyne.platform.numbering.internal.NumberRangeStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.numbering.internal.JdbcNumberRangeStore", jdbc);
        NumberingService numbering = new NumberingService(numStore, audit);
        MasterDataService md = new MasterDataService(mdStore, numbering, audit, clock);
        JdbcRecordStores records = new JdbcRecordStores(jdbc);
        JdbcLedgerStore store = new JdbcLedgerStore(jdbc);
        JdbcSubledgerStore subStore = new JdbcSubledgerStore(jdbc);
        AssetEnv.FakeConfig config = new AssetEnv.FakeConfig();
        FiEnv.FakeOrg org = new FiEnv.FakeOrg();
        FiEnv.SwitchPolicy policy = new FiEnv.SwitchPolicy();
        LedgerService ledger = new LedgerService(store, subStore, new FxConverter(md, md), md, clock, GoLiveGate.OPEN, policy);
        CompanyService companies = new CompanyService(store, ledger, org, md);
        tx(() -> ledger.bootstrapIfEmpty());
        org.companies.put("1000", "INR");
        tx(() -> companies.enable(new CompanyService.EnableRequest("1000", null, null, 2026, null, null), "test"));
        policy.delegate = new LedgerDimensionService(config, records, List.of(new Masters()));

        step("V21 columns are nullable, the partial indexes exist and hash version 3 is allowed but 4 is not", () -> {
            for (String c : new String[] {"cost_centre", "profit_centre", "segment", "project_code", "wbs_code"})
                assertEquals("YES", pg.one("SELECT is_nullable FROM information_schema.columns WHERE table_schema = 'fi' AND table_name = 'journal_line' AND column_name = '" + c + "'"), c);
            assertEquals("5", pg.one("SELECT count(*) FROM pg_indexes WHERE schemaname = 'fi' AND tablename = 'journal_line' AND indexname IN ('journal_line_cost_centre_idx', 'journal_line_profit_centre_idx', 'journal_line_segment_idx', 'journal_line_project_idx', 'journal_line_wbs_idx') AND indexdef LIKE '%WHERE%'"));
            String def = pg.one("SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'journal_entry_hash_version_check'");
            assertTrue(def.contains("1, 2, 3"), def);
        });

        step("switch off: dimensions sent by a caller are dropped, every dimension column is NULL, every entry is version 2 and the chain verifies", () -> {
            LineDimensions d = LineDimensions.of("CC1", "PC1", "SEG1", "PJ1", "PJ1/1.1");
            tx(() -> ledger.postFromModule(draft("2026-11-10", dr("550100", 10_000L, d), cr("160200", 10_000L, d)), "test"));
            assertEquals("0", pg.one("SELECT count(*) FROM fi.journal_line WHERE cost_centre IS NOT NULL OR profit_centre IS NOT NULL OR segment IS NOT NULL OR project_code IS NOT NULL OR wbs_code IS NOT NULL"));
            assertEquals("2", pg.one("SELECT hash_version FROM fi.journal_entry ORDER BY seq LIMIT 1"));
            assertTrue(ledger.verifyChain("1000").ok());
        });

        step("switch on: dimensions are derived, stored, read back unchanged, and the entry is version 3 in a chain with a version 2 entry", () -> {
            config.values.put(FiLedgerDims.CFG_ENABLED, true);
            JournalEntry x = tx(() -> ledger.postFromModule(draft("2026-11-11", dr("550100", 4_000L, LineDimensions.of("CC1", null, null, null, null)), cr("160200", 4_000L, null)), "test"));
            assertEquals(3, x.hashVersion());
            assertEquals("CC1|PC1|SEG1", pg.one("SELECT cost_centre || '|' || profit_centre || '|' || segment FROM fi.journal_line WHERE entry_number = '" + x.number() + "' AND line_no = 1"));
            assertEquals(null, pg.one("SELECT cost_centre FROM fi.journal_line WHERE entry_number = '" + x.number() + "' AND line_no = 2"));
            JournalEntry back = store.findEntry("1000", x.number()).orElseThrow();
            assertEquals(x.lines().stream().map(JournalLine::dims).toList(), back.lines().stream().map(JournalLine::dims).toList());
            assertEquals(x.hash(), back.hash());
            assertEquals(back.hash(), Hashing.hashOf(back));
            tx(() -> ledger.postFromModule(draft("2026-11-12", dr("550100", 100L, null), cr("160200", 100L, null)), "test"));   // switch on, nothing derivable (no cost centre, no default): stays version 2
            assertEquals("2,3,2", String.join(",", pg.rows("SELECT hash_version FROM fi.journal_entry ORDER BY seq").stream().map(r -> r[0]).toList()));
            assertTrue(ledger.verifyChain("1000").ok());
        });

        step("an unknown master is refused before anything is written; a missing required dimension too", () -> {
            long before = Long.parseLong(pg.one("SELECT count(*) FROM fi.journal_entry"));
            assertThrows(RuntimeException.class, () -> tx(() -> ledger.postFromModule(draft("2026-11-13", dr("550100", 5L, LineDimensions.of("CC-NOPE", null, null, null, null)), cr("160200", 5L, null)), "test")));
            pg.run("INSERT INTO fi.record (kind, number, status, data, created_by, created_at, updated_by, updated_at) VALUES ('ref.LEDGER_DIM_RULE', '550100', 'ACTIVE', '{\"costCentre\":\"REQUIRED\"}'::jsonb, 't', now(), 't', now())");
            assertThrows(RuntimeException.class, () -> tx(() -> ledger.postFromModule(draft("2026-11-13", dr("550100", 5L, null), cr("160200", 5L, null)), "test")));
            assertEquals(before, Long.parseLong(pg.one("SELECT count(*) FROM fi.journal_entry")));
            pg.run("DELETE FROM fi.record WHERE kind = 'ref.LEDGER_DIM_RULE'");
        });

        step("the guard trigger refuses a dimension on an entry that is not hashed with version 3, and the shape check refuses a blank one", () -> {
            JournalEntry v2 = store.entries("1000").get(2);
            assertEquals(2, v2.hashVersion());
            refusedBy("a dimension under a version 2 entry", "not hashed with hash version 3", "INSERT INTO fi.journal_line (company_code, entry_number, line_no, account_code, debit, credit, memo, txn_currency, txn_debit, txn_credit, rate, group_debit, group_credit, cost_centre) "
                    + "VALUES ('1000', '" + v2.number() + "', 9, '550100', 1, 0, 'x', 'INR', 1, 0, 1, 1, 0, 'CC1')");
            JournalEntry v3 = store.entries("1000").get(1);
            refusedBy("a blank dimension", "journal_line_dimensions_shape", "INSERT INTO fi.journal_line (company_code, entry_number, line_no, account_code, debit, credit, memo, txn_currency, txn_debit, txn_credit, rate, group_debit, group_credit, segment) "
                    + "VALUES ('1000', '" + v3.number() + "', 9, '550100', 1, 0, 'x', 'INR', 1, 0, 1, 1, 0, ' ')");
            refusedBy("a dimension longer than 40 characters", "journal_line_dimensions_shape", "INSERT INTO fi.journal_line (company_code, entry_number, line_no, account_code, debit, credit, memo, txn_currency, txn_debit, txn_credit, rate, group_debit, group_credit, wbs_code) "
                    + "VALUES ('1000', '" + v3.number() + "', 9, '550100', 1, 0, 'x', 'INR', 1, 0, 1, 1, 0, '" + "W".repeat(41) + "')");
        });

        step("posted rows stay immutable: a dimension cannot be changed or removed afterwards", () -> {
            refusedBy("update of a dimension", "immutable", "UPDATE fi.journal_line SET cost_centre = 'CC2' WHERE cost_centre = 'CC1'");
            refusedBy("removing a dimension", "immutable", "UPDATE fi.journal_line SET cost_centre = NULL WHERE cost_centre = 'CC1'");
            refusedBy("delete", "immutable", "DELETE FROM fi.journal_line WHERE cost_centre = 'CC1'");
        });

        step("the reversal repeats the dimensions after the switch is turned off, nets to zero per dimension, and the chain still verifies", () -> {
            JournalEntry x = store.entries("1000").get(1);
            config.values.put(FiLedgerDims.CFG_ENABLED, false);
            JournalEntry r = tx(() -> ledger.reverse("1000", x.number(), LocalDate.parse("2026-11-14"), "mistake", "test"));
            assertEquals(3, r.hashVersion());
            assertEquals("CC1", pg.one("SELECT cost_centre FROM fi.journal_line WHERE entry_number = '" + r.number() + "' AND line_no = 1"));
            assertEquals("0", pg.one("SELECT sum(debit - credit) FROM fi.journal_line WHERE cost_centre = 'CC1'"));
            assertTrue(ledger.verifyChain("1000").ok());
            config.values.put(FiLedgerDims.CFG_ENABLED, true);
        });

        step("reports by dimension aggregate in SQL and tie to the ledger", () -> {
            tx(() -> ledger.postFromModule(draft("2026-11-15", dr("160200", 9_000L, null), cr("410200", 9_000L, LineDimensions.of("CC2", null, null, "PJ1", "PJ1/1.1"))), "test"));
            var rep = new LedgerDimensionReportService(store, config);
            LocalDate from = LocalDate.parse("2026-11-01"), to = LocalDate.parse("2026-11-30");
            var pl = rep.profitAndLoss("1000", Ledger.IND_AS, from, to, "project");
            assertTrue(pl.tiesToLedger());
            assertEquals(9_000L, pl.rows().stream().filter(r -> r.value().equals("PJ1")).findFirst().orElseThrow().income());
            var byPc = rep.profitAndLoss("1000", Ledger.IND_AS, from, to, "profitCentre");
            assertTrue(byPc.tiesToLedger());
            assertEquals(List.of("(none)", "PC1"), byPc.rows().stream().map(LedgerDimensionReportService.PlRow::value).sorted().toList());
            var tb = rep.trialBalance("1000", Ledger.IND_AS, null, null, "costCentre", null);
            assertTrue(tb.tiesToLedger());
            assertTrue(tb.balanced());
            // by-dimension totals equal the ordinary balances account by account
            assertEquals(pg.one("SELECT sum(debit) FROM fi.journal_line"), String.valueOf(store.dimensionBalances("1000", Ledger.IND_AS, null, null, true).stream().mapToLong(b -> b.debit()).sum()));
            var byCc = rep.expenseMovementByCostCentre("1000", from, to);
            assertEquals(Long.valueOf(0L), byCc.getOrDefault("CC1", java.util.Map.of()).getOrDefault("550100", 0L), "the reversal netted the cost centre");
            assertFalse(byCc.containsKey("CC1") && !byCc.get("CC1").isEmpty());
        });

        step("the LEDGER_DIM_RULE record is checked by the database: account code, control values, defaults", () -> {
            String base = "INSERT INTO fi.record (kind, number, status, data, created_by, created_at, updated_by, updated_at) VALUES ('ref.LEDGER_DIM_RULE', '%s', 'ACTIVE', '%s'::jsonb, 't', now(), 't', now())";
            pg.run(String.format(base, "550100", "{\"costCentre\":\"REQUIRED\",\"profitCentre\":\"FORBIDDEN\",\"defaultSegment\":\"SEG1\"}"));
            refusedBy("a code that is no account", "ledgerdimrule_shape", String.format(base, "ABC", "{}"));
            refusedBy("an unknown control", "ledgerdimrule_shape", String.format(base, "410200", "{\"costCentre\":\"MAYBE\"}"));
            refusedBy("a blank default", "ledgerdimrule_shape", String.format(base, "410200", "{\"defaultSegment\":\" \"}"));
            pg.run("DELETE FROM fi.record WHERE kind = 'ref.LEDGER_DIM_RULE'");
        });
    }
}
