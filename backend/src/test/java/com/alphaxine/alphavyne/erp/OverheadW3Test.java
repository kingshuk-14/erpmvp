package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoOverhead;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW3;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** CO-021 overhead costing on orders and cost centres, PS-024 surcharge on project cost: a true-up to a date, multi-level, reversible, Controlling only, off by default. */
class OverheadW3Test {
    static CoPsW3Env env() {
        CoPsW3Env e = CoPsW3Env.inMemory();
        for (String c : new String[] {"CC-ORD", "CC-OH", "CC-PRJ", "CC-SVC"}) e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change(c, true, Map.of("name", c, "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
        return e;
    }

    static void rule(CoPsW3Env e, String code, String type, long seq, String base, long bp, String debit, String extraKey, String extra) {
        Map<String, Object> d = m("name", code, "objectType", type, "sequence", seq, "rateBp", bp, "debitElement", debit, "creditElement", "OH_ABSORBED", "creditCostCentre", "CC-OH", "validFrom", "2026-04-01");
        if (base != null) d.put("baseElements", base);
        if (extraKey != null) d.put(extraKey, extra);
        e.refs.create("co", CoOverhead.RULE, new Change(code, true, d), e.user);
    }

    static Doc order(CoPsW3Env e) {
        Doc o = e.create("co", CoDocTypes.INTORDER, m("name", "Campaign", "orderType", "CAMPAIGN", "companyCode", "1000", "currency", "INR", "budget", 100_000_000L, "costCentre", "CC-ORD", "receiverCostCentre", "CC-ORD", "validFrom", "2026-04-01"), null);
        return e.engine.transition("co", CoDocTypes.INTORDER, o.number(), "release", Map.of(), e.user);
    }

    static long cc(CoPsW3Env e, String cc) { return Data.lng(((ErpEnv) e).costing.actuals("1000", null, null, cc), "total"); }

    @Test void orderOverheadIsATrueUpMultiLevelReversibleAndLeavesTheLedgerAlone() {
        CoPsW3Env e = env();
        Doc o = order(e);
        e.create("co", CoDocTypes.ACTUAL, m("costCentre", "CC-ORD", "companyCode", "1000", "postingDate", "2026-11-05", "costElement", "Material", "amount", 1_000_001L, "currency", "INR", "internalOrder", o.number()), null);
        rule(e, "OH1", "ORDER", 1, null, 1_000L, "OH_MAT", null, null);                  // 10 percent of everything
        assertThrows(PlatformException.class, () -> rule(e, "OH2", "ORDER", 1, "OH_MAT", 500L, "OH_2", null, null), "a base that takes the element of a rule of the same sequence is circular");
        rule(e, "OH2", "ORDER", 2, "OH_MAT,Material", 500L, "OH_2", null, null);         // 5 percent of material and of the first overhead
        String head = e.ledgerHead.get();
        Map<String, Object> pv = e.ohService.calculate("1000", "ORDER", null, java.time.LocalDate.parse("2026-11-30"));
        assertEquals(155_000L, Data.lng(pv, "total"), "100000.1 -> 100000; (1000001+100000)*5% = 55000.05 -> 55000");
        Doc run = e.create("co", CoOverhead.RUN, m("companyCode", "1000", "objectType", "ORDER", "postingDate", "2026-11-30", "currency", "INR"), null);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.engine.transition("co", CoOverhead.RUN, run.number(), "post", Map.of(), e.user)).getMessage().contains(CoOverhead.CFG_ENABLED));
        assertEquals(1_000_001L, cc(e, "CC-ORD"));
        e.p.config().values.put(CoOverhead.CFG_ENABLED, true);
        Doc posted = e.engine.transition("co", CoOverhead.RUN, run.number(), "post", Map.of(), e.user);
        assertEquals("POSTED", posted.status());
        assertEquals(1_000_001L + 155_000L, cc(e, "CC-ORD"));
        assertEquals(-155_000L, cc(e, "CC-OH"), "the absorbing cost centre is credited");
        assertEquals(head, e.ledgerHead.get(), "Controlling only: the ledger is untouched");
        Doc second = e.create("co", CoOverhead.RUN, m("companyCode", "1000", "objectType", "ORDER", "postingDate", "2026-11-30", "currency", "INR"), null);
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("co", CoOverhead.RUN, second.number(), "post", Map.of(), e.user), "nothing left to charge: never doubled");
        e.create("co", CoDocTypes.ACTUAL, m("costCentre", "CC-ORD", "companyCode", "1000", "postingDate", "2026-12-02", "costElement", "Material", "amount", 500_000L, "currency", "INR", "internalOrder", o.number()), null);
        Doc late = e.create("co", CoOverhead.RUN, m("companyCode", "1000", "objectType", "ORDER", "postingDate", "2026-12-31", "currency", "INR"), null);
        late = e.engine.transition("co", CoOverhead.RUN, late.number(), "post", Map.of(), e.user);
        assertEquals(50_000L + 25_000L + 2_500L + 0L, Data.lng(late.data(), "total") - 0L, "late cost: 10% of 500000 plus 5% of (500000+50000)");
        e.engine.transition("co", CoOverhead.RUN, late.number(), "reverse", m("reason", "Wrong"), e.user);
        assertEquals(1_000_001L + 155_000L + 500_000L, cc(e, "CC-ORD"), "only the late run is undone");
        assertEquals(-155_000L, cc(e, "CC-OH"));
        assertEquals(head, e.ledgerHead.get());
    }

    @Test void aRuleIsValidatedAndCostCentreRulesChargeTheCostCentre() {
        CoPsW3Env e = env();
        assertThrows(PlatformException.class, () -> rule(e, "X1", "COST_CENTRE", 1, null, 100L, "OH_X", null, null), "needs the cost centre");
        assertThrows(PlatformException.class, () -> rule(e, "X2", "ORDER", 1, null, 100L, "OH_ABSORBED", null, null), "debit and credit element differ");
        assertThrows(PlatformException.class, () -> rule(e, "X3", "ORDER", 1, null, 100L, "OH_X", "orderType", "OTHER"));
        rule(e, "S1", "COST_CENTRE", 1, "Rent", 2_000L, "OH_SVC", "costCentre", "CC-SVC");
        e.p.config().values.put(CoOverhead.CFG_ENABLED, true);
        e.create("co", CoDocTypes.ACTUAL, m("costCentre", "CC-SVC", "companyCode", "1000", "postingDate", "2026-11-05", "costElement", "Rent", "amount", 300_000L, "currency", "INR"), null);
        Doc run = e.create("co", CoOverhead.RUN, m("companyCode", "1000", "objectType", "COST_CENTRE", "postingDate", "2026-11-30", "currency", "INR"), null);
        e.engine.transition("co", CoOverhead.RUN, run.number(), "post", Map.of(), e.user);
        assertEquals(360_000L, cc(e, "CC-SVC"));
        assertEquals(-60_000L, cc(e, "CC-OH"));
    }

    @Test void projectCostIsSurchargedPerLeafElementAndFollowsTheProject() {
        PsSettlementW3Test.Fix f = new PsSettlementW3Test.Fix();
        CoPsW3Env e = f.e;
        e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-OH", true, Map.of("name", "OH", "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
        rule(e, "P1", "PROJECT", 1, "Labour", 1_500L, "OH_PRJ", null, null);
        f.cost("1.1", 1_000_000L, "2026-11-10", "Labour");
        f.cost("1.2", 200_000L, "2026-11-12", "Travel");
        Doc run = e.create("ps", PsW3.OVERHEAD, m("companyCode", "1000", "project", f.prj.number(), "postingDate", "2026-11-30"), null);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.engine.transition("ps", PsW3.OVERHEAD, run.number(), "post", Map.of(), e.user)).getMessage().contains("co.overhead.enabled"));
        e.p.config().values.put(CoOverhead.CFG_ENABLED, true);
        String head = e.ledgerHead.get();
        Doc ok = e.engine.transition("ps", PsW3.OVERHEAD, run.number(), "post", Map.of(), e.user);
        assertEquals(150_000L, Data.lng(ok.data(), "total"));
        assertEquals(1_350_000L, f.cc("CC-PRJ"), "the project cost centre carries the overhead");
        assertEquals(-150_000L, f.cc("CC-OH"));
        assertEquals(head, e.ledgerHead.get());
        Doc again = e.create("ps", PsW3.OVERHEAD, m("companyCode", "1000", "project", f.prj.number(), "postingDate", "2026-11-30"), null);
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("ps", PsW3.OVERHEAD, again.number(), "post", Map.of(), e.user));
        e.engine.transition("ps", PsW3.OVERHEAD, run.number(), "reverse", m("reason", "Rate wrong"), e.user);
        assertEquals(1_200_000L, f.cc("CC-PRJ"));
        assertEquals(0L, f.cc("CC-OH"));
        Doc third = e.create("ps", PsW3.OVERHEAD, m("companyCode", "1000", "project", f.prj.number(), "postingDate", "2026-11-30"), null);
        assertEquals(150_000L, Data.lng(e.engine.transition("ps", PsW3.OVERHEAD, third.number(), "post", Map.of(), e.user).data(), "total"), "after a reversal the cost is charged again");
    }

    @Test void aCostEstimateIsSplitIntoComponentsWithProductOverheadAndTheEstimateIsUnchanged() {
        CoPsW3Env e = env();
        Map<String, Object> d = m("material", "FG-1", "plant", "P1", "companyCode", "1000", "costingDate", "2026-11-01", "currency", "INR", "materialUnit", 1_000L, "activityUnit", 400L, "totalUnit", 1_400L);
        e.p.records().of("co").insert(new Doc(0, CoDocTypes.ESTIMATE, "EST-1", "1000", "RELEASED", null, java.time.LocalDate.parse("2026-11-01"), "INR", 1_400L, d, "t", java.time.Instant.now(), "t", java.time.Instant.now(), 0));
        rule(e, "MOH", "PRODUCT", 1, "MATERIAL", 1_000L, "OH_MAT", null, null);
        rule(e, "AOH", "PRODUCT", 2, "ACTIVITY,OH_MAT", 500L, "OH_ACT", null, null);
        assertThrows(PlatformException.class, () -> rule(e, "BAD", "PRODUCT", 3, "Salaries", 500L, "OH_BAD", null, null), "a product rule takes material, activity or another product rule's element");
        Map<String, Object> c = e.ohService.components("EST-1", null);
        assertEquals(100L + 25L, Data.lng(c, "overheadUnit"), "10% of 1000, then 5% of (400 + 100) = 25");
        assertEquals(1_400L, Data.lng(c, "totalUnit"));
        assertEquals(1_525L, Data.lng(c, "totalUnitWithOverhead"));
        assertEquals(4, ((java.util.List<?>) c.get("components")).size());
        Map<String, Object> pv = e.ohService.calculate("1000", "ORDER", null, java.time.LocalDate.parse("2026-11-30"));
        assertEquals(0L, Data.lng(pv, "rules"), "product rules never charge an order");
    }
}
