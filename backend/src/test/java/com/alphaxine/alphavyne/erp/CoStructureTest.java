package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** CO-001 flexible hierarchies and distribution cycles, CO-006 activity-based costing, over the real services (in-memory stores). */
class CoStructureTest {
    static final LocalDate FROM = LocalDate.parse("2026-11-01"), TO = LocalDate.parse("2026-11-30");

    static ErpEnv env() {
        ErpEnv e = ErpEnv.inMemory();
        for (String[] cc : new String[][] {{"CC-ADM", "PC-1"}, {"CC-QA", "PC-1"}, {"CC-R1", "PC-2"}, {"CC-R2", "PC-2"}, {"CC-R3", "PC-3"}})
            e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change(cc[0], true, Map.of("name", cc[0], "activityRatePerHour", 0L, "profitCentre", cc[1])), e.user);
        return e;
    }

    static void post(ErpEnv e, String cc, String element, long amount) {
        e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", cc, "companyCode", "1000", "postingDate", "2026-11-10", "costElement", element, "amount", amount, "currency", "INR"), null);
    }

    static Map<String, Long> byCc(ErpEnv e) {
        Map<String, Long> m = new HashMap<>();
        for (Object o : (List<?>) e.costing.actuals("1000", FROM, TO, null).get("byCostCentre")) m.put((String) ((Map<?, ?>) o).get("costCentre"), ((Number) ((Map<?, ?>) o).get("amount")).longValue());
        return m;
    }

    static Map<String, Long> cells(ErpEnv e, String cc) {
        Map<String, Long> m = new HashMap<>();
        for (Object o : (List<?>) e.costing.actuals("1000", FROM, TO, cc).get("rows")) m.put((String) ((Map<?, ?>) o).get("costElement"), ((Number) ((Map<?, ?>) o).get("amount")).longValue());
        return m;
    }

    @Test void aDistributionCycleKeepsTheOriginalCostElementsWhereAnAssessmentFoldsThemIntoOne() {
        ErpEnv e = env();
        post(e, "CC-ADM", "SALARIES", 100_001L);
        post(e, "CC-ADM", "RENT", 40_000L);
        post(e, "CC-QA", "SALARIES", 60_000L);
        List<Map<String, Object>> rcv = List.of(ErpEnv.m("receiverCostCentre", "CC-R1", "weight", 3L), ErpEnv.m("receiverCostCentre", "CC-R2", "weight", 1L));
        Doc dist = e.create("co", CoDocTypes.CYCLE, ErpEnv.m("name", "Admin distribution (test)", "senderCostCentre", "CC-ADM", "method", "DISTRIBUTION"), rcv);
        Doc assess = e.create("co", CoDocTypes.CYCLE, ErpEnv.m("name", "QA assessment (test)", "senderCostCentre", "CC-QA"), List.of(ErpEnv.m("receiverCostCentre", "CC-R1", "weight", 1L), ErpEnv.m("receiverCostCentre", "CC-R2", "weight", 1L)));
        Doc r1 = e.create("co", CoDocTypes.RUN, ErpEnv.m("companyCode", "1000", "cycle", dist.number(), "period", "2026-11", "postingDate", "2026-11-30"), null);
        Doc done = e.act("co", CoDocTypes.RUN, r1.number(), "execute", e.user);
        assertEquals(140_001L, done.amount());
        Map<String, Long> r1cells = cells(e, "CC-R1"), r2cells = cells(e, "CC-R2");
        assertEquals(75_001L, (long) r1cells.get("SALARIES"), "3/4 of 100,001 rounded, the last receiver takes the remainder");
        assertEquals(25_000L, r2cells.get("SALARIES"));
        assertEquals(30_000L, r1cells.get("RENT"));
        assertEquals(10_000L, r2cells.get("RENT"));
        assertTrue(r1cells.get("ALLOCATION_IN") == null, "a distribution makes no secondary element");
        assertEquals(0L, byCc(e).get("CC-ADM"));
        Doc r2 = e.create("co", CoDocTypes.RUN, ErpEnv.m("companyCode", "1000", "cycle", assess.number(), "period", "2026-11", "postingDate", "2026-11-30"), null);
        e.act("co", CoDocTypes.RUN, r2.number(), "execute", e.user);
        assertEquals(30_000L, (long) cells(e, "CC-R1").get("ALLOCATION_IN"), "an assessment folds the cost into one secondary element");
        assertEquals(0L, byCc(e).get("CC-QA"));
        assertEquals(200_001L, byCc(e).values().stream().mapToLong(Long::longValue).sum(), "allocations only move cost");
        e.act("co", CoDocTypes.RUN, r1.number(), "reverse", e.user);
        assertEquals(100_001L, (long) cells(e, "CC-ADM").get("SALARIES"), "the reversal restores the sender");
        assertTrue(cells(e, "CC-R1").get("SALARIES") == null || cells(e, "CC-R1").get("SALARIES") == 0L);
    }

    @Test void hierarchiesRollUpCostAndProfitCentresAndAreValidated() {
        ErpEnv e = env();
        post(e, "CC-ADM", "RENT", 10_000L); post(e, "CC-R1", "RENT", 20_000L); post(e, "CC-R2", "RENT", 30_000L); post(e, "CC-R3", "RENT", 5_000L);
        Doc h = e.create("co", CoDocTypes.HIERARCHY, ErpEnv.m("name", "Standard hierarchy (test)", "hierarchyKind", "COST_CENTRE"),
                List.of(ErpEnv.m("node", "ALL", "name", "Company"), ErpEnv.m("node", "OVH", "name", "Overheads", "parent", "ALL", "member", "CC-ADM"), ErpEnv.m("node", "PRD", "name", "Production", "parent", "ALL"),
                        ErpEnv.m("node", "L1", "name", "Line 1", "parent", "PRD", "member", "CC-R1"), ErpEnv.m("node", "L2", "name", "Line 2", "parent", "PRD", "member", "CC-R2")));
        Map<String, Object> r = e.hierarchies.rollup(h, "1000", FROM, TO);
        Map<String, Long> total = new HashMap<>();
        for (Object o : (List<?>) r.get("rows")) total.put((String) ((Map<?, ?>) o).get("node"), ((Number) ((Map<?, ?>) o).get("total")).longValue());
        assertEquals(50_000L, total.get("PRD"));
        assertEquals(60_000L, total.get("ALL"));
        assertEquals(5_000L, ((Number) r.get("notInHierarchyTotal")).longValue(), "CC-R3 is not in the hierarchy and is reported on its own");
        assertEquals(65_000L, ((Number) r.get("total")).longValue(), "the roll-up reconciles to the actuals report");
        // a second, different view of the same cost centres: profit centres
        Doc p = e.create("co", CoDocTypes.HIERARCHY, ErpEnv.m("name", "Profit centres (test)", "hierarchyKind", "PROFIT_CENTRE"),
                List.of(ErpEnv.m("node", "G", "name", "Group"), ErpEnv.m("node", "N", "name", "North", "parent", "G", "member", "PC-2")));
        Map<String, Object> pr = e.hierarchies.rollup(p, "1000", FROM, TO);
        assertEquals(50_000L, ((Number) ((Map<?, ?>) ((List<?>) pr.get("rows")).get(0)).get("total")).longValue());
        // validation
        assertThrows(PlatformException.Invalid.class, () -> e.create("co", CoDocTypes.HIERARCHY, ErpEnv.m("name", "Loop", "hierarchyKind", "COST_CENTRE"), List.of(ErpEnv.m("node", "A", "name", "A", "parent", "B"), ErpEnv.m("node", "B", "name", "B", "parent", "A"))), "a cycle");
        assertThrows(PlatformException.Invalid.class, () -> e.create("co", CoDocTypes.HIERARCHY, ErpEnv.m("name", "Orphan", "hierarchyKind", "COST_CENTRE"), List.of(ErpEnv.m("node", "A", "name", "A", "parent", "ZZ"))), "unknown parent");
        assertThrows(PlatformException.Invalid.class, () -> e.create("co", CoDocTypes.HIERARCHY, ErpEnv.m("name", "Twice", "hierarchyKind", "COST_CENTRE"), List.of(ErpEnv.m("node", "A", "name", "A", "member", "CC-R1"), ErpEnv.m("node", "B", "name", "B", "member", "CC-R1"))), "a member at two nodes");
    }

    @Test void activityBasedCostingChargesEachPoolByDriverQuantityAndReportsCostPerObject() {
        ErpEnv e = env();
        e.refs.create("co", CoDocTypes.ACTIVITY, new ReferenceService.Change("INSPECT", true, Map.of("name", "Inspection", "costCentre", "CC-QA", "driverUnit", "inspections")), e.user);
        e.refs.create("co", CoDocTypes.ACTIVITY, new ReferenceService.Change("SETUP", true, Map.of("name", "Set-up", "costCentre", "CC-ADM", "driverUnit", "set-ups")), e.user);
        post(e, "CC-QA", "SALARIES", 100_000L);
        post(e, "CC-ADM", "SALARIES", 50_000L);
        Map<String, Object> h = ErpEnv.m("companyCode", "1000", "period", "2026-11", "postingDate", "2026-11-30");
        assertThrows(PlatformException.Invalid.class, () -> e.create("co", CoDocTypes.ABCRUN, h, List.of(ErpEnv.m("activity", "NOPE", "costCentre", "CC-R1", "driverQty", 1L))), "unknown activity");
        assertThrows(PlatformException.Invalid.class, () -> e.create("co", CoDocTypes.ABCRUN, h, List.of(ErpEnv.m("activity", "INSPECT", "costCentre", "CC-QA", "driverQty", 1L))), "a pool cannot be charged with its own activity");
        assertThrows(PlatformException.Invalid.class, () -> e.create("co", CoDocTypes.ABCRUN, h, List.of(ErpEnv.m("activity", "INSPECT", "costCentre", "CC-R1", "driverQty", 0L))), "driver quantity must be positive");
        Doc run = e.create("co", CoDocTypes.ABCRUN, h, List.of(
                ErpEnv.m("activity", "INSPECT", "costCentre", "CC-R1", "costObject", "PUMP-A", "driverQty", 30L), ErpEnv.m("activity", "INSPECT", "costCentre", "CC-R2", "costObject", "PUMP-B", "driverQty", 10L), ErpEnv.m("activity", "INSPECT", "costCentre", "CC-R3", "costObject", "VALVE", "driverQty", 60L),
                ErpEnv.m("activity", "SETUP", "costCentre", "CC-R1", "costObject", "PUMP-A", "driverQty", 3L), ErpEnv.m("activity", "SETUP", "costCentre", "CC-R2", "costObject", "PUMP-B", "driverQty", 7L)));
        Doc done = e.act("co", CoDocTypes.ABCRUN, run.number(), "execute", e.user);
        assertEquals(150_000L, Data.lng(done.data(), "charged"), "both pools charged in full");
        Map<String, Long> cc = byCc(e);
        assertEquals(0L, cc.get("CC-QA"));
        assertEquals(0L, cc.get("CC-ADM"));
        assertEquals(30_000L + 15_000L, (long) cc.get("CC-R1"), "30 of 100 inspections at 1,000.00 each plus 3 of 10 set-ups at 5,000.00 each");
        assertEquals(10_000L + 35_000L, cc.get("CC-R2"));
        assertEquals(60_000L, cc.get("CC-R3"));
        Map<String, Object> rep = e.abc.costObjects("1000", FROM, TO);
        Map<String, Long> byObj = new HashMap<>();
        for (Object o : (List<?>) rep.get("byCostObject")) byObj.put((String) ((Map<?, ?>) o).get("costObject"), ((Number) ((Map<?, ?>) o).get("amount")).longValue());
        assertEquals(45_000L, byObj.get("PUMP-A"));
        assertEquals(60_000L, byObj.get("VALVE"));
        assertEquals(150_000L, ((Number) rep.get("total")).longValue());
        assertEquals("1000.0000", Data.str((Map<String, Object>) ((List<?>) done.data().get("rates")).get(0), "ratePerUnit"));
        // once per period and activity; a reversal frees it
        Doc again = e.create("co", CoDocTypes.ABCRUN, h, List.of(ErpEnv.m("activity", "INSPECT", "costCentre", "CC-R1", "driverQty", 1L)));
        assertThrows(PlatformException.Conflict.class, () -> e.act("co", CoDocTypes.ABCRUN, again.number(), "execute", e.user));
        e.act("co", CoDocTypes.ABCRUN, run.number(), "reverse", e.user);
        assertEquals(100_000L, byCc(e).get("CC-QA"));
        assertEquals(0L, ((Number) e.abc.costObjects("1000", FROM, TO).get("total")).longValue());
        assertEquals("EXECUTED", e.act("co", CoDocTypes.ABCRUN, again.number(), "execute", e.user).status());
    }
}
