package com.alphaxine.alphavyne.fi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiMigrationPermissions;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.migration.AssetOpeningImporter;
import com.alphaxine.alphavyne.fi.internal.migration.GlAccountImporter;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.migration.internal.ImportRunner;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.BatchView;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.StageRequest;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryMigrationStore;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** A-810: ASSET_OPENING end to end on in-memory stores: refused while the A-13 table is unsigned, opening journal without a capitalise posting, life and residual from the table, reject reasons, rollback, reconciliation tie. */
class AssetOpeningImporterTest {
    private final AssetEnv a = new AssetEnv();
    private final FiEnv env = a.fi;
    private final MigrationService svc;
    private final ImportRunner ir;
    private final Principal migrator = TestEnv.principal("migrator", Set.of("migration.import.read", "migration.import.stage", "migration.import.commit", "migration.import.rollback", "fi.account.import", FiMigrationPermissions.ASSET_OPENING_IMPORT), Map.of());
    private static final String HEAD = "companyCode,assetNo,assetClass,description,acquisitionDate,postingDate,cost,accumulatedDepreciation,wdv,costAccount,depreciationAccount,clearingAccount,leaseMonths,location\n";

    AssetOpeningImporterTest() {
        svc = new MigrationService(new InMemoryMigrationStore(), List.of(new GlAccountImporter(env.ledger),
                new AssetOpeningImporter(a.assets, env.ledger, env.store, env.posting, env.org, env.masterData, a.records, a.numbering, env.clock)), env.audit, env.clock);
        ir = new ImportRunner(svc);
        a.config.values.put("fi.asset.allow_unsigned_rates", false);
        var gl = svc.stage(new StageRequest("GL_ACCOUNT", "code,name,indAsLine,gaapLine,reconType,companyCode\n329900,Data migration clearing,OTHER_EQUITY,G_APIC,,1000\n", "g.csv", null, null, null), migrator).batch();
        ir.commit(gl.id(), "ALL", 0, migrator);
    }

    private void table(boolean signed) {
        Map<String, Object> f = new LinkedHashMap<>(Map.of("name", "Test class", "defaultMethod", "STRAIGHT_LINE", "defaultLifeMonths", 36L, "residualBp", 500L, "book2BlockRateBp", 4000L, "effectiveFrom", "2026-04-01"));
        if (signed) { f.put("signOffName", "test-fixture"); f.put("signOffMembership", "000000"); f.put("signOffDate", "2026-12-08"); }
        a.refs.create("fi", FiDocTypes.ASSET_CLASS, new ReferenceService.Change("TC", true, f), AssetEnv.FIN);
    }

    private BatchView stage(String csv) { return svc.stage(new StageRequest("ASSET_OPENING", HEAD + csv, "a.csv", null, null, null), migrator).batch(); }

    private static final String ROW = "1000,L-1,TC,Laptop,2025-04-10,2026-04-01,100000.00,30000.00,70000.00,110100,110900,329900,,Kolkata\n";

    private long bal(String acc) { return env.reports.trialBalance("1000", Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(acc)).mapToLong(r -> r.debit() - r.credit()).sum(); }

    @Test void refusedWhileTheTableIsUnsignedAndNothingIsWritten() {
        table(false);
        BatchView b = stage(ROW);
        assertEquals(0, b.valid());
        assertTrue(svc.rows(b.id(), "INVALID", 5, migrator).get(0).errors().get(0).contains("not signed off"));
        assertThrows(PlatformException.Conflict.class, () -> ir.commit(b.id(), "ALL", 0, migrator));
        assertEquals(0, bal("110100"));
        assertTrue(a.records.of("fi").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(FiDocTypes.ASSET).limit(5)).isEmpty());
    }

    @Test void postsOneOpeningJournalLoadsTheRegisterWithoutCapitaliseAndTakesLifeAndResidualFromTheTable() {
        table(true);
        BatchView b = stage(ROW + "1000,L-2,TC,Laptop 2,2025-04-10,2026-04-01,100000.00,30000.00,69999.00,110100,110900,329900,,\n" + "1000,L-3,NOPE,Bad class,2025-04-10,2026-04-01,1.00,0.00,1.00,110100,110900,329900,,\n");
        assertEquals(1, b.valid());
        assertEquals(2, b.invalid());
        var rej = svc.rows(b.id(), "INVALID", 5, migrator);
        assertTrue(rej.stream().anyMatch(r -> r.errors().stream().anyMatch(e -> e.contains("not cost"))), "WDV must equal cost minus accumulated depreciation");
        assertTrue(rej.stream().anyMatch(r -> r.errors().stream().anyMatch(e -> e.contains("NOPE"))));
        BatchView ok = stage(ROW);
        assertEquals("COMMITTED", ir.commit(ok.id(), "ALL", 0, migrator).status());
        assertEquals(10_000_000L, bal("110100"), "cost posted once (no capitalise posting on top)");
        assertEquals(-3_000_000L, bal("110900"));
        assertEquals(-7_000_000L, bal("329900"));
        assertTrue(env.store.entries("1000").stream().anyMatch(e -> e.number().startsWith("MG")), "journal type MIGRATION");
        Doc asset = a.assets.register("1000", "ACTIVE").rows().isEmpty() ? null : a.records.of("fi").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(FiDocTypes.ASSET).limit(5)).get(0);
        assertEquals("ACTIVE", asset.status());
        assertEquals(36L, Data.lng(asset.data(), "lifeMonths"), "life from the table, not from the file");
        assertEquals(500_000L, Data.lng(asset.data(), "residualValue"), "5% residual of the table");
        assertEquals("2026-03", asset.data().get("depreciatedTo"));
        assertEquals(12L, Data.lng(asset.data(), "monthsDepreciated"));
        // a second load of the same file is idempotent
        assertEquals(1, stage(ROW).duplicate());
        // reconciliation of the register against the ledger asset accounts ties
        MigrationReconService recon = new MigrationReconService(new InMemoryMigrationReconStore(), env.store, env.subStore, a.assets, env.masterData, env.audit, env.clock);
        Principal runner = TestEnv.principal("ruth", Set.of(FiMigrationPermissions.RECON_READ, FiMigrationPermissions.RECON_RUN), Map.of());
        var v = recon.run(new MigrationReconService.RunRequest("1000", "2026-04-01", "legacyAccount,account,name,debit,credit\n1,110100,Cost,100000.00,\n2,110900,Acc dep,,30000.00\n3,329900,Clearing,,70000.00\n",
                null, "assetNo,assetClass,description,acquisitionDate,cost,accumulatedDepreciation,wdv,costAccount,depreciationAccount\nL-1,TC,Laptop,2025-04-10,100000.00,30000.00,70000.00,110100,110900\n"), runner);
        @SuppressWarnings("unchecked") Map<String, Object> assets = (Map<String, Object>) v.report().get("assets");
        assertEquals(0, ((Number) assets.get("differences")).intValue(), assets.toString());
        @SuppressWarnings("unchecked") Map<String, Object> reg = (Map<String, Object>) assets.get("register");
        assertEquals(Boolean.TRUE, reg.get("matchesLegacy"));
        // the depreciation run continues from the cut-over and book 2 stays out of the ledger
        Doc run = a.run("2026-04", "2026-04-30");
        assertEquals((10_000_000L - 500_000L - 3_000_000L) / 24, run.amount());
    }

    @Test void rollbackReversesTheJournalAndRetiresTheLoadedAssets() {
        table(true);
        BatchView ok = stage(ROW);
        ir.commit(ok.id(), "ALL", 0, migrator);
        assertEquals("ROLLED_BACK", svc.rollback(ok.id(), migrator).status());
        assertEquals(0, bal("110100"));
        assertEquals("DISPOSED", a.records.of("fi").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(FiDocTypes.ASSET).limit(5)).get(0).status());
    }
}
