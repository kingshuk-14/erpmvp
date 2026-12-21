package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.ActivityPriceApi;
import com.alphaxine.alphavyne.co.api.CoB1;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Wave B1 Controlling over the real services (in-memory stores): activity types and prices (CO-015), cost element groups and report definitions (CO-009, CO-063), budget holder view and access by responsibility (CO-065, CO-007). */
class B1ControllingTest {
    static final class Fix {
        final B1Env e = B1Env.inMemory();

        Fix() {
            e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-IT", true, Map.of("name", "IT service", "activityRatePerHour", 0L, "profitCentre", "PC-1", "responsible", "it.head")), e.user);
            e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-HR", true, Map.of("name", "HR", "activityRatePerHour", 0L, "profitCentre", "PC-1", "responsible", "hr.head")), e.user);
        }

        Doc budget() {
            Doc p = e.create("co", CoDocTypes.PLAN, ErpEnv.m("name", "Budget 2026 (test)", "companyCode", "1000", "year", "2026", "planKind", "BUDGET", "currency", "INR"), List.of(
                    ErpEnv.m("costCentre", "CC-IT", "costElement", "510100", "fixed", 10_000L, "fromMonth", 1L, "toMonth", 12L), ErpEnv.m("costCentre", "CC-IT", "costElement", "520300", "fixed", 5_000L, "fromMonth", 1L, "toMonth", 12L),
                    ErpEnv.m("costCentre", "CC-HR", "costElement", "510100", "fixed", 1_000L, "fromMonth", 1L, "toMonth", 12L)));
            return e.act("co", CoDocTypes.PLAN, p.number(), "approve", e.user);
        }

        void actual(String cc, String el, long amt, String date) {
            e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", cc, "companyCode", "1000", "postingDate", date, "costElement", el, "amount", amt, "currency", "INR"), null);
        }

        void type(String code, Map<String, Object> m) { e.refs.create("co", CoB1.ACTIVITY_TYPE, new Change(code, true, m), e.user); }
    }

    static Map<String, Object> at(Object... kv) { return ErpEnv.m(kv); }

    @Test void planPriceIsPlannedCostOverPlannedHoursRoundedHalfUpAndFailsClosed() {
        Fix f = new Fix();
        f.type("IT-PLAN", at("name", "IT (plan)", "activityType", "IT-SUPPORT", "costCentre", "CC-IT", "method", "PLAN", "planYear", 2026L, "planHours", 1_000L, "validFrom", "2026-01-01"));
        PlatformException.Invalid none = assertThrows(PlatformException.Invalid.class, () -> f.e.activityPrices.price("1000", "CC-IT", "IT-SUPPORT", LocalDate.parse("2026-06-01")));
        assertTrue(none.getMessage().contains("no approved plan"), none.getMessage());
        f.budget();
        ActivityPriceApi.Price p = f.e.activityPrices.price("1000", "CC-IT", "IT-SUPPORT", LocalDate.parse("2026-06-01"));
        assertEquals(180L, p.perHourMinor(), "(10000+5000) x 12 months / 1000 hours");
        assertEquals("PLAN", p.method());
        assertThrows(PlatformException.Invalid.class, () -> f.e.activityPrices.price("1000", "CC-IT", "IT-SUPPORT", LocalDate.parse("2025-12-31")), "outside the validity");
        assertThrows(PlatformException.Invalid.class, () -> f.e.activityPrices.price("1000", "CC-HR", "IT-SUPPORT", LocalDate.parse("2026-06-01")), "another cost centre");
        List<Map<String, Object>> prop = f.e.activityPrices.propose("1000");
        assertEquals(180L, prop.get(0).get("pricePerHour")); assertEquals(180_000L, prop.get(0).get("plannedCost"));
        f.type("HALF", at("name", "Half", "activityType", "HALF", "costCentre", "CC-HR", "method", "PLAN", "planYear", 2026L, "planHours", 7L, "validFrom", "2026-01-01"));
        assertEquals(1_714L, f.e.activityPrices.price("1000", "CC-HR", "HALF", LocalDate.parse("2026-06-01")).perHourMinor(), "12000 / 7 = 1714.28");
    }

    @Test void priceRowsNeedTheirMethodFieldsAndMayNotOverlap() {
        Fix f = new Fix();
        assertThrows(PlatformException.Invalid.class, () -> f.type("X1", at("name", "x", "activityType", "A", "costCentre", "CC-IT", "method", "MANUAL", "validFrom", "2026-01-01")), "manual needs a price");
        assertThrows(PlatformException.Invalid.class, () -> f.type("X2", at("name", "x", "activityType", "A", "costCentre", "CC-IT", "method", "PLAN", "validFrom", "2026-01-01")), "plan needs year and hours");
        f.type("A-2026", at("name", "A", "activityType", "A", "costCentre", "CC-IT", "method", "MANUAL", "pricePerHour", 100L, "validFrom", "2026-01-01", "validTo", "2026-06-30"));
        assertThrows(PlatformException.Invalid.class, () -> f.type("A-OVER", at("name", "A", "activityType", "A", "costCentre", "CC-IT", "method", "MANUAL", "pricePerHour", 120L, "validFrom", "2026-06-30")), "overlap");
        f.type("A-H2", at("name", "A", "activityType", "A", "costCentre", "CC-IT", "method", "MANUAL", "pricePerHour", 120L, "validFrom", "2026-07-01"));
        assertEquals(100L, f.e.activityPrices.price("1000", "CC-IT", "A", LocalDate.parse("2026-03-01")).perHourMinor());
        assertEquals(120L, f.e.activityPrices.price("1000", "CC-IT", "A", LocalDate.parse("2026-08-01")).perHourMinor(), "history is kept, a new price is a new row");
    }

    @Test void analysisComparesPlannedWithActualPriceAndShowsAbsorption() {
        Fix f = new Fix();
        f.budget();
        f.type("IT-2026", at("name", "IT", "activityType", "IT-SUPPORT", "costCentre", "CC-IT", "method", "MANUAL", "pricePerHour", 200L, "validFrom", "2026-01-01"));
        f.actual("CC-IT", "510100", 50_000L, "2026-03-10");
        f.e.activityPrices.recordConsumption(new ActivityPriceApi.Consumption("1000", "CC-IT", "IT-SUPPORT", LocalDate.parse("2026-03-31"), 100_000L, 20_000L, "INR", "AA-1", "PJ-1/1.1"), "test");
        Map<?, ?> row = (Map<?, ?>) ((List<?>) f.e.activityPrices.analysis("1000", 2026).get("rows")).get(0);
        assertEquals(200L, row.get("plannedPrice")); assertEquals(100_000L, row.get("consumedMilli")); assertEquals(20_000L, row.get("allocated")); assertEquals(50_000L, row.get("actualCost"));
        assertEquals(500L, row.get("actualPrice"), "50000 per 100 hours = 500 per hour"); assertEquals(-30_000L, row.get("absorptionDifference"));
        f.e.activityPrices.reverseConsumption("AA-1", "test");
        assertEquals(0L, ((Map<?, ?>) ((List<?>) f.e.activityPrices.analysis("1000", 2026).get("rows")).get(0)).get("consumedMilli"));
    }

    @Test void groupsResolveRangesNestedGroupsAndRefuseCycles() {
        Fix f = new Fix();
        f.e.refs.create("co", CoB1.CE_GROUP, new Change("STAFF", true, Map.of("name", "Staff cost", "members", "510000-519999")), f.e.user);
        f.e.refs.create("co", CoB1.CE_GROUP, new Change("OPEX", true, Map.of("name", "Opex", "members", "=STAFF,520300,530000-530999")), f.e.user);
        assertTrue(f.e.coReports.inGroup("OPEX", "510100")); assertTrue(f.e.coReports.inGroup("OPEX", "520300")); assertFalse(f.e.coReports.inGroup("STAFF", "520300")); assertFalse(f.e.coReports.inGroup("OPEX", "540000"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.refs.create("co", CoB1.CE_GROUP, new Change("BAD", true, Map.of("name", "Bad", "members", "519999-510000")), f.e.user), "range runs backwards");
        f.e.refs.create("co", CoB1.CE_GROUP, new Change("LOOP-A", true, Map.of("name", "A", "members", "=LOOP-B")), f.e.user);
        f.e.refs.create("co", CoB1.CE_GROUP, new Change("LOOP-B", true, Map.of("name", "B", "members", "=LOOP-A")), f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.coReports.inGroup("LOOP-A", "1"), "cycle");
        assertThrows(PlatformException.Invalid.class, () -> f.e.coReports.inGroup("NOPE", "1"));
    }

    @Test void reportDefinitionGivesPlanActualVarianceAndTheRowsAlwaysAddUp() {
        Fix f = new Fix();
        f.budget();
        f.e.refs.create("co", CoB1.CE_GROUP, new Change("STAFF", true, Map.of("name", "Staff", "members", "510000-519999")), f.e.user);
        f.e.refs.create("co", CoB1.REPORT_DEF, new Change("IT-PNL", true, Map.of("name", "IT cost by group", "groups", "STAFF", "costCentre", "CC-IT", "year", 2026L, "fromMonth", 1L, "toMonth", 3L)), f.e.user);
        f.actual("CC-IT", "510100", 12_000L, "2026-02-10"); f.actual("CC-IT", "520300", 700L, "2026-03-10"); f.actual("CC-IT", "510100", 900L, "2026-05-10"); f.actual("CC-HR", "510100", 5_000L, "2026-02-10");
        Map<String, Object> r = f.e.coReports.run("1000", "IT-PNL", null, null, null, null, null, f.e.user);
        List<?> rows = (List<?>) r.get("rows");
        Map<?, ?> staff = (Map<?, ?>) rows.get(0), other = (Map<?, ?>) rows.get(1);
        assertEquals(30_000L, staff.get("plan"), "10000 x 3 months"); assertEquals(12_000L, staff.get("actual")); assertEquals(-18_000L, staff.get("variance"));
        assertEquals(15_000L, other.get("plan"), "(other): the 5000 x 3 of element 520300"); assertEquals(700L, other.get("actual"), "May is outside the months");
        assertEquals(((Number) staff.get("actual")).longValue() + ((Number) other.get("actual")).longValue(), ((Number) r.get("totalActual")).longValue());
        assertTrue(f.e.coReports.csv(r).startsWith("group,plan,actual,variance\nSTAFF,30000,12000,-18000"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.coReports.run("1000", null, null, 2026, null, null, null, f.e.user), "nothing to report on");
        assertThrows(PlatformException.Invalid.class, () -> f.e.coReports.run("1000", "IT-PNL", null, null, null, 4, 2, f.e.user), "months reversed");
        f.e.refs.create("co", CoB1.REPORT_DEF, new Change("MINE", true, Map.of("name", "Private", "groups", "STAFF", "year", 2026L, "owner", "someone.else")), f.e.user);
        Principal other2 = new Principal("u2", "colleague", "Colleague", Set.of("co.groupreport.read"), Map.of("COMPANY_CODE", Set.of("*")));
        assertThrows(PlatformException.NotFound.class, () -> f.e.coReports.run("1000", "MINE", null, null, null, null, null, other2), "a private definition is not shared");
    }

    @Test void budgetHolderSeesOwnCostCentresAndResponsibilityLimitsActuals() {
        Fix f = new Fix();
        f.budget();
        f.actual("CC-IT", "510100", 20_000L, "2026-02-10"); f.actual("CC-HR", "510100", 300L, "2026-02-10");
        Principal itHead = new Principal("u3", "it.head", "IT head", Set.of("co.budgetholder.read", "co.coactual.read"), Map.of("COMPANY_CODE", Set.of("*")));
        Map<String, Object> bh = f.e.coReports.budgetHolder("1000", 2026, itHead);
        assertEquals(1, ((List<?>) bh.get("rows")).size());
        assertEquals(180_000L, bh.get("totalPlan")); assertEquals(20_000L, bh.get("totalActual")); assertEquals(160_000L, bh.get("totalAvailable"));
        // access by responsibility: off, everyone sees both actuals; on, the head sees only his own, the holder of co.access.all sees all
        assertEquals(2, f.e.engine.list("co", CoDocTypes.ACTUAL, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(CoDocTypes.ACTUAL).limit(100), itHead).size());
        f.e.p.config().values.put(CoB1.CFG_BY_RESPONSIBILITY, true);
        List<Doc> seen = f.e.engine.list("co", CoDocTypes.ACTUAL, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(CoDocTypes.ACTUAL).limit(100), itHead);
        assertEquals(1, seen.size()); assertEquals("CC-IT", Data.str(seen.get(0).data(), "costCentre"));
        assertEquals(2, f.e.engine.list("co", CoDocTypes.ACTUAL, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(CoDocTypes.ACTUAL).limit(100), f.e.user).size(), "the test user holds every permission, including co.access.all");
    }
}
