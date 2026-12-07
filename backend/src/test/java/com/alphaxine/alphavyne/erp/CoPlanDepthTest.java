package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** CO-005 forecast versions, top-down planning, CSV exchange and the approval chain; CO-008 profit-centre variance and the monthly trend (in-memory real services, hand-computed figures). */
class CoPlanDepthTest {
    @SuppressWarnings("unchecked")
    static ErpEnv env() {
        ErpEnv e = ErpEnv.inMemory();
        for (String[] c : new String[][] {{"CC-ASM", "PC-1"}, {"CC-ADM", "PC-1"}, {"CC-QA", "PC-2"}})
            e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change(c[0], true, Map.of("name", c[0], "activityRatePerHour", 0L, "profitCentre", c[1])), e.user);
        return e;
    }

    static Doc budget(ErpEnv e) {
        return e.create("co", CoDocTypes.PLAN, ErpEnv.m("name", "Budget 2027 (test)", "companyCode", "1000", "year", "2027", "planKind", "BUDGET", "currency", "INR"), List.of(
                ErpEnv.m("costCentre", "CC-ASM", "costElement", "Salaries", "fixed", 50_000L, "fromMonth", 1L, "toMonth", 12L), ErpEnv.m("costCentre", "CC-QA", "costElement", "Rent", "fixed", 10_000L, "fromMonth", 1L, "toMonth", 6L)));
    }

    @SuppressWarnings("unchecked")
    @Test void aForecastCanBeSavedAsAVersionThatSupersedesTheEarlierApprovedForecastAfterApproval() {
        ErpEnv e = env();
        Doc plan = budget(e);
        e.act("co", CoDocTypes.PLAN, plan.number(), "approve", e.user);
        e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", "CC-ASM", "companyCode", "1000", "postingDate", "2027-01-15", "costElement", "Salaries", "amount", 52_000L, "currency", "INR"), null);
        Map<String, Object> p = e.planning.forecastAsPlan("1000", plan.number(), "2027-02", null, null);
        Map<String, Object> header = (Map<String, Object>) p.get("header");
        assertEquals("FORECAST", header.get("planKind"));
        Doc f1 = e.create("co", CoDocTypes.PLAN, header, (List<Map<String, Object>>) p.get("lines"));
        // January is the posted actual 52,000, February to December the plan: 52,000 + 11 x 50,000 for salaries and 10,000 x 6 for rent (no January actual for rent: zero months are left out)
        assertEquals(52_000L + 11 * 50_000L + 5 * 10_000L, Data.lng(f1.data(), "total"), "rent Feb-Jun from the plan");
        assertEquals("DRAFT", f1.status());
        e.act("co", CoDocTypes.PLAN, f1.number(), "approve", e.user);
        assertEquals("APPROVED", e.engine.get("co", CoDocTypes.PLAN, plan.number(), e.user).status(), "a forecast does not supersede the budget");
        Doc f2 = e.create("co", CoDocTypes.PLAN, header, (List<Map<String, Object>>) p.get("lines"));
        e.act("co", CoDocTypes.PLAN, f2.number(), "approve", e.user);
        assertEquals("SUPERSEDED", e.engine.get("co", CoDocTypes.PLAN, f1.number(), e.user).status(), "the earlier approved forecast of the year is superseded");
        // net credits (an allocation out of a cost centre) are not plan lines: they are left out and their total is reported
        e.costing.record(new com.alphaxine.alphavyne.co.api.CostingApi.Actual("CC-ADM", "1000", java.time.LocalDate.parse("2027-01-20"), "ALLOCATION_OUT", -7_000L, "INR", "test", "allocation out"), "test");
        assertEquals(7_000L, ((Number) ((Map<String, Object>) e.planning.forecastAsPlan("1000", plan.number(), "2027-02", null, null).get("header")).get("omittedCredits")).longValue());
    }

    @Test void planApprovalFollowsAConfiguredChainAndIsImmediateWithoutOne() {
        ErpEnv e = env();
        Doc a = budget(e);
        assertEquals("APPROVED", e.act("co", CoDocTypes.PLAN, a.number(), "approve", e.user).status(), "no chain: immediate");
        e.chain("co.COPLAN", "co.coplan.approve");
        Doc b = e.create("co", CoDocTypes.PLAN, ErpEnv.m("name", "Budget v2", "companyCode", "1000", "year", "2027", "planKind", "BUDGET", "currency", "INR"), List.of(ErpEnv.m("costCentre", "CC-ASM", "costElement", "Salaries", "fixed", 1L, "fromMonth", 1L, "toMonth", 1L)));
        assertEquals("IN_APPROVAL", e.act("co", CoDocTypes.PLAN, b.number(), "approve", e.user).status(), "with a chain the version waits");
        assertEquals("APPROVED", e.approve("co", CoDocTypes.PLAN, b.number()).status());
        assertEquals("SUPERSEDED", e.engine.get("co", CoDocTypes.PLAN, a.number(), e.user).status());
    }

    @SuppressWarnings("unchecked")
    @Test void topDownSpreadsATotalByPriorYearActualEquallyOrByWeightsAndAddsUpExactly() {
        ErpEnv e = env();
        e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", "CC-ASM", "companyCode", "1000", "postingDate", "2026-05-10", "costElement", "Power", "amount", 30_000L, "currency", "INR"), null);
        e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", "CC-ADM", "companyCode", "1000", "postingDate", "2026-07-10", "costElement", "Power", "amount", 10_000L, "currency", "INR"), null);
        Map<String, Object> r = e.planning.topDown("1000", 2027, "Power", 100_001L, "PRIOR_YEAR", null, List.of("CC-ASM", "CC-ADM"), 1, 12);
        long sum = 0;
        for (Map<String, Object> l : (List<Map<String, Object>>) r.get("lines")) sum += Data.lng(l, "fixed") * (Data.lng(l, "toMonth") - Data.lng(l, "fromMonth") + 1);
        assertEquals(100_001L, sum, "the lines add up to the total exactly");
        Doc plan = e.create("co", CoDocTypes.PLAN, ErpEnv.m("name", "Top-down (test)", "companyCode", "1000", "year", "2027", "planKind", "BUDGET", "currency", "INR"), (List<Map<String, Object>>) r.get("lines"));
        long asm = 0;
        for (Map<String, Object> l : Data.lines(plan.data())) if ("CC-ASM".equals(l.get("costCentre"))) asm += Data.lng(l, "total");
        assertEquals(75_001L, asm, "3/4 of 100,001 by prior-year actual (30,000 : 10,000), the last cost centre takes the remainder");
        assertEquals("EQUAL", e.planning.topDown("1000", 2027, "Rent", 12_000L, "PRIOR_YEAR", null, List.of("CC-ASM", "CC-ADM"), 1, 12).get("basis"), "no history: falls back to equal");
        Map<String, Object> w = e.planning.topDown("1000", 2027, "Rent", 12_000L, "WEIGHTS", Map.of("CC-ASM", 1L, "CC-ADM", 3L), List.of("CC-ASM", "CC-ADM"), 1, 12);
        assertEquals(250L, Data.lng(((List<Map<String, Object>>) w.get("lines")).get(0), "fixed"), "1/4 of 12,000 over 12 months");
        assertThrows(PlatformException.Invalid.class, () -> e.planning.topDown("1000", 2027, "Rent", 0L, "EQUAL", null, List.of("CC-ASM"), 1, 12));
        assertThrows(PlatformException.Invalid.class, () -> e.planning.topDown("1000", 2027, "Rent", 10L, "WEIGHTS", Map.of(), List.of("CC-ASM"), 1, 12));
        assertThrows(PlatformException.Invalid.class, () -> e.planning.topDown("1000", 2027, "Rent", 10L, "EQUAL", null, List.of("CC-ASM"), 5, 3));
    }

    @Test void csvExportAndImportRoundTripAndReportEveryBadLine() {
        ErpEnv e = env();
        Doc plan = budget(e);
        String csv = e.planning.exportCsv(plan);
        assertTrue(csv.startsWith("costCentre,costElement,driver,driverQty,rate,fixed,fromMonth,toMonth\n"));
        assertTrue(csv.contains("CC-ASM,Salaries,,,,50000,1,12"));
        List<Map<String, Object>> back = e.planning.parseCsv(csv);
        Doc again = e.create("co", CoDocTypes.PLAN, ErpEnv.m("name", "Imported (test)", "companyCode", "1000", "year", "2027", "planKind", "BUDGET", "currency", "INR"), back);
        assertEquals(Data.lng(plan.data(), "total"), Data.lng(again.data(), "total"));
        PlatformException.Invalid bad = assertThrows(PlatformException.Invalid.class, () -> e.planning.parseCsv("costCentre,costElement,driver,driverQty,rate,fixed,fromMonth,toMonth\nCC-ASM,Rent,,,,12.5,1,12\nCC-ASM,Rent,,,,1\n"));
        assertEquals(2, bad.errors().size());
        assertThrows(PlatformException.Invalid.class, () -> e.planning.parseCsv("wrong header\n"));
        assertEquals("Rent, \"quoted\"", e.planning.parseCsv("costCentre,costElement,driver,driverQty,rate,fixed,fromMonth,toMonth\nCC-ASM,\"Rent, \"\"quoted\"\"\",,,,5,1,1\n").get(0).get("costElement"));
    }

    @SuppressWarnings("unchecked")
    @Test void varianceShowsProfitCentresAndAMonthlyTrendWithCumulativeFigures() {
        ErpEnv e = env();
        Doc plan = budget(e);
        e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", "CC-ASM", "companyCode", "1000", "postingDate", "2027-01-15", "costElement", "Salaries", "amount", 55_000L, "currency", "INR"), null);
        e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", "CC-QA", "companyCode", "1000", "postingDate", "2027-01-20", "costElement", "Rent", "amount", 14_000L, "currency", "INR"), null);
        e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", "CC-ASM", "companyCode", "1000", "postingDate", "2027-02-15", "costElement", "Salaries", "amount", 50_000L, "currency", "INR"), null);
        Map<String, Object> v = e.planning.variance("1000", plan.number(), "2027-01", "2027-01", null);
        Map<String, Object> pc1 = ((List<Map<String, Object>>) v.get("profitCentres")).stream().filter(r -> r.get("profitCentre").equals("PC-1")).findFirst().orElseThrow(), pc2 = ((List<Map<String, Object>>) v.get("profitCentres")).stream().filter(r -> r.get("profitCentre").equals("PC-2")).findFirst().orElseThrow();
        assertEquals(50_000L, Data.lng(pc1, "budget")); assertEquals(55_000L, Data.lng(pc1, "actual")); assertEquals(1_000L, Data.lng(pc1, "variancePct")); assertEquals("AMBER", pc1.get("status"), "10 % over, amber above 5 %, red above 10 %");
        assertEquals(10_000L, Data.lng(pc2, "budget")); assertEquals(14_000L, Data.lng(pc2, "actual")); assertEquals("RED", pc2.get("status"), "40 % over");
        List<Map<String, Object>> trend = (List<Map<String, Object>>) v.get("trend");
        assertEquals(12, trend.size());
        assertEquals(60_000L, Data.lng(trend.get(0), "budget")); assertEquals(69_000L, Data.lng(trend.get(0), "actual"));
        assertEquals(120_000L, Data.lng(trend.get(1), "cumulativeBudget")); assertEquals(119_000L, Data.lng(trend.get(1), "cumulativeActual"));
        Map<String, Object> onlyAsm = e.planning.variance("1000", plan.number(), "2027-01", "2027-12", "CC-ASM");
        assertEquals(55_000L, Data.lng(((List<Map<String, Object>>) onlyAsm.get("trend")).get(0), "actual"), "the trend follows the cost centre filter");
    }
}
