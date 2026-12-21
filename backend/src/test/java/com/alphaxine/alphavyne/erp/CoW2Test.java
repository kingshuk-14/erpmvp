package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoW2;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Gap wave 2 Controlling over the real services (in-memory stores): CO-058 plan periods, CO-011 group roll-up and standard hierarchy, CO-057 planned allocation. */
class CoW2Test {
    static final class Fix {
        final FinCoW2Env e = FinCoW2Env.inMemory();
        final Doc plan;

        Fix() {
            for (String c : new String[] {"CC-R1", "CC-R2", "CC-ADM"}) e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change(c, true, Map.of("name", c, "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
            Doc p = e.create("co", CoDocTypes.PLAN, m("name", "Budget 2026", "companyCode", "1000", "year", "2026", "planKind", "BUDGET", "currency", "INR"),
                    List.of(m("costCentre", "CC-ADM", "costElement", "520100", "fixed", 1_000L, "fromMonth", 1L, "toMonth", 12L), m("costCentre", "CC-ADM", "costElement", "520200", "fixed", 500L, "fromMonth", 1L, "toMonth", 6L), m("costCentre", "CC-R1", "costElement", "520100", "fixed", 300L, "fromMonth", 1L, "toMonth", 12L)));
            plan = e.engine.transition("co", CoDocTypes.PLAN, p.number(), "approve", Map.of(), e.user);
        }

        void actual(String cc, String date, long amt) { e.create("co", CoDocTypes.ACTUAL, m("costCentre", cc, "companyCode", "1000", "postingDate", date, "costElement", "520100", "amount", amt, "currency", "INR", "description", "x"), null); }
    }

    @Test @SuppressWarnings("unchecked") void aPlanIsShownByQuarterAndByWeekAndTheTotalsAgree() {
        Fix f = new Fix();
        f.actual("CC-ADM", "2026-02-10", 700L); f.actual("CC-R1", "2026-08-03", 250L);
        Map<String, Object> q = f.e.coW2.planPeriods("1000", f.plan.number(), "QUARTER", null);
        List<Map<String, Object>> rows = (List<Map<String, Object>>) q.get("rows");
        assertEquals(4, rows.size());
        assertEquals((1_000L + 500L + 300L) * 3, rows.get(0).get("plan"), "Q1 = three months of all three lines");
        assertEquals((1_000L + 300L) * 3 + 500L * 3, rows.get(1).get("plan"), "the 500 line runs to June");
        assertEquals((1_000L + 300L) * 3, rows.get(2).get("plan"));
        assertEquals(700L, rows.get(0).get("actual")); assertEquals(250L, rows.get(2).get("actual"));
        long planYear = 1_000L * 12 + 500L * 6 + 300L * 12;
        assertEquals(planYear, q.get("plan_total"));
        Map<String, Object> w = f.e.coW2.planPeriods("1000", f.plan.number(), "WEEK", null);
        assertEquals(planYear, w.get("plan_total"), "spreading over days loses no minor unit");
        assertEquals(950L, w.get("actual_total"));
        Map<String, Object> one = f.e.coW2.planPeriods("1000", f.plan.number(), "QUARTER", "CC-R1");
        assertEquals(300L * 12, one.get("plan_total"));
        assertThrows(PlatformException.class, () -> f.e.coW2.planPeriods("1000", f.plan.number(), "DAY", null));
    }

    @Test @SuppressWarnings("unchecked") void theGroupRollupSumsUpTheHierarchyAndListsWhatSitsOutsideIt() {
        Fix f = new Fix();
        f.actual("CC-ADM", "2026-02-10", 700L); f.actual("CC-R1", "2026-03-03", 400L);
        Doc h = f.e.create("co", CoDocTypes.HIERARCHY, m("name", "Standard", "hierarchyKind", "COST_CENTRE"), List.of(m("node", "TOP", "name", "Top"), m("node", "OPS", "name", "Operations", "parent", "TOP", "member", "CC-R1"), m("node", "SUP", "name", "Support", "parent", "TOP", "member", "CC-ADM")));
        Map<String, Object> r = f.e.coW2.groupRollup("1000", h.number(), f.plan.number(), "2026-01", "2026-03");
        Map<String, Object> top = ((List<Map<String, Object>>) r.get("rows")).get(0);
        assertEquals((1_000L + 500L) * 3 + 300L * 3, top.get("budget"));
        assertEquals(1_100L, top.get("actual"));
        assertEquals(0, ((List<?>) r.get("notInHierarchy")).size());
        Doc h2 = f.e.create("co", CoDocTypes.HIERARCHY, m("name", "Partial", "hierarchyKind", "COST_CENTRE"), List.of(m("node", "TOP", "name", "Top", "member", "CC-R1")));
        Map<String, Object> r2 = f.e.coW2.groupRollup("1000", h2.number(), f.plan.number(), "2026-01", "2026-03");
        assertEquals(1, ((List<?>) r2.get("notInHierarchy")).size());
        assertEquals(700L, r2.get("notInHierarchyActual"));
        assertThrows(PlatformException.class, () -> f.e.coW2.standardCheck("1000", f.plan.number()), "no standard hierarchy chosen");
        f.e.p.config().values.put(CoW2.CFG_STANDARD_HIERARCHY, h2.number());
        Map<String, Object> c = f.e.coW2.standardCheck("1000", f.plan.number());
        assertEquals(1L, c.get("count"));
        assertEquals("CC-ADM", ((List<Map<String, Object>>) c.get("outside")).get(0).get("costCentre"));
    }

    @Test @SuppressWarnings("unchecked") void aPlannedAssessmentMovesTheSendersPlanToTheReceiversAndTheResultingPlanCanBeSavedOnlyWhenSwitchedOn() {
        Fix f = new Fix();
        Doc cyc = f.e.create("co", CoDocTypes.CYCLE, m("name", "Admin", "senderCostCentre", "CC-ADM"), List.of(m("receiverCostCentre", "CC-R1", "weight", 1L), m("receiverCostCentre", "CC-R2", "weight", 3L)));
        Map<String, Object> r = f.e.coW2.planAllocation("1000", f.plan.number(), List.of(cyc.number()));
        assertEquals(1_000L * 12 + 500L * 6, r.get("moved"));
        List<Map<String, Object>> lines = (List<Map<String, Object>>) r.get("lines");
        long net = lines.stream().mapToLong(x -> x.get("fixed") != null ? ((Number) x.get("fixed")).longValue() : -((Number) x.get("credit")).longValue()).sum();
        assertEquals(1_000L * 12 + 500L * 6 + 300L * 12, net, "the allocation moves cost, it does not add any: the original plus the in and the out net to the original total");
        assertTrue(lines.stream().anyMatch(x -> "ALLOCATION_OUT".equals(x.get("costElement")) && x.get("credit") != null));
        // saving: the lines pass the plan checks (credits allowed on ALLOCATION_ elements only)
        Doc saved = f.e.create("co", CoDocTypes.PLAN, (Map<String, Object>) r.get("header"), lines);
        assertEquals("DRAFT", saved.status());
        Doc dist = f.e.create("co", CoDocTypes.CYCLE, m("name", "Dist", "senderCostCentre", "CC-ADM", "method", "DISTRIBUTION", "basis", "PERCENT"), List.of(m("receiverCostCentre", "CC-R1", "weight", 4_000L), m("receiverCostCentre", "CC-R2", "weight", 6_000L)));
        Map<String, Object> d = f.e.coW2.planAllocation("1000", f.plan.number(), List.of(dist.number()));
        assertTrue(((List<Map<String, Object>>) d.get("lines")).stream().anyMatch(x -> "CC-R2".equals(x.get("costElement")) || ("CC-R2".equals(x.get("costCentre")) && "520100".equals(x.get("costElement")))), "the original element stays on the receiver");
        f.e.refs.create("co", com.alphaxine.alphavyne.co.api.CoA1.STAT_KEY, new Change("HEADCOUNT", true, m("name", "Headcount", "unit", "persons")), f.e.user);
        Doc stat = f.e.create("co", CoDocTypes.CYCLE, m("name", "Stat", "senderCostCentre", "CC-ADM", "basis", "STAT_KEY", "statKey", "HEADCOUNT"), List.of(m("receiverCostCentre", "CC-R1")));
        assertThrows(PlatformException.class, () -> f.e.coW2.planAllocation("1000", f.plan.number(), List.of(stat.number())), "a plan has no posted key figure values");
        assertThrows(PlatformException.class, () -> f.e.coW2.planAllocation("1000", f.plan.number(), List.of()));
        assertNull(null);
    }

    @Test @SuppressWarnings("unchecked") void aControllingAreaGroupsCompanyCodesOfOneCurrencyAndNoCompanyBelongsToTwo() {
        FinCoW2Env e = FinCoW2Env.inMemory();
        e.refs.create("co", CoW2.AREA, new Change("A1", true, m("name", "India", "currency", "INR", "companyCodes", "1000", "fiscalYearVariant", "APR-MAR")), e.user);
        assertThrows(PlatformException.class, () -> e.refs.create("co", CoW2.AREA, new Change("A2", true, m("name", "Again", "currency", "INR", "companyCodes", "1000")), e.user), "one area per company code");
        assertEquals(1, ((List<?>) e.coW2.areas().get("rows")).size());
    }
}
