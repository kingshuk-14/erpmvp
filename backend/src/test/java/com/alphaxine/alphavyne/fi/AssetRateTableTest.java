package com.alphaxine.alphavyne.fi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** A-13: the depreciation class table is refused while unsigned (fi.asset.allow_unsigned_rates false), rates are configuration rows with effective dates, book 2 never posts. Synthetic values, no signatory. */
class AssetRateTableTest {
    private static AssetEnv env(boolean allowUnsigned, boolean signed) {
        AssetEnv e = new AssetEnv();
        e.config.values.put("fi.asset.allow_unsigned_rates", allowUnsigned);
        Map<String, Object> f = new LinkedHashMap<>(Map.of("name", "Test class", "defaultMethod", "STRAIGHT_LINE", "defaultLifeMonths", 12L, "residualBp", 0L, "book2BlockRateBp", 4000L, "effectiveFrom", "2026-04-01"));
        if (signed) { f.put("signOffName", "test-fixture"); f.put("signOffMembership", "000000"); f.put("signOffDate", "2026-12-08"); }
        e.refs.create("fi", FiDocTypes.ASSET_CLASS, new ReferenceService.Change("TC", true, f), AssetEnv.FIN);
        Doc a = e.asset("TC", "2026-04-10", 1_200_000, 0);
        e.engine.transition("fi", FiDocTypes.ASSET, a.number(), "capitalise", Map.of(), AssetEnv.FIN);
        return e;
    }

    @Test void anUnsignedTableIsRefusedByTheDepreciationRunAndNothingPosts() {
        AssetEnv e = env(false, false);
        String m = assertThrows(PlatformException.Conflict.class, () -> e.run("2026-06", "2026-06-30")).getMessage();
        assertTrue(m.contains("not signed off") && m.contains("allow_unsigned_rates"), m);
        assertEquals(0, e.fi.reports.trialBalance("1000", Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals("540100")).count(), "no depreciation was posted");
    }

    @Test void aSignedTableOrTheDevFlagLetsTheRunThroughAndBookTwoNeverPostsToTheLedger() {
        for (AssetEnv e : new AssetEnv[] {env(false, true), env(true, false)}) {
            Doc run = e.run("2026-06", "2026-06-30");
            assertEquals(300_000, run.amount());
            assertTrue(Data.lng(run.data(), "totalBook2") >= 0);
            long debits = e.fi.reports.trialBalance("1000", Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals("540100")).mapToLong(r -> r.debit() - r.credit()).sum();
            assertEquals(Data.lng(run.data(), "totalBook1"), debits, "only book 1 is in the ledger");
        }
    }

    @Test void aHalfSignedTableIsNotSignedAndRatesOutsideTheirEffectiveDatesAreRefused() {
        AssetEnv e = env(false, false);
        Doc c = e.assets.assetClass("TC");
        Map<String, Object> d = new LinkedHashMap<>(c.data()); d.put("signOffName", "test-fixture");
        e.refs.update("fi", FiDocTypes.ASSET_CLASS, "TC", new ReferenceService.Change("TC", true, d), AssetEnv.FIN);
        assertThrows(PlatformException.Conflict.class, () -> e.assets.classForUse("TC", LocalDate.of(2026, 6, 30)), "name without membership number and date");
        d.put("signOffMembership", "000000"); d.put("signOffDate", "2026-12-08");
        e.refs.update("fi", FiDocTypes.ASSET_CLASS, "TC", new ReferenceService.Change("TC", true, d), AssetEnv.FIN);
        e.assets.classForUse("TC", LocalDate.of(2026, 6, 30));
        assertThrows(PlatformException.Conflict.class, () -> e.assets.classForUse("TC", LocalDate.of(2026, 3, 31)), "before effectiveFrom");
    }
}
