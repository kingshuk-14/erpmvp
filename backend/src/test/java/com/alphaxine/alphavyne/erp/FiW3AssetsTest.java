package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.AucApi;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiW3Assets;
import com.alphaxine.alphavyne.fi.internal.domain.NewAccount;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Gap wave 3 Finance, fixed assets and leases (FI-105, 106, 107, 110, 111, 113, 117) over the real services with in-memory stores. */
class FiW3AssetsTest {
    static FiW3Env env() {
        FiW3Env e = FiW3Env.inMemory();
        e.fiEnv.ledger.addAccount(new NewAccount("110500", "Capital work in progress", "PPE", "G_PPE"), "1000", "t");
        e.fiEnv.ledger.addAccount(new NewAccount("110600", "Right-of-use assets", "PPE", "G_PPE"), "1000", "t");
        e.fiEnv.ledger.addAccount(new NewAccount("210300", "Lease liabilities", "LT_BORR", "G_LTD"), "1000", "t");
        e.fiEnv.ledger.addAccount(new NewAccount("530200", "Interest on lease liabilities", "FIN_COST", "G_INT_EXP"), "1000", "t");
        e.fiEnv.ledger.addAccount(new NewAccount("560300", "Impairment loss", "OTHER_EXP", "G_SGA"), "1000", "t");
        e.fiEnv.ledger.addAccount(new NewAccount("420600", "Impairment reversal and remeasurement gain", "OTHER_INCOME", "G_OTHER_INC"), "1000", "t");
        // account determination of the new events: nothing ships mapped, so the tests map it
        e.rule("ASSET_AUC_CAPEX", "AUC_COST", "110500", null); e.rule("ASSET_AUC_CAPEX", "ASSET_CLEARING", "230800", null);
        e.rule("ASSET_AUC_SETTLEMENT", "ASSET_COST", "110400", "IT"); e.rule("ASSET_AUC_SETTLEMENT", "AUC_COST", "110500", null);
        e.rule("ASSET_SCRAP", "ACCUMULATED_DEPRECIATION", "110900", null); e.rule("ASSET_SCRAP", "SCRAP_PROCEEDS", "160200", null); e.rule("ASSET_SCRAP", "SCRAP_LOSS", "550700", null);
        e.rule("ASSET_SCRAP", "ASSET_COST", "110400", "IT"); e.rule("ASSET_SCRAP", "DISPOSAL_GAIN", "420400", null);
        e.rule("ASSET_IMPAIRMENT", "IMPAIRMENT_LOSS", "560300", null); e.rule("ASSET_IMPAIRMENT", "ACCUMULATED_DEPRECIATION", "110900", null);
        e.rule("ASSET_IMPAIRMENT_REVERSAL", "ACCUMULATED_DEPRECIATION", "110900", null); e.rule("ASSET_IMPAIRMENT_REVERSAL", "IMPAIRMENT_REVERSAL", "420600", null);
        e.rule("ASSET_REVALUATION_NET", "ASSET_COST", "110400", "IT"); e.rule("ASSET_REVALUATION_NET", "REVALUATION_RESERVE", "320300", null); e.rule("ASSET_REVALUATION_NET", "REVALUATION_LOSS", "551000", null);
        e.rule("LEASE_COMMENCEMENT", "ROU_ASSET", "110600", null); e.rule("LEASE_COMMENCEMENT", "LEASE_LIABILITY", "210300", null); e.rule("LEASE_COMMENCEMENT", "LEASE_SETTLEMENT", "160200", null);
        e.rule("LEASE_PAYMENT", "LEASE_LIABILITY", "210300", null); e.rule("LEASE_PAYMENT", "LEASE_INTEREST", "530200", null); e.rule("LEASE_PAYMENT", "LEASE_SETTLEMENT", "160200", null);
        e.rule("LEASE_REMEASUREMENT", "ROU_ASSET", "110600", null); e.rule("LEASE_REMEASUREMENT", "LEASE_LIABILITY", "210300", null); e.rule("LEASE_REMEASUREMENT", "LEASE_REMEASUREMENT_GAIN", "420600", null);
        e.rule("ASSET_ACQUISITION", "ASSET_COST", "110400", "IT");
        e.ref("ASSET_CLASS", "IT", m("name", "IT equipment", "defaultMethod", "STRAIGHT_LINE", "defaultLifeMonths", 12L));
        e.ref("ASSET_CLASS", "ROU", m("name", "Right of use (office)", "defaultMethod", "STRAIGHT_LINE", "defaultLifeMonths", 12L));
        e.p.config().values.put("fi.asset.allow_unsigned_rates", true);
        return e;
    }

    static Doc asset(FiW3Env e, String cls, String date, long cost) {
        Doc a = e.doc(FiDocTypes.ASSET, m("companyCode", "1000", "assetClass", cls, "description", "Laptops", "acquisitionDate", date, "currency", "INR", "acquisitionCost", cost, "residualValue", 0L));
        return e.act(FiDocTypes.ASSET, a.number(), "capitalise", Map.of());
    }

    static long bal(FiW3Env e, String acct) { return e.ledgerBalance.applyAsLong(acct); }

    static Doc areaRun(FiW3Env e, String area, String period, List<Map<String, Object>> lines) {
        Doc r = e.engine.create("fi", FiW3Assets.AREA_RUN, m("companyCode", "1000", "area", area, "period", period, "postingDate", period + "-28"), lines, e.user);
        return e.act(FiW3Assets.AREA_RUN, r.number(), "post", Map.of());
    }

    static void method(FiW3Env e, String code, String base) { e.ref(FiW3Assets.DEP_METHOD, code, m("name", code, "baseMethod", base)); }

    static void area(FiW3Env e, String code, String type) { e.ref(FiW3Assets.DEP_AREA, code, m("name", code, "areaType", type)); }

    static void rule(FiW3Env e, String code, String area, String method, Map<String, Object> more) {
        Map<String, Object> f = m("area", area, "assetClass", "IT", "method", method);
        f.putAll(more);
        e.ref(FiW3Assets.DEP_RULE, code, f);
    }

    // ---- FI-105 / FI-106 -----------------------------------------------------------------------------------------------

    @Test void anAreaRunIsRefusedUntilSwitchedOnAndUntilTheRuleIsSigned() {
        FiW3Env e = env();
        Doc a = asset(e, "IT", "2026-04-10", 1_200_000);
        method(e, "WDV40", "WDV"); area(e, "TAXIT", "TAX"); rule(e, "R1", "TAXIT", "WDV40", m("rateBp", 4000L));
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> areaRun(e, "TAXIT", "2026-06", null)).getMessage().contains("switched off"));
        e.on(FiW3Assets.CFG_AREAS);
        e.p.config().values.put("fi.asset.allow_unsigned_rates", false);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> areaRun(e, "TAXIT", "2026-06", null)).getMessage().contains("not signed off"));
        assertNotNull(a);
    }

    @Test void aTaxAreaKeepsItsValuesInTheSubLedgerAndNeverTouchesTheLedger() {
        FiW3Env e = env(); e.on(FiW3Assets.CFG_AREAS);
        Doc a = asset(e, "IT", "2026-04-10", 1_200_000);
        method(e, "WDV40", "WDV"); area(e, "TAXIT", "TAX"); rule(e, "R1", "TAXIT", "WDV40", m("rateBp", 4000L));
        String head = e.ledgerHead.get();
        Doc run = areaRun(e, "TAXIT", "2026-06", null);
        assertEquals("POSTED", run.status());
        assertTrue(run.amount() > 0);
        assertEquals(head, e.ledgerHead.get(), "the ledger and its hash chain are untouched");
        Doc v = e.find("ref." + FiW3Assets.ASSET_AREA, a.number() + "_TAXIT");
        assertEquals(run.amount(), Data.lng(v.data(), "accum"));
        assertEquals(3L, Data.lng(v.data(), "months"));
        assertThrows(PlatformException.Conflict.class, () -> areaRun(e, "TAXIT", "2026-06", null), "an area run goes forward only");
        Doc july = areaRun(e, "TAXIT", "2026-07", null);
        assertTrue(july.amount() > 0, "one more month of declining balance");
        assertEquals(run.amount() + july.amount(), Data.lng(e.find("ref." + FiW3Assets.ASSET_AREA, a.number() + "_TAXIT").data(), "accum"));
        Map<String, Object> rep = e.areas.report("1000", "TAXIT");
        assertEquals(1, ((List<?>) rep.get("rows")).size());
    }

    @Test void unitsOfProductionManualAndNoneMethods() {
        FiW3Env e = env(); e.on(FiW3Assets.CFG_AREAS);
        Doc a = asset(e, "IT", "2026-04-10", 1_200_000);
        method(e, "UNITS", "UNITS"); method(e, "MANUAL", "MANUAL"); method(e, "NOPE", "NONE");
        area(e, "UNIT", "GROUP"); area(e, "MANL", "GROUP"); area(e, "NONE", "GROUP");
        rule(e, "RU", "UNIT", "UNITS", Map.of()); rule(e, "RM", "MANL", "MANUAL", Map.of()); rule(e, "RN", "NONE", "NOPE", Map.of());
        e.ref(FiW3Assets.ASSET_AREA, a.number() + "_UNIT", m("asset", a.number(), "area", "UNIT", "companyCode", "1000", "unitsTotal", 1000L));
        Doc r1 = areaRun(e, "UNIT", "2026-06", List.of(m("asset", a.number(), "units", 250L)));
        assertEquals(300_000L, r1.amount());
        Doc r2 = areaRun(e, "UNIT", "2026-07", List.of(m("asset", a.number(), "units", 800L)));
        assertEquals(900_000L, r2.amount(), "units beyond the total clear exactly the remainder");
        assertEquals(0L, Data.lng(e.find("ref." + FiW3Assets.ASSET_AREA, a.number() + "_UNIT").data(), "accum") - 1_200_000L);
        Doc skipUnits = areaRun(e, "UNIT", "2026-08", List.of(m("asset", a.number(), "units", 10L)));
        assertEquals(0L, skipUnits.amount());
        Doc man = areaRun(e, "MANL", "2026-06", List.of(m("asset", a.number(), "amount", 70_000L)));
        assertEquals(70_000L, man.amount());
        Doc none = areaRun(e, "NONE", "2026-06", null);
        assertEquals(0L, none.amount());
    }

    @Test void aDerivedAreaTakesAShareOfItsParentAndAnAssetWithoutARuleIsReported() {
        FiW3Env e = env(); e.on(FiW3Assets.CFG_AREAS);
        asset(e, "IT", "2026-04-10", 1_200_000);
        method(e, "SL", "STRAIGHT_LINE"); area(e, "BOOK9", "BOOK");
        e.ref(FiW3Assets.DEP_AREA, "GRP", m("name", "Group", "areaType", "GROUP", "derivedFrom", "BOOK9", "derivedPercentBp", 5000L));
        assertThrows(PlatformException.class, () -> e.ref(FiW3Assets.DEP_AREA, "BAD", m("name", "x", "areaType", "GROUP", "derivedFrom", "GRP", "derivedPercentBp", 5000L)), "no derivation from a derived area");
        assertThrows(PlatformException.class, () -> e.ref(FiW3Assets.DEP_AREA, "TAXPOST", m("name", "x", "areaType", "TAX", "ledger", "ANY")), "an income-tax area never posts");
        Map<String, Object> pre = e.areas.preview("1000", "BOOK9", "2026-06");
        assertEquals(1, ((List<?>) pre.get("skipped")).size(), "no rule for the class: reported, not guessed");
        rule(e, "RS", "BOOK9", "SL", m("lifeMonths", 36L));
        long parent = areaRun(e, "BOOK9", "2026-06", null).amount();
        assertTrue(parent >= 99_999L && parent <= 100_000L, "36 months straight line, three months: " + parent);
        Doc g = areaRun(e, "GRP", "2026-06", null);
        assertEquals((parent + 1) / 2, g.amount(), "50% of the parent's accumulated depreciation");
    }

    @Test void theUsefulLifeOfAnAreaChangesProspectivelyOnly() {
        FiW3Env e = env(); e.on(FiW3Assets.CFG_AREAS);
        Doc a = asset(e, "IT", "2026-04-10", 1_200_000);
        method(e, "SL", "STRAIGHT_LINE"); area(e, "BOOK9", "BOOK"); rule(e, "RS", "BOOK9", "SL", m("lifeMonths", 12L));
        areaRun(e, "BOOK9", "2026-06", null);   // 3 x 100,000
        assertThrows(PlatformException.Invalid.class, () -> e.areas.changeLife("1000", a.number(), "BOOK9", 3, e.user));
        e.areas.changeLife("1000", a.number(), "BOOK9", 24, e.user);
        Doc july = areaRun(e, "BOOK9", "2026-07", null);
        assertEquals(900_000L / 21, july.amount(), "the remaining 900,000 over the remaining 21 months");
    }

    // ---- FI-110 --------------------------------------------------------------------------------------------------------------

    @Test void costIsBookedToAnAssetUnderConstructionAndSettledLineByLineToAnAssetOnce() {
        FiW3Env e = env();
        Doc c = e.doc(FiW3Assets.AUC, m("companyCode", "1000", "description", "Server room", "openedOn", "2026-05-01", "currency", "INR", "targetClass", "IT"));
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.act(FiW3Assets.AUC, c.number(), "open", Map.of())).getMessage().contains("switched off"));
        e.on(FiW3Assets.CFG_AUC);
        e.act(FiW3Assets.AUC, c.number(), "open", Map.of());
        e.act(FiW3Assets.AUC, c.number(), "add_cost", m("date", "2026-05-02", "amount", 500_000L, "description", "Racks", "source", "INV-1", "itemType", "EXTERNAL"));
        e.act(FiW3Assets.AUC, c.number(), "add_cost", m("date", "2026-05-20", "amount", 250_000L, "description", "Cabling"));
        assertEquals(750_000L, bal(e, "110500"));
        long before = bal(e, "110400");
        Doc s = e.act(FiW3Assets.AUC, c.number(), "settle", m("items", "1", "target", "NEW", "description", "Rack set", "date", "2026-06-01"));
        assertEquals(250_000L, bal(e, "110500"), "only item 1 left the AuC");
        assertEquals(before + 500_000L, bal(e, "110400"));
        Map<String, Object> first = Data.lines(Map.of("lines", s.data().get("lineItems"))).get(0);
        String asset = Data.str(first, "settledTo");
        assertEquals(500_000L, Data.lng(e.assets_(asset).data(), "acquisitionCost"));
        assertEquals("ACTIVE", e.assets_(asset).status());
        assertThrows(PlatformException.Invalid.class, () -> e.act(FiW3Assets.AUC, c.number(), "settle", m("items", "1", "target", "NEW", "date", "2026-06-02")), "a line is settled once");
        assertThrows(PlatformException.Invalid.class, () -> e.act(FiW3Assets.AUC, c.number(), "close", Map.of()), "an unsettled line blocks closing");
        e.act(FiW3Assets.AUC, c.number(), "settle", m("items", "ALL", "target", asset, "date", "2026-06-03"));
        assertEquals(750_000L, Data.lng(e.assets_(asset).data(), "acquisitionCost"), "an existing asset takes the second line");
        assertEquals(0L, bal(e, "110500"));
        assertEquals("SETTLED", e.act(FiW3Assets.AUC, c.number(), "close", Map.of()).status());
        assertEquals(0L, Data.lng(e.auc.report("1000"), "openBalance"));
    }

    @Test void anotherModuleReachesTheAucOnlyThroughTheFailClosedApi() {
        FiW3Env e = env(); e.on(FiW3Assets.CFG_AUC);
        Doc c = e.doc(FiW3Assets.AUC, m("companyCode", "1000", "description", "Fit-out", "openedOn", "2026-05-01", "currency", "INR", "targetClass", "IT"));
        e.act(FiW3Assets.AUC, c.number(), "open", Map.of());
        AucApi.CostRequest q = new AucApi.CostRequest("1000", c.number(), LocalDate.parse("2026-05-10"), 100_000L, "Capex order settlement", "co", "IO-1", "INTERNAL", "co");
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.auc.addCost(q)).getMessage().contains("A-200"));
        e.on(FiW3Assets.CFG_AUC_CAPEX_SETTLEMENT);
        assertEquals(1, e.auc.addCost(q).lineItem());
        assertEquals(100_000L, bal(e, "110500"));
    }

    // ---- FI-111 --------------------------------------------------------------------------------------------------------------

    @Test void aPartialRetirementRemovesTheSameShareOfCostAndAccumulatedDepreciation() {
        FiW3Env e = env(); e.on(FiW3Assets.CFG_RETIRE);
        Doc a = asset(e, "IT", "2026-04-10", 1_200_000);
        e.run("2026-06", "2026-06-30");
        Doc r = e.doc(FiW3Assets.RETIRE, m("companyCode", "1000", "asset", a.number(), "retirementDate", "2026-08-15", "retirementType", "SALE", "percentBp", 2500L, "proceeds", 280_000L, "currency", "INR"));
        assertThrows(PlatformException.Invalid.class, () -> e.act(FiW3Assets.RETIRE, r.number(), "post", Map.of()), "depreciation is only to June: July must be run first");
        e.run("2026-07", "2026-07-31");
        Doc r2 = e.doc(FiW3Assets.RETIRE, m("companyCode", "1000", "asset", a.number(), "retirementDate", "2026-08-15", "retirementType", "SALE", "percentBp", 2500L, "proceeds", 280_000L, "currency", "INR"));
        Doc posted = e.act(FiW3Assets.RETIRE, r2.number(), "post", Map.of());
        Doc after = e.assets_(a.number());
        assertEquals("ACTIVE", after.status());
        assertEquals(900_000L, Data.lng(after.data(), "acquisitionCost"));
        assertEquals(300_000L, Data.lng(posted.data(), "costRetired"));
        assertEquals(Data.lng(posted.data(), "costRetired") - Data.lng(posted.data(), "netBookValueRetired"), Data.lng(posted.data(), "accumulatedRetired"));
        assertEquals(280_000L - Data.lng(posted.data(), "netBookValueRetired"), Data.lng(posted.data(), "result"));
        assertTrue(e.ledgerNet.getAsLong() == 0, "the books balance");
    }

    @Test void scrappingAndRetirementWithoutRevenuePostTheScrapEventAndCloseTheAsset() {
        FiW3Env e = env(); e.on(FiW3Assets.CFG_RETIRE);
        Doc a = asset(e, "IT", "2026-04-10", 1_200_000);
        e.run("2026-06", "2026-06-30");
        Doc bad = e.doc(FiW3Assets.RETIRE, m("companyCode", "1000", "asset", a.number(), "retirementDate", "2026-07-01", "retirementType", "SCRAP", "percentBp", 10_000L, "proceeds", 0L, "currency", "INR"));
        assertThrows(PlatformException.Invalid.class, () -> e.doc(FiW3Assets.RETIRE, m("companyCode", "1000", "asset", a.number(), "retirementDate", "2026-07-01", "retirementType", "WITHOUT_REVENUE", "percentBp", 10_000L, "proceeds", 5L, "currency", "INR")));
        long lossBefore = bal(e, "550700");
        e.act(FiW3Assets.RETIRE, bad.number(), "post", Map.of());
        assertEquals("DISPOSED", e.assets_(a.number()).status());
        assertEquals(900_000L, bal(e, "550700") - lossBefore, "the whole net book value is the scrap loss");
        assertEquals(0L, e.ledgerNet.getAsLong());
    }

    // ---- FI-113 --------------------------------------------------------------------------------------------------------------

    @Test void impairmentLowersTheCarryingAmountAndItsReversalIsLimitedToTheImpairment() {
        FiW3Env e = env(); e.on(FiW3Assets.CFG_IMPAIR);
        Doc a = asset(e, "IT", "2026-04-10", 1_200_000);
        e.run("2026-06", "2026-06-30");   // 300,000 accumulated, carrying 900,000
        Doc imp = e.doc(FiW3Assets.IMPAIR, m("companyCode", "1000", "asset", a.number(), "eventDate", "2026-08-05", "adjustment", "IMPAIRMENT", "targetCarrying", 600_000L, "currency", "INR"));
        assertThrows(PlatformException.Invalid.class, () -> e.act(FiW3Assets.IMPAIR, imp.number(), "post", Map.of()), "depreciation runs to June only");
        Doc p = e.act(FiW3Assets.IMPAIR, e.doc(FiW3Assets.IMPAIR, m("companyCode", "1000", "asset", a.number(), "eventDate", "2026-07-01", "adjustment", "IMPAIRMENT", "targetCarrying", 600_000L, "currency", "INR")).number(), "post", Map.of());
        assertEquals(300_000L, Data.lng(p.data(), "amount"));
        assertEquals(300_000L, Data.lng(e.assets_(a.number()).data(), "impairAccum"));
        assertEquals(600_000L, bal(e, "560300") + 300_000L, "loss in profit or loss");
        Doc rev = e.doc(FiW3Assets.IMPAIR, m("companyCode", "1000", "asset", a.number(), "eventDate", "2026-07-02", "adjustment", "IMPAIRMENT_REVERSAL", "targetCarrying", 1_000_000L, "currency", "INR"));
        Doc rp = e.act(FiW3Assets.IMPAIR, rev.number(), "post", Map.of());
        assertEquals(300_000L, Data.lng(rp.data(), "amount"), "the reversal cannot exceed the impairment");
        assertEquals(0L, Data.lng(e.assets_(a.number()).data(), "impairAccum"));
    }

    @Test void aRevaluationNetsAnIncreaseAgainstAnEarlierLossBeforeTheReserve() {
        FiW3Env e = env(); e.on(FiW3Assets.CFG_IMPAIR);
        Doc a = asset(e, "IT", "2026-04-10", 1_200_000);
        e.run("2026-06", "2026-06-30");   // carrying 900,000
        e.act(FiW3Assets.IMPAIR, e.doc(FiW3Assets.IMPAIR, m("companyCode", "1000", "asset", a.number(), "eventDate", "2026-07-01", "adjustment", "REVALUATION", "targetCarrying", 800_000L, "currency", "INR")).number(), "post", Map.of());
        assertEquals(100_000L, Data.lng(e.assets_(a.number()).data(), "revalLossPL"), "no surplus yet: the fall goes to profit or loss");
        e.act(FiW3Assets.IMPAIR, e.doc(FiW3Assets.IMPAIR, m("companyCode", "1000", "asset", a.number(), "eventDate", "2026-07-02", "adjustment", "REVALUATION", "targetCarrying", 1_000_000L, "currency", "INR")).number(), "post", Map.of());
        Doc after = e.assets_(a.number());
        assertEquals(0L, Data.lng(after.data(), "revalLossPL"), "the first 100,000 of the increase reverses the loss");
        assertEquals(100_000L, Data.lng(after.data(), "revalSurplus"), "the rest goes to the reserve");
        assertEquals(-100_000L, bal(e, "320300"));
        assertEquals(0L, e.ledgerNet.getAsLong());
    }

    // ---- FI-107 --------------------------------------------------------------------------------------------------------------

    @Test void theTaxBlockWorkingsAreRefusedUnsignedAndComputedFromTheConfiguredRules() {
        FiW3Env e = env(); e.on(FiW3Assets.CFG_TAXBLOCK);
        asset(e, "IT", "2026-04-10", 1_000_000);      // used 355 days in the year
        asset(e, "IT", "2027-01-20", 400_000);        // used 70 days: short use
        e.p.config().values.put("fi.asset.allow_unsigned_rates", false);
        e.ref(FiW3Assets.TAX_BLOCK, "BLK1", m("name", "Computers", "companyCode", "1000", "assetClasses", "IT", "rateBp", 4000L, "shortUseDays", 180L, "shortUseFactorBp", 5000L, "additionalDepBp", 2000L, "additionalShortFactorBp", 5000L));
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.taxBlock.compute("1000", "BLK1", 2026)).getMessage().contains("not signed off"));
        e.p.config().values.put("fi.asset.allow_unsigned_rates", true);
        Map<String, Object> w = e.taxBlock.compute("1000", "BLK1", 2026);
        assertEquals(1_000_000L, w.get("additionsFull"));
        assertEquals(400_000L, w.get("additionsShortUse"));
        // block rate 40%: 1,000,000 x 40% + 400,000 x 40% x 50% = 400,000 + 80,000; additional 20% of 1,000,000 + 20% x 50% of 400,000 = 200,000 + 40,000
        assertEquals(480_000L, w.get("depreciation"));
        assertEquals(240_000L, w.get("additionalDepreciation"));
        assertEquals(1_400_000L - 480_000L - 240_000L, w.get("closing"));
        e.taxBlock.commit("1000", "BLK1", 2026, "t");
        assertThrows(PlatformException.Conflict.class, () -> e.taxBlock.commit("1000", "BLK1", 2026, "t"));
        Map<String, Object> next = e.taxBlock.compute("1000", "BLK1", 2027);
        assertEquals(680_000L, next.get("opening"), "the closing value is the next year's opening");
    }

    @Test void salesAboveTheBlockGiveACapitalGainAndNoDepreciation() {
        FiW3Env e = env(); e.on(FiW3Assets.CFG_TAXBLOCK); e.on(FiW3Assets.CFG_RETIRE);
        Doc a = asset(e, "IT", "2026-04-10", 100_000);
        e.ref(FiW3Assets.TAX_BLOCK, "BLK1", m("name", "Computers", "companyCode", "1000", "assetClasses", "IT", "rateBp", 4000L));
        e.run("2026-06", "2026-06-30"); e.run("2026-07", "2026-07-31");
        e.act(FiW3Assets.RETIRE, e.doc(FiW3Assets.RETIRE, m("companyCode", "1000", "asset", a.number(), "retirementDate", "2026-08-10", "retirementType", "SALE", "percentBp", 10_000L, "proceeds", 130_000L, "currency", "INR")).number(), "post", Map.of());
        Map<String, Object> w = e.taxBlock.compute("1000", "BLK1", 2026);
        assertEquals(30_000L, w.get("capitalGain"));
        assertEquals(0L, w.get("depreciation"));
        assertEquals(0L, w.get("closing"));
    }

    // ---- FI-117 --------------------------------------------------------------------------------------------------------------

    @Test void aLeaseCreatesTheLiabilityTheAssetAndAScheduleThatEndsAtZero() {
        FiW3Env e = env();
        e.ref(FiW3Assets.LEASE_RATE, "IBR1", m("name", "Office, 3 years", "annualRateBp", 1200L));
        Doc l = e.doc(FiW3Assets.LEASE, m("companyCode", "1000", "description", "Office floor", "lessor", "Landlord", "commencementDate", "2026-04-01", "termMonths", 12L, "frequency", "MONTHLY", "timing", "ARREARS",
                "paymentAmount", 100_000L, "rateCode", "IBR1", "initialDirectCosts", 5_000L, "rouClass", "ROU", "currency", "INR"));
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.act(FiW3Assets.LEASE, l.number(), "commence", Map.of())).getMessage().contains("switched off"));
        e.on(FiW3Assets.CFG_LEASE);
        Doc c = e.act(FiW3Assets.LEASE, l.number(), "commence", Map.of());
        long liability = Data.lng(c.data(), "initialLiability");
        assertTrue(liability > 1_100_000L && liability < 1_200_000L, "present value of 12 x 100,000 at 12% a year is about 1,125,507: " + liability);
        assertEquals(liability, -bal(e, "210300"));
        assertEquals(liability + 5_000L, bal(e, "110600"));
        List<Map<String, Object>> sched = Data.lines(Map.of("lines", c.data().get("schedule")));
        assertEquals(12, sched.size());
        assertEquals(0L, Data.lng(sched.get(11), "closing"));
        long interest = sched.stream().mapToLong(r -> Data.lng(r, "interest")).sum();
        assertEquals(1_200_000L, liability + interest, "interest is the total payments less the liability");
        assertThrows(PlatformException.Invalid.class, () -> e.act(FiW3Assets.LEASE, l.number(), "pay", m("payment", 2L, "postingDate", "2026-05-31")), "payments in order");
        long cash = bal(e, "160200");
        e.act(FiW3Assets.LEASE, l.number(), "pay", m("payment", 1L, "postingDate", "2026-04-30"));
        assertEquals(cash - 100_000L, bal(e, "160200"));
        assertEquals(Data.lng(sched.get(0), "interest"), bal(e, "530200"));
        Doc now = e.find(FiW3Assets.LEASE, l.number());
        assertEquals(Data.lng(sched.get(0), "closing"), Data.lng(now.data(), "liability"));
        for (int k = 2; k <= 12; k++) e.act(FiW3Assets.LEASE, l.number(), "pay", m("payment", (long) k, "postingDate", LocalDate.parse("2026-04-01").plusMonths(k - 1).withDayOfMonth(LocalDate.parse("2026-04-01").plusMonths(k - 1).lengthOfMonth()).toString()));
        assertEquals(0L, bal(e, "210300"), "the liability is fully paid down");
        assertEquals("ENDED", e.act(FiW3Assets.LEASE, l.number(), "end", Map.of()).status());
    }

    @Test void remeasurementAdjustsTheLiabilityAndTheRightOfUseAsset() {
        FiW3Env e = env(); e.on(FiW3Assets.CFG_LEASE);
        e.ref(FiW3Assets.LEASE_RATE, "IBR1", m("name", "Office", "annualRateBp", 1200L));
        Doc l = e.doc(FiW3Assets.LEASE, m("companyCode", "1000", "description", "Office floor", "commencementDate", "2026-04-01", "termMonths", 12L, "frequency", "MONTHLY", "timing", "ARREARS", "paymentAmount", 100_000L, "rateCode", "IBR1", "rouClass", "ROU", "currency", "INR"));
        Doc c = e.act(FiW3Assets.LEASE, l.number(), "commence", Map.of());
        e.act(FiW3Assets.LEASE, l.number(), "pay", m("payment", 1L, "postingDate", "2026-04-30"));
        Doc before = e.find(FiW3Assets.LEASE, l.number());
        long carrying = Data.lng(before.data(), "liability");
        Doc r = e.act(FiW3Assets.LEASE, l.number(), "remeasure", m("effectiveDate", "2026-05-01", "newPaymentAmount", 120_000L, "reason", "Rent revision"));
        long after = Data.lng(r.data(), "liability");
        assertTrue(after > carrying, "a higher payment raises the liability");
        assertEquals(after, -bal(e, "210300"));
        assertEquals(0L, Data.lng(Data.lines(Map.of("lines", r.data().get("schedule"))).get(11), "closing"));
        assertThrows(PlatformException.Invalid.class, () -> e.act(FiW3Assets.LEASE, l.number(), "remeasure", m("effectiveDate", "2026-05-01", "newTermMonths", 6L, "reason", "x")), "a term change needs the rate at the effective date");
        assertEquals(0L, e.ledgerNet.getAsLong());
        assertNotNull(c);
    }

    // ---- switches off: the ledger is untouched ----------------------------------------------------------------------------

    @Test void withEverySwitchOffNothingIsPostedAndTheChainIsUnchanged() {
        FiW3Env e = env();
        Doc a = asset(e, "IT", "2026-04-10", 1_200_000);
        String head = e.ledgerHead.get();
        List<String> chain = e.ledgerChain.get();
        Doc c = e.doc(FiW3Assets.AUC, m("companyCode", "1000", "description", "x", "openedOn", "2026-05-01", "currency", "INR"));
        assertThrows(PlatformException.Conflict.class, () -> e.act(FiW3Assets.AUC, c.number(), "open", Map.of()));
        assertThrows(PlatformException.Conflict.class, () -> e.act(FiW3Assets.RETIRE, e.doc(FiW3Assets.RETIRE, m("companyCode", "1000", "asset", a.number(), "retirementDate", "2026-07-01", "retirementType", "SALE", "percentBp", 100L, "proceeds", 1L, "currency", "INR")).number(), "post", Map.of()));
        assertThrows(PlatformException.Conflict.class, () -> e.act(FiW3Assets.IMPAIR, e.doc(FiW3Assets.IMPAIR, m("companyCode", "1000", "asset", a.number(), "eventDate", "2026-07-01", "adjustment", "REVALUATION", "targetCarrying", 1L, "currency", "INR")).number(), "post", Map.of()));
        assertThrows(PlatformException.Conflict.class, () -> e.taxBlock.compute("1000", "NONE", 2026));
        assertEquals(head, e.ledgerHead.get());
        assertEquals(chain, e.ledgerChain.get());
        assertFalse(e.areas == null);
    }
}
