package com.alphaxine.alphavyne.fi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.domain.Depreciation;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** FI-004: fixed assets over the real PostingApi, determination, hash-chained ledger (in-memory stores). */
class AssetTest {
    static long balance(AssetEnv e, String account) {
        return e.fi.reports.trialBalance("1000", Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(account))
                .mapToLong(r -> r.debit() - r.credit()).sum();
    }

    JournalEntry entry(AssetEnv e, String fiDocId) { return e.fi.store.findEntry("1000", fiDocId.substring(5)).orElseThrow(); }

    // ---- arithmetic ---------------------------------------------------------------------------------------------------------

    @Test void straightLineSpreadsExactlyAndTheLastMonthTakesTheRemainder() {
        long acc = 0;
        long[] seen = new long[3];
        for (int m = 0; m < 3; m++) { seen[m] = Depreciation.straightLine(10_000, 0, acc, 3, m); acc += seen[m]; }
        assertEquals(List.of(3333L, 3334L, 3333L), List.of(seen[0], seen[1], seen[2]));
        assertEquals(10_000, acc);
        assertEquals(0, Depreciation.straightLine(10_000, 0, acc, 3, 3), "nothing after the end of life");
        assertEquals(900, Depreciation.straightLine(10_000, 1_000, 0, 10, 0), "residual value is not depreciated");
    }

    @Test void decliningBalanceUsesNetBookValueAndNeverGoesBelowResidual() {
        assertEquals(2_000, Depreciation.decliningBalance(100_000, 0, 0, 2_400));
        assertEquals(1_960, Depreciation.decliningBalance(100_000, 0, 2_000, 2_400));
        assertEquals(50, Depreciation.decliningBalance(100_000, 99_950, 0, 2_400), "capped at what is left above the residual");
        assertEquals(0, Depreciation.decliningBalance(100_000, 99_950, 50, 2_400));
    }

    // ---- lifecycle ----------------------------------------------------------------------------------------------------------

    @Test void capitalisationPostsThroughDeterminationAndAssetClassDefaultsApply() {
        AssetEnv e = new AssetEnv().assetClass("PM", "STRAIGHT_LINE", 12, null);
        Doc a = e.asset("PM", "2026-04-10", 1_200_000, 0);
        assertEquals("DRAFT", a.status());
        assertEquals("STRAIGHT_LINE", a.data().get("method"), "class default copied to the asset");
        assertEquals(12L, Data.lng(a.data(), "lifeMonths"));
        Doc c = e.engine.transition("fi", FiDocTypes.ASSET, a.number(), "capitalise", Map.of(), AssetEnv.FIN);
        assertEquals("ACTIVE", c.status());
        JournalEntry je = entry(e, Data.str(c.data(), "capitalisedDoc"));
        assertEquals("110100", je.lines().get(0).account());
        assertEquals(1_200_000, je.lines().get(0).debit());
        assertEquals("230800", je.lines().get(1).account());
        assertEquals(1_200_000, balance(e, "110100"));
        assertTrue(e.fi.links.flow(new DocumentRef("FI_ASSET", a.number()), 20).stream().anyMatch(l -> l.target().type().equals("FI_DOC")), "document flow asset -> FI document");
        assertThrows(PlatformException.Conflict.class, () -> e.engine.transition("fi", FiDocTypes.ASSET, a.number(), "capitalise", Map.of(), AssetEnv.FIN));   // posted once only
    }

    @Test void accountsComeFromTheAssetClassRuleWhenOneExists() {
        AssetEnv e = new AssetEnv().assetClass("IT", "STRAIGHT_LINE", 36, null);
        e.fi.determination.createRule(new DeterminationService.RuleRequest("ASSET_ACQUISITION", "ASSET_COST", "*", "IT", "*", "*", "*", "110400", "IT equipment"), "test");
        Doc a = e.asset("IT", "2026-04-10", 360_000, 0);
        Doc c = e.engine.transition("fi", FiDocTypes.ASSET, a.number(), "capitalise", Map.of(), AssetEnv.FIN);
        assertEquals("110400", entry(e, Data.str(c.data(), "capitalisedDoc")).lines().get(0).account());
    }

    @Test void depreciationRunCatchesUpMonthByMonthPostsOnceAndKeepsTwoBooks() {
        AssetEnv e = new AssetEnv().assetClass("PM", "STRAIGHT_LINE", 12, null);
        Doc a = e.asset("PM", "2026-04-10", 1_200_000, 0, Map.of("method2", "STRAIGHT_LINE", "lifeMonths2", 24L));
        e.engine.transition("fi", FiDocTypes.ASSET, a.number(), "capitalise", Map.of(), AssetEnv.FIN);
        Doc run = e.run("2026-06", "2026-06-30");     // April, May, June in one run (acquisition month counts)
        assertEquals("POSTED", run.status());
        assertEquals(300_000, run.amount());
        assertEquals(150_000, Data.lng(run.data(), "totalBook2"), "book 2 (24 months) is tracked but not posted");
        Doc after = e.assets.asset(a.number()).orElseThrow();
        assertEquals(300_000, Data.lng(after.data(), "accumDep"));
        assertEquals(150_000, Data.lng(after.data(), "accumDep2"));
        assertEquals("2026-06", Data.str(after.data(), "depreciatedTo"));
        assertEquals(300_000, -balance(e, "110900"), "accumulated depreciation (credit) in the ledger");
        assertEquals(300_000, balance(e, "540100"));
        // the same period again, or an earlier one, is refused; the next month continues
        assertThrows(PlatformException.Conflict.class, () -> e.run("2026-06", "2026-06-30"));
        assertThrows(PlatformException.Conflict.class, () -> e.run("2026-05", "2026-05-31"));
        Doc july = e.run("2026-07", "2026-07-31");
        assertEquals(100_000, july.amount());
        assertTrue(e.fi.reports.trialBalance("1000", Ledger.IND_AS, null, null, false).balanced());
        assertEquals(3, e.fi.links.flow(new DocumentRef("FI_ASSET", a.number()), 50).stream().filter(l -> l.source().type().equals("FI_ASSET")).map(l -> l.target().id()).distinct().count(),
                "asset linked to its capitalisation document and to each depreciation run document");
        var reg = e.assets.register("1000", null);
        assertEquals(1, reg.rows().size());
        assertEquals(1_200_000 - 400_000, reg.rows().get(0).netBookValue());
        assertEquals(1_200_000 - 200_000, reg.rows().get(0).netBookValue2());
    }

    @Test void startMonthPolicyIsConfiguration() {
        AssetEnv e = new AssetEnv().assetClass("PM", "STRAIGHT_LINE", 12, null);
        e.config.values.put("fi.asset.depreciation_start", "NEXT_MONTH");
        Doc a = e.asset("PM", "2026-04-10", 1_200_000, 0);
        e.engine.transition("fi", FiDocTypes.ASSET, a.number(), "capitalise", Map.of(), AssetEnv.FIN);
        assertEquals(100_000, e.run("2026-05", "2026-05-31").amount(), "April is skipped, only May is depreciated");
    }

    @Test void straightLineEndsExactlyAtTheResidualValueAfterTheFullLife() {
        AssetEnv e = new AssetEnv().assetClass("PM", "STRAIGHT_LINE", 3, null);
        Doc a = e.asset("PM", "2026-04-01", 10_000, 1_000);
        e.engine.transition("fi", FiDocTypes.ASSET, a.number(), "capitalise", Map.of(), AssetEnv.FIN);
        e.run("2026-06", "2026-06-30");
        assertEquals(9_000, Data.lng(e.assets.asset(a.number()).orElseThrow().data(), "accumDep"));
        assertThrows(PlatformException.Invalid.class, () -> e.run("2026-07", "2026-07-31"));   // nothing left to depreciate
    }

    @Test void disposalRemovesCostAndDepreciationAndPostsGainOrLoss() {
        AssetEnv e = new AssetEnv().assetClass("PM", "STRAIGHT_LINE", 12, null);
        Doc a = e.asset("PM", "2026-04-10", 1_200_000, 0);
        e.engine.transition("fi", FiDocTypes.ASSET, a.number(), "capitalise", Map.of(), AssetEnv.FIN);
        // depreciation must be up to date before disposal
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("fi", FiDocTypes.ASSET, a.number(), "dispose",
                Map.of("disposalDate", "2026-07-15", "proceeds", 0L), AssetEnv.FIN)).getMessage().contains("Run depreciation up to 2026-06"));
        e.run("2026-06", "2026-06-30");
        Doc d = e.engine.transition("fi", FiDocTypes.ASSET, a.number(), "dispose", Map.of("disposalDate", "2026-07-15", "proceeds", 1_000_000L), AssetEnv.FIN);
        assertEquals("DISPOSED", d.status());
        // NBV 900,000; proceeds 1,000,000 -> gain 100,000
        assertEquals(100_000, Data.lng(d.data(), "disposalResult"));
        assertEquals(0, balance(e, "110100"));
        assertEquals(0, balance(e, "110900"));
        assertEquals(-100_000, balance(e, "420400"));
        assertEquals(1_000_000, balance(e, "160200"));
        assertTrue(e.fi.reports.trialBalance("1000", Ledger.IND_AS, null, null, false).balanced());
        assertEquals(0, e.assets.register("1000", null).totalNetBookValue());
        assertThrows(PlatformException.Conflict.class, () -> e.engine.transition("fi", FiDocTypes.ASSET, a.number(), "dispose", Map.of("disposalDate", "2026-07-16", "proceeds", 0L), AssetEnv.FIN));
        // a loss
        Doc b = e.asset("PM", "2026-07-01", 600_000, 0);
        e.engine.transition("fi", FiDocTypes.ASSET, b.number(), "capitalise", Map.of(), AssetEnv.FIN);
        Doc l = e.engine.transition("fi", FiDocTypes.ASSET, b.number(), "dispose", Map.of("disposalDate", "2026-07-20", "proceeds", 0L), AssetEnv.FIN);   // same month: nothing to catch up
        assertEquals(-600_000, Data.lng(l.data(), "disposalResult"));
        assertEquals(600_000, balance(e, "550700"));
    }

    @Test void revaluationIsPostedAndFeedsLaterDepreciation() {
        AssetEnv e = new AssetEnv().assetClass("PM", "STRAIGHT_LINE", 12, null);
        Doc a = e.asset("PM", "2026-04-10", 1_200_000, 0);
        e.engine.transition("fi", FiDocTypes.ASSET, a.number(), "capitalise", Map.of(), AssetEnv.FIN);
        e.run("2026-04", "2026-04-30");     // 100,000
        Doc r = e.engine.transition("fi", FiDocTypes.ASSET, a.number(), "revalue", Map.of("newGrossValue", 1_500_000L, "revaluationDate", "2026-05-01"), AssetEnv.FIN);
        assertEquals(300_000, Data.lng(r.data(), "revalAdj"));
        assertEquals(-300_000, balance(e, "320300"));
        assertEquals(1_500_000, balance(e, "110100"));
        // remaining (1,500,000 - 100,000) over 11 months
        assertEquals(127_273, e.run("2026-05", "2026-05-31").amount());
        Doc down = e.engine.transition("fi", FiDocTypes.ASSET, a.number(), "revalue", Map.of("newGrossValue", 1_400_000L, "revaluationDate", "2026-06-01"), AssetEnv.FIN);
        assertEquals(100_000, balance(e, "550800"), "a decrease goes to the loss account (provisional policy, see A-13)");
        assertEquals(200_000, Data.lng(down.data(), "revalAdj"));
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("fi", FiDocTypes.ASSET, a.number(), "revalue", Map.of("newGrossValue", 1_400_000L, "revaluationDate", "2026-06-02"), AssetEnv.FIN));
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("fi", FiDocTypes.ASSET, a.number(), "revalue", Map.of("newGrossValue", 100_000L, "revaluationDate", "2026-06-02"), AssetEnv.FIN));
    }

    @Test void validationAndPermissions() {
        AssetEnv e = new AssetEnv().assetClass("PM", null, null, null);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.asset("PM", "2026-04-10", 100, 0)).getMessage().contains("method is required"));
        assertThrows(PlatformException.Invalid.class, () -> e.asset("NOPE", "2026-04-10", 100, 0, Map.of("method", "STRAIGHT_LINE", "lifeMonths", 12L)));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.asset("PM", "2026-04-10", 100, 0, Map.of("currency", "USD", "method", "STRAIGHT_LINE", "lifeMonths", 12L))).getMessage().contains("company currency"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.asset("PM", "2026-04-10", 100, 500, Map.of("method", "STRAIGHT_LINE", "lifeMonths", 12L))).getMessage().contains("Residual"));
        assertThrows(PlatformException.Invalid.class, () -> e.asset("PM", "2026-04-10", 100, 0, Map.of("method", "DECLINING_BALANCE", "rateBp", 20_000L)));
        Doc ok = e.asset("PM", "2026-04-10", 100_000, 0, Map.of("method", "DECLINING_BALANCE", "rateBp", 2_400L));
        var viewer = new com.alphaxine.alphavyne.platform.security.Principal("v", "viewer", "V", java.util.Set.of("fi.asset.read"), Map.of("COMPANY_CODE", java.util.Set.of("*")));
        assertThrows(PlatformException.Forbidden.class, () -> e.engine.transition("fi", FiDocTypes.ASSET, ok.number(), "capitalise", Map.of(), viewer));
        assertFalse(e.engine.get("fi", FiDocTypes.ASSET, ok.number(), viewer) == null);
    }

    @Test void aFailedPostingLeavesTheAssetUnchanged() {
        AssetEnv e = new AssetEnv().assetClass("PM", "STRAIGHT_LINE", 12, null);
        Doc a = e.asset("PM", "2025-01-10", 1_000, 0);   // before the first fiscal year: no open period
        assertThrows(PlatformException.class, () -> e.engine.transition("fi", FiDocTypes.ASSET, a.number(), "capitalise", Map.of(), AssetEnv.FIN));
        assertEquals("DRAFT", e.engine.get("fi", FiDocTypes.ASSET, a.number(), AssetEnv.FIN).status());
    }
}
