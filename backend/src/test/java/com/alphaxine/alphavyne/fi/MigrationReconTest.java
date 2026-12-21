package com.alphaxine.alphavyne.fi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiMigrationPermissions;
import com.alphaxine.alphavyne.fi.internal.migration.GlAccountImporter;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconService;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconService.RunRequest;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconService.RunView;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconService.SignRequest;
import com.alphaxine.alphavyne.fi.internal.migration.OpenItemImporter;
import com.alphaxine.alphavyne.fi.internal.migration.OpeningBalanceImporter;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.migration.internal.ImportRunner;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.StageRequest;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryMigrationStore;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** WP-15 reconciliation: legacy trial balance vs ledger per account, AR/AP control totals vs sub-ledger, asset register vs ledger, rejects with reasons, controller sign-off. Stand-in harness only. */
class MigrationReconTest {
    private final AssetEnv a = new AssetEnv();
    private final FiEnv env = a.fi;
    private final InMemoryMigrationReconStore store = new InMemoryMigrationReconStore();
    private final MigrationReconService recon = new MigrationReconService(store, env.store, env.subStore, a.assets, env.masterData, env.audit, env.clock);
    private final Principal runner = TestEnv.principal("ruth.runner", Set.of(FiMigrationPermissions.RECON_READ, FiMigrationPermissions.RECON_RUN), Map.of());
    private final Principal controller = TestEnv.principal("carl.controller", Set.of(FiMigrationPermissions.RECON_READ, FiMigrationPermissions.RECON_SIGNOFF), Map.of());
    private final Principal controller2 = TestEnv.principal("cora.controller", Set.of(FiMigrationPermissions.RECON_READ, FiMigrationPermissions.RECON_SIGNOFF), Map.of());
    private final Principal migrator = TestEnv.principal("migrator", Set.of("migration.import.read", "migration.import.stage", "migration.import.commit", "migration.import.rollback",
            "fi.account.import", "fi.opening_balance.import", "fi.open_item.import"), Map.of());

    private static final String TB = "legacyAccount,account,name,debit,credit\n"
            + "1,160200,Bank,5000.50,\n"
            + "2,150100,Receivables,1000.00,\n"
            + "3,329900,Migration clearing,,6000.50\n";
    private static final String TB_ONLY = "legacyAccount,account,name,debit,credit\n1,160200,Bank,5000.50,\n3,329900,Clearing,,5000.50\n";

    private void load(boolean withOpenItem) {
        MigrationService svc = new MigrationService(new InMemoryMigrationStore(), List.of(new GlAccountImporter(env.ledger), new OpeningBalanceImporter(env.ledger, env.store, env.posting, env.org, env.masterData),
                new OpenItemImporter(env.ledger, env.store, env.posting, env.org, env.masterData)), env.audit, env.clock);
        ImportRunner ir = new ImportRunner(svc);
        var gl = svc.stage(new StageRequest("GL_ACCOUNT", "code,name,indAsLine,gaapLine,reconType,companyCode\n329900,Data migration clearing,OTHER_EQUITY,G_APIC,,1000\n", "g.csv", null, null, null), migrator).batch();
        ir.commit(gl.id(), "ALL", 0, migrator);
        var ob = svc.stage(new StageRequest("OPENING_BALANCE", "companyCode,postingDate,account,debit,credit,memo\n1000,2026-04-01,160200,5000.50,,Bank\n1000,2026-04-01,329900,,5000.50,Clearing\n", "o.csv", null, null, null), migrator).batch();
        assertEquals("COMMITTED", ir.commit(ob.id(), "ALL", 0, migrator).status());
        if (withOpenItem) {
            String partner = env.partner("CUSTOMER");
            var oi = svc.stage(new StageRequest("OPEN_ITEM", "companyCode,kind,partner,documentNo,postingDate,amount,reconAccount,offsetAccount\n1000,AR," + partner + ",INV-1,2026-04-02,1000.00,150100,329900\n", "i.csv", null, null, null), migrator).batch();
            assertEquals("COMMITTED", ir.commit(oi.id(), "ALL", 0, migrator).status(), svc.rows(oi.id(), null, 5, migrator).toString());
        }
    }

    private RunView run(String tb, String controls, String assets) { return recon.run(new RunRequest("1000", "2026-04-30", tb, controls, assets), runner); }

    @Test void aMatchingMigrationReconcilesWithNoDifferenceAndTheHashHolds() {
        load(true);
        RunView v = run(TB, "kind,legacyTotal\nAR,1000.00\nAP,0\n", null);
        assertEquals(0, v.differences(), v.report().toString());
        assertTrue(v.hashValid());
        assertEquals("OPEN", v.status());
        @SuppressWarnings("unchecked") List<Map<String, Object>> controls = (List<Map<String, Object>>) v.report().get("controls");
        assertEquals(100000L, ((Number) controls.get(0).get("subledgerOpenItems")).longValue());
        assertEquals("OK", controls.get(0).get("status"));
        assertEquals("CONTROL_FILE", controls.get(0).get("legacySource"));
    }

    @Test void differencesAreFoundPerAccountAndRejectsCarryReasons() {
        load(true);
        String tb = "legacyAccount,account,name,debit,credit\n"
                + "1,160200,Bank,5000.51,\n"            // one paisa off
                + "2,150100,Receivables,1000.00,\n"
                + "3,329900,Migration clearing,,6000.50\n"
                + "4,999999,Unmapped,10.00,\n"            // account not in the chart
                + "5,160200,Dup,-3.00,\n"                  // negative: unsigned column
                + "3,329900,Again,,1.00\n"                 // duplicate legacy account
                + "6,160200,Both,1.00,1.00\n";            // debit and credit
        RunView v = run(tb, null, null);
        @SuppressWarnings("unchecked") Map<String, Object> t = (Map<String, Object>) v.report().get("trialBalance");
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) t.get("rows");
        Map<String, Object> bank = rows.stream().filter(r -> r.get("account").equals("160200")).findFirst().orElseThrow();
        assertEquals("DIFFERENCE", bank.get("status"));
        assertEquals(-1L, ((Number) bank.get("difference")).longValue());   // ledger minus legacy, minor units
        assertEquals("UNKNOWN_ACCOUNT", rows.stream().filter(r -> r.get("account").equals("999999")).findFirst().orElseThrow().get("status"));
        assertEquals(false, t.get("legacyBalanced"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> rej = (List<Map<String, Object>>) v.report().get("rejects");
        assertEquals(3, rej.size());
        String rejects = recon.csv(v.id(), "rejects", runner).csv();
        assertTrue(rejects.contains("unsigned"), rejects);
        assertTrue(rejects.contains("appears twice"), rejects);
        assertTrue(rejects.contains("not both"), rejects);
        String diffs = recon.csv(v.id(), "differences", runner).csv();
        assertTrue(diffs.contains("160200 Bank"), diffs);
        assertTrue(v.differences() >= 5, "bank, unknown account, unbalanced legacy TB, three rejects: " + v.differences());
    }

    @Test void controlTotalsComparedThreeWays() {
        load(false);   // the TB claims receivables of 1000.00 but no open item was loaded and the ledger has none
        RunView v = run(TB, "kind,legacyTotal\nAR,1000.00\n", null);
        @SuppressWarnings("unchecked") Map<String, Object> ar = ((List<Map<String, Object>>) v.report().get("controls")).get(0);
        assertEquals("DIFFERENCE", ar.get("status"));
        assertEquals(-100000L, ((Number) ar.get("ledgerMinusLegacy")).longValue());
        assertEquals(0L, ((Number) ar.get("ledgerMinusSubledger")).longValue());
        RunView badKind = run(TB_ONLY, "kind,legacyTotal\nXX,1\nAR,abc\n", null);
        assertEquals(2, ((List<?>) badKind.report().get("rejects")).size());
    }

    @Test void assetRegisterIsCheckedInternallyAndAgainstTheLedger() {
        load(false);
        String assets = "assetNo,assetClass,description,acquisitionDate,cost,accumulatedDepreciation,wdv,costAccount,depreciationAccount\n"
                + "FA-1,MACH,Lathe,2019-04-01,1000.00,400.00,600.00,110100,110900\n"
                + "FA-2,MACH,Press,2019-04-01,1000.00,400.00,700.00,110100,110900\n"        // wdv is not cost - accdep
                + "FA-3,MACH,Future,2027-01-01,1000.00,0,1000.00,110100,110900\n"          // acquired after the cut-over
                + "FA-4,MACH,Ghost,2019-04-01,1000.00,0,1000.00,777777,110900\n";          // account unknown
        RunView v = run(TB_ONLY, null, assets);
        @SuppressWarnings("unchecked") Map<String, Object> as = (Map<String, Object>) v.report().get("assets");
        assertEquals(1, ((Number) as.get("assetCount")).intValue());
        assertEquals(60000L, ((Number) as.get("legacyWdv")).longValue());
        String rejects = recon.csv(v.id(), "rejects", runner).csv();
        assertTrue(rejects.contains("is not cost"), rejects);
        assertTrue(rejects.contains("plausible range"), rejects);
        assertTrue(rejects.contains("not in the chart of accounts"), rejects);
        @SuppressWarnings("unchecked") Map<String, Object> reg = (Map<String, Object>) as.get("register");
        assertEquals(false, reg.get("comparable"));   // no assets in the sub-ledger: the legacy register is the supporting schedule
        assertTrue(((List<?>) as.get("rows")).stream().allMatch(r -> "DIFFERENCE".equals(((Map<?, ?>) r).get("status"))), "the ledger holds no asset balance yet");
    }

    @Test void signOffNeedsAnotherPersonTheSameReportAndAnExplanationForDifferences() {
        load(true);
        RunView clean = run(TB, "kind,legacyTotal\nAR,1000.00\n", null);
        assertThrows(PlatformException.Forbidden.class, () -> recon.signOff(clean.id(), new SignRequest(clean.reportHash(), null), runner), "whoever ran it cannot sign it");
        assertThrows(PlatformException.Forbidden.class, () -> recon.signOff(clean.id(), new SignRequest(clean.reportHash(), null), TestEnv.principal("nobody", Set.of(FiMigrationPermissions.RECON_READ), Map.of())));
        assertThrows(PlatformException.Conflict.class, () -> recon.signOff(clean.id(), new SignRequest("0".repeat(64), null), controller), "the exact report that was reviewed");
        RunView signed = recon.signOff(clean.id(), new SignRequest(clean.reportHash(), null), controller);
        assertEquals("SIGNED_OFF", signed.status());
        assertEquals("carl.controller", signed.signedBy());
        assertThrows(PlatformException.Conflict.class, () -> recon.signOff(clean.id(), new SignRequest(clean.reportHash(), null), controller2), "already signed");
        assertEquals(clean.id(), recon.currentSignOff("1000", controller).id());

        RunView bad = run(TB.replace("5000.50,\n2", "5000.60,\n2"), null, null);
        assertTrue(bad.differences() > 0);
        assertThrows(PlatformException.Invalid.class, () -> recon.signOff(bad.id(), new SignRequest(bad.reportHash(), "short"), controller2));
        RunView second = recon.signOff(bad.id(), new SignRequest(bad.reportHash(), "Bank difference explained by cheque in transit, see memo 12"), controller2);
        assertEquals("SIGNED_OFF", second.status());
        assertEquals("SUPERSEDED", recon.get(clean.id(), controller).status(), "a newer sign-off supersedes the older");
        assertEquals(bad.id(), recon.currentSignOff("1000", controller).id());
        assertTrue(recon.runs("1000", 10, controller).stream().allMatch(r -> r.report().isEmpty()), "the list carries no report body");
        assertNull(recon.currentSignOff("2000", controller));
        assertTrue(env.audit.count("MIGRATION_RECON_SIGNED_OFF") == 2);
    }

    @Test void permissionsAndInputsAreChecked() {
        load(false);
        assertThrows(PlatformException.Forbidden.class, () -> recon.run(new RunRequest("1000", "2026-04-30", TB, null, null), controller));
        assertThrows(PlatformException.NotFound.class, () -> recon.run(new RunRequest("9999", "2026-04-30", TB, null, null), runner));
        assertThrows(PlatformException.BadRequest.class, () -> recon.run(new RunRequest("1000", "30-04-2026", TB, null, null), runner));
        assertThrows(PlatformException.BadRequest.class, () -> recon.run(new RunRequest("1000", "2026-04-30", "foo,bar\n1,2\n", null, null), runner));
        assertTrue(recon.template("asset-register", true, runner).csv().startsWith("assetNo,assetClass"));
        assertFalse(recon.template("trial-balance", false, runner).csv().contains("Fictional"));
        assertThrows(PlatformException.NotFound.class, () -> recon.template("nope", false, runner));
    }
}
