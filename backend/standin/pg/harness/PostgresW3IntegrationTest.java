package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.app.FiAssetCapitalisation;
import com.alphaxine.alphavyne.co.api.AssetCapitalisation;
import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiW3Assets;
import com.alphaxine.alphavyne.fi.internal.domain.NewAccount;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.fi.internal.service.FiAucService;
import com.alphaxine.alphavyne.fi.internal.service.FxConverter;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.service.PostingService;
import com.alphaxine.alphavyne.fi.internal.store.JdbcDeterminationStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcLedgerStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcSubledgerStore;
import com.alphaxine.alphavyne.p2p.P2pEnv;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkService;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingService;
import com.alphaxine.alphavyne.platform.records.internal.JdbcRecordStores;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Gap wave W3 integration on a REAL PostgreSQL: the capitalisation adapter of the application package (app.FiAssetCapitalisation) over the real Finance asset under construction service, the real posting engine and the real JSON
 * record store. Proves the fi V39 events (Controlling and Project settlement) are seeded without account mapping, the cost line is booked once per source, the ledger balance follows, and the reversal restores it.
 */
class PostgresW3IntegrationTest {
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

    @Test void gapWave3IntegrationWorksAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " gap wave 3 integration checks against real PostgreSQL");
    }

    static String rec(String kind, String number, String status, String data) {
        return "INSERT INTO fi.record (kind, number, company_code, status, doc_date, currency, amount, data, created_by, created_at, updated_by, updated_at) VALUES ('" + kind + "', '" + number + "', '1000', '" + status
                + "', '2026-12-01', 'INR', 0, '" + data + "'::jsonb, 't', now(), 't', now())";
    }

    void scenario() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate();
        Clock clock = Clock.fixed(Instant.parse("2026-12-10T09:30:00Z"), ZoneOffset.UTC);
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
        tx(() -> ledger.bootstrapIfEmpty());
        tx(() -> det.seedDefaultsIfEmpty("system"));
        org.companies.put("1000", "INR");
        tx(() -> companies.enable(new CompanyService.EnableRequest("1000", null, null, 2026, null, null), "test"));
        P2pEnv.FakeConfig config = new P2pEnv.FakeConfig();
        tx(() -> ledger.addAccount(new NewAccount("110500", "Capital work in progress", "PPE", "G_PPE"), "1000", "t"));

        step("migration V39: the six Controlling and Project settlement events exist with twelve template lines and no account mapping", () -> {
            assertEquals("6", pg.one("SELECT count(*) FROM fi.posting_event WHERE code IN ('PS_SETTLEMENT_GL','CO_SETTLEMENT_GL','IC_RECHARGE_PROVIDER','IC_RECHARGE_RECEIVER','CO_WIP_BUILD','CO_WIP_RELEASE')"));
            assertEquals("12", pg.one("SELECT count(*) FROM fi.posting_event_line WHERE event_code IN ('PS_SETTLEMENT_GL','CO_SETTLEMENT_GL','IC_RECHARGE_PROVIDER','IC_RECHARGE_RECEIVER','CO_WIP_BUILD','CO_WIP_RELEASE')"));
            assertEquals("0", pg.one("SELECT count(*) FROM fi.determination_rule WHERE event_code IN ('PS_SETTLEMENT_GL','CO_SETTLEMENT_GL','IC_RECHARGE_PROVIDER','IC_RECHARGE_RECEIVER','CO_WIP_BUILD','CO_WIP_RELEASE')"));
        });

        FiAucService auc = new FiAucService(records, posting, config, org, numbering, links, clock);
        FiAssetCapitalisation cap = new FiAssetCapitalisation(auc, records, config);
        tx(() -> det.createRule(new DeterminationService.RuleRequest("ASSET_AUC_CAPEX", "AUC_COST", "*", "*", "*", "*", "*", "110500", "test"), "test"));
        tx(() -> det.createRule(new DeterminationService.RuleRequest("ASSET_AUC_CAPEX", "ASSET_CLEARING", "*", "*", "*", "*", "*", "230800", "test"), "test"));
        pg.run(rec(FiW3Assets.AUC, "AUC-1", "OPEN", "{\"description\":\"Plant extension\",\"currency\":\"INR\",\"totalCost\":0,\"settledTotal\":0,\"lineItems\":[]}"));
        var req = new AssetCapitalisation.Request("1000", "AUC-1", 40_000L, "INR", LocalDate.parse("2026-12-10"), "ps", "PSSETTLEMENT", "PSS-1-1", "Settlement", null, "u");

        step("the adapter refuses while the Finance switches are off and posts nothing", () -> {
            String before = pg.one("SELECT count(*) FROM fi.journal_entry");
            assertTrue(!cap.availableFor("1000"));
            assertThrows(PlatformException.Conflict.class, () -> tx(() -> cap.capitalise(req)));
            assertEquals(before, pg.one("SELECT count(*) FROM fi.journal_entry"));
        });

        config.values.put(FiW3Assets.CFG_AUC, true);
        config.values.put(FiW3Assets.CFG_AUC_CAPEX_SETTLEMENT, true);
        step("CO-027 and PS-034: the cost line is booked once per source and the AuC and the ledger follow", () -> {
            var r1 = tx(() -> cap.capitalise(req));
            var r2 = tx(() -> cap.capitalise(req));
            assertEquals(r1.documentNumber(), r2.documentNumber(), "idempotent per source");
            assertEquals("AUC-1", r1.assetNumber());
            assertEquals(40_000L, Data.lng(records.of("fi").find(FiW3Assets.AUC, "AUC-1").orElseThrow().data(), "totalCost"));
            assertEquals("40000", pg.one("SELECT coalesce(sum(debit - credit), 0) FROM fi.journal_line WHERE account_code = '110500'"));
        });

        step("the reversal restores the ledger and the AuC total, a second reversal is a no-op", () -> {
            tx(() -> cap.reverse("1000", "ps", "PSSETTLEMENT", "PSS-1-1", LocalDate.parse("2026-12-11"), "wrong project", "u"));
            assertEquals(0L, Data.lng(records.of("fi").find(FiW3Assets.AUC, "AUC-1").orElseThrow().data(), "totalCost"));
            assertEquals("0", pg.one("SELECT coalesce(sum(debit - credit), 0) FROM fi.journal_line WHERE account_code = '110500'"));
            tx(() -> cap.reverse("1000", "ps", "PSSETTLEMENT", "PSS-1-1", LocalDate.parse("2026-12-11"), "again", "u"));
            assertEquals(0L, Data.lng(records.of("fi").find(FiW3Assets.AUC, "AUC-1").orElseThrow().data(), "totalCost"));
        });
    }
}
