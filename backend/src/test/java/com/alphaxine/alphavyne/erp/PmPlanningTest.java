package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.pm.internal.config.PmModuleConfig;
import com.alphaxine.alphavyne.pm.internal.service.PredictiveService.Reading;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave 5 PM: functional locations, equipment templates, maintenance strategies with packages, usage-based forecasting, scheduling horizon, sensor roll-up, automatic orders and spares reorder. Clock fixed at 2026-11-19 (a Thursday). */
class PmPlanningTest {
    static Doc loc(ErpEnv e, String name, String category, String parent, String plant) {
        Map<String, Object> h = ErpEnv.m("name", name, "category", category, "plant", plant);
        if (parent != null) h.put("parent", parent);
        return e.create("pm", PmDocTypes.FUNCLOC, h, null);
    }

    static Doc strategy(ErpEnv e, String basis, Object... cycles) {
        List<Map<String, Object>> lines = new java.util.ArrayList<>();
        for (int i = 0; i + 1 < cycles.length; i += 2) lines.add(ErpEnv.m("code", cycles[i], "name", "Package " + cycles[i], "cycle", cycles[i + 1], "checklist", "Inspect " + cycles[i] + " item A; Inspect " + cycles[i] + " item B"));
        Doc s = e.create("pm", PmDocTypes.STRATEGY, ErpEnv.m("title", "Strategy (test)", "basis", basis), lines);
        return e.act("pm", PmDocTypes.STRATEGY, s.number(), "activate", e.user);
    }

    @Test void functionalLocationsFormAHierarchyAndEquipmentIsInstalledInThem() {
        PmScenarioTest.Fix f = new PmScenarioTest.Fix();
        Doc site = loc(f.e, "Works Pune (test)", "SITE", null, "1010");
        Doc hall = loc(f.e, "Hall 2 (test)", "BUILDING", site.number(), "1010");
        Doc line = loc(f.e, "Line 3 (test)", "PRODUCTION_LINE", hall.number(), "1010");
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.update("pm", PmDocTypes.FUNCLOC, site.number(), ErpEnv.m("name", "Works Pune (test)", "category", "SITE", "plant", "1010", "parent", line.number()), List.of(), site.version(), f.e.user), "a location cannot sit below its own descendant");
        assertThrows(PlatformException.Invalid.class, () -> loc(f.e, "Elsewhere (test)", "ROOM", hall.number(), "2020"), "a child must be in the plant of its parent");
        assertThrows(PlatformException.Invalid.class, () -> loc(f.e, "Orphan (test)", "ROOM", "FL-NOPE", "1010"));
        Doc press = f.e.create("pm", PmDocTypes.EQUIPMENT, ErpEnv.m("name", "Press (test)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT", "functionalLocation", line.number()), null);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("pm", PmDocTypes.EQUIPMENT, ErpEnv.m("name", "Bad (test)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT", "functionalLocation", "FL-NOPE"), null));
        f.e.act("pm", PmDocTypes.FUNCLOC, hall.number(), "deactivate", f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("pm", PmDocTypes.EQUIPMENT, ErpEnv.m("name", "Late (test)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT", "functionalLocation", hall.number()), null), "an inactive location takes no new equipment");
        Map<String, Object> tree = f.e.funcLocs.tree("1010");
        assertEquals(3L, Data.lng(tree, "locationCount"));
        Map<String, Object> top = (Map<String, Object>) ((List<?>) tree.get("locations")).get(0);
        Map<String, Object> l3 = (Map<String, Object>) ((List<?>) ((Map<String, Object>) ((List<?>) top.get("children")).get(0)).get("children")).get(0);
        assertEquals(line.number(), l3.get("number"));
        assertEquals(press.number(), ((Map<String, Object>) ((List<?>) l3.get("equipment")).get(0)).get("number"));
        assertTrue(((List<?>) tree.get("equipmentWithoutLocation")).size() >= 2, "the pump and the motor of the fixture have no location");
        assertEquals("Works Pune (test) / Hall 2 (test) / Line 3 (test)", f.e.funcLocs.path(line.number()));
    }

    @Test void equipmentTemplatesGiveFacilityAndFleetEquipmentTheirAttributesAndFirstPlan() {
        PmScenarioTest.Fix f = new PmScenarioTest.Fix();
        f.e.refs.create("pm", PmDocTypes.EQUIP_TEMPLATE, new ReferenceService.Change("TPL-TRUCK", true, Map.of("name", "Delivery truck", "templateType", "FLEET", "category", "VEHICLE", "meterUnit", "km", "defaultTask", "Service every 10000 km", "defaultKind", "METER", "defaultIntervalMeter", 10_000L)), f.e.user);
        f.e.refs.create("pm", PmDocTypes.EQUIP_TEMPLATE, new ReferenceService.Change("TPL-AHU", true, Map.of("name", "Air handling unit", "templateType", "FACILITY", "category", "HVAC", "defaultTask", "Filter change", "defaultKind", "CALENDAR", "defaultIntervalDays", 90L, "calibrationRequired", false)), f.e.user);
        Map<String, Object> truck = f.e.pmFlows.equipmentFromTemplate("TPL-TRUCK", ErpEnv.m("name", "Truck MH-12 (test)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT"), f.e.user);
        Doc eq = f.e.engine.get("pm", PmDocTypes.EQUIPMENT, (String) truck.get("equipment"), f.e.user);
        assertEquals("VEHICLE", eq.data().get("category"));
        assertEquals("km", eq.data().get("meterUnit"));
        assertEquals("TPL-TRUCK", eq.data().get("template"));
        Doc plan = f.e.engine.get("pm", PmDocTypes.PLAN, (String) truck.get("plan"), f.e.user);
        assertEquals("METER", plan.data().get("kind"));
        assertEquals(10_000_000L, Data.lng(plan.data(), "nextDueMeterMilli"));
        Map<String, Object> ahu = f.e.pmFlows.equipmentFromTemplate("TPL-AHU", ErpEnv.m("name", "AHU-4 (test)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT", "commissioned", "2026-10-01"), f.e.user);
        assertEquals("2026-12-30", f.e.engine.get("pm", PmDocTypes.PLAN, (String) ahu.get("plan"), f.e.user).data().get("nextDueDate"), "commissioning date plus 90 days");
        assertThrows(PlatformException.Invalid.class, () -> f.e.pmFlows.equipmentFromTemplate("TPL-NOPE", ErpEnv.m("name", "x"), f.e.user));
    }

    @Test void strategyPackagesNestAndTheLargestPackageDueAtACallWins() {
        PmScenarioTest.Fix f = new PmScenarioTest.Fix();
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("pm", PmDocTypes.STRATEGY, ErpEnv.m("title", "Bad (test)", "basis", "DAYS"), List.of(ErpEnv.m("code", "1M", "name", "Monthly", "cycle", 30L), ErpEnv.m("code", "7W", "name", "Odd", "cycle", 45L))), "45 is not a multiple of 30");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("pm", PmDocTypes.STRATEGY, ErpEnv.m("title", "Bad (test)", "basis", "DAYS"), List.of(ErpEnv.m("code", "1M", "name", "Monthly", "cycle", 30L), ErpEnv.m("code", "1M", "name", "Again", "cycle", 60L))), "package codes are unique");
        Doc st = strategy(f.e, "DAYS", "1M", 30L, "3M", 90L, "12M", 360L);
        Doc plan = f.e.create("pm", PmDocTypes.PLAN, ErpEnv.m("equipment", f.pump.number(), "description", "Pump care (test)", "kind", "CALENDAR", "strategy", st.number(), "lastDoneDate", "2026-10-01", "storageLocation", "0001"), List.of());
        assertEquals(30L, Data.lng(plan.data(), "intervalDays"), "the interval comes from the smallest package");
        assertEquals("Package 1M", plan.data().get("nextPackage"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("pm", PmDocTypes.PLAN, ErpEnv.m("equipment", f.pump.number(), "description", "x", "kind", "METER", "strategy", st.number(), "lastDoneMeter", 0L), List.of()), "a day strategy does not drive a meter plan");
        Doc draft = f.e.create("pm", PmDocTypes.STRATEGY, ErpEnv.m("title", "Draft (test)", "basis", "DAYS"), List.of(ErpEnv.m("code", "1M", "name", "Monthly", "cycle", 30L)));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("pm", PmDocTypes.PLAN, ErpEnv.m("equipment", f.pump.number(), "description", "x", "kind", "CALENDAR", "strategy", draft.number(), "lastDoneDate", "2026-10-01"), List.of()), "only an active strategy can be used");
        // calls 1..12 of the preview: 1M, 1M, 3M, 1M, 1M, 3M ... 12M at call 12
        Map<String, Object> pv = Map.of();
        var calls = f.e.maintenance.planning().preview(LocalDate.parse("2026-11-19"), 340);
        assertEquals(12, calls.size(), "one call a month over 340 days from 2026-10-31");
        assertEquals("Package 1M", calls.get(0).get("package"));
        assertEquals("Package 3M", calls.get(2).get("package"));
        assertEquals("Package 12M", calls.get(11).get("package"));
        assertEquals(List.of("1M", "3M", "12M"), calls.get(11).get("packages"), "the yearly call also does the monthly and quarterly work");
    }

    @Test void ordersCarryThePackageChecklistAndSparesAndTheStrategyAdvancesOnCompletion() {
        PmScenarioTest.Fix f = new PmScenarioTest.Fix();
        Doc st = f.e.create("pm", PmDocTypes.STRATEGY, ErpEnv.m("title", "Pump (test)", "basis", "DAYS"), List.of(
                ErpEnv.m("code", "1M", "name", "Monthly check", "cycle", 30L, "checklist", "Check oil; Check leaks"),
                ErpEnv.m("code", "2M", "name", "Bimonthly bearing change", "cycle", 60L, "checklist", "Replace bearing", "material", f.spare, "qty", 2L, "uom", "EA")));
        f.e.act("pm", PmDocTypes.STRATEGY, st.number(), "activate", f.e.user);
        Doc plan = f.e.create("pm", PmDocTypes.PLAN, ErpEnv.m("equipment", f.pump.number(), "description", "Pump care (test)", "kind", "CALENDAR", "strategy", st.number(), "lastDoneDate", "2026-10-01", "storageLocation", "0001"), List.of());
        String o1 = f.e.pmFlows.generateDue(LocalDate.parse("2026-11-19"), f.e.user).get(0);
        Doc order1 = f.e.engine.get("pm", PmDocTypes.ORDER, o1, f.e.user);
        assertEquals("Monthly check", order1.data().get("maintPackage"));
        assertEquals(1L, Data.lng(order1.data(), "callNo"));
        assertEquals(2, ((List<?>) order1.data().get("checklistItems")).size());
        assertTrue(Data.lines(order1.data()).isEmpty(), "the first call needs no spare part");
        complete(f, o1);
        f.e.act("pm", PmDocTypes.ORDER, o1, "settle", f.e.user);   // a completed order that is not settled still counts as open
        Doc after = f.e.engine.get("pm", PmDocTypes.PLAN, plan.number(), f.e.user);
        assertEquals(1L, Data.lng(after.data(), "callNo"));
        assertEquals("Bimonthly bearing change", after.data().get("nextPackage"));
        assertEquals("2026-12-19", after.data().get("nextDueDate"));
        String o2 = f.e.pmFlows.generateDue(LocalDate.parse("2026-12-19"), f.e.user).get(0);
        Doc order2 = f.e.engine.get("pm", PmDocTypes.ORDER, o2, f.e.user);
        assertEquals("Bimonthly bearing change", order2.data().get("maintPackage"));
        assertEquals(3, ((List<?>) order2.data().get("checklistItems")).size(), "the bimonthly call also does the monthly steps");
        assertEquals(1, Data.lines(order2.data()).size());
        assertEquals(2_000L, com.alphaxine.alphavyne.platform.common.records.Qty.milli(Data.lines(order2.data()).get(0).get("qty")));
    }

    static void complete(PmScenarioTest.Fix f, String order) {
        f.e.act("pm", PmDocTypes.ORDER, order, "release", f.e.user);
        Doc o = f.e.engine.get("pm", PmDocTypes.ORDER, order, f.e.user);
        for (Object i : (List<?>) o.data().get("checklistItems")) f.e.engine.transition("pm", PmDocTypes.ORDER, order, "tick", ErpEnv.m("item", ((Map<?, ?>) i).get("no"), "done", "YES"), f.e.user);
        f.e.engine.transition("pm", PmDocTypes.ORDER, order, "complete", ErpEnv.m("findings", "Done (test)"), f.e.user);
    }

    @Test void meterPlansAreForecastFromTheEquipmentsOwnUsageAndFallDueInsideTheHorizon() {
        PmScenarioTest.Fix f = new PmScenarioTest.Fix();
        f.e.engine.transition("pm", PmDocTypes.EQUIPMENT, f.pump.number(), "record_meter", ErpEnv.m("reading", 100L, "date", "2026-11-01"), f.e.user);
        f.e.engine.transition("pm", PmDocTypes.EQUIPMENT, f.pump.number(), "record_meter", ErpEnv.m("reading", 300L, "date", "2026-11-11"), f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("pm", PmDocTypes.EQUIPMENT, f.pump.number(), "record_meter", ErpEnv.m("reading", 400L, "date", "2026-12-25"), f.e.user), "no reading dated in the future");
        Doc plan = f.e.create("pm", PmDocTypes.PLAN, ErpEnv.m("equipment", f.pump.number(), "description", "Overhaul every 500 hours (test)", "kind", "METER", "intervalMeter", 500L, "lastDoneMeter", 0L), null);
        Doc eq = f.e.engine.get("pm", PmDocTypes.EQUIPMENT, f.pump.number(), f.e.user);
        assertEquals(20_000L, Math.round(f.e.maintenance.planning().usagePerDayMilli(eq)), "200 hours in 10 days");
        assertEquals(LocalDate.parse("2026-11-29"), f.e.maintenance.planning().forecastDue(plan, eq), "200 hours to go at 20 a day");
        assertTrue(f.e.pmFlows.generateDue(LocalDate.parse("2026-11-19"), f.e.user).isEmpty(), "not due today, no horizon");
        assertTrue(f.e.pmFlows.generateDue(LocalDate.parse("2026-11-19"), 5, f.e.user).isEmpty(), "five days are not enough");
        var pv = f.e.maintenance.planning().preview(LocalDate.parse("2026-11-19"), 30);
        assertEquals(1, pv.size());
        assertEquals(true, pv.get(0).get("forecast"));
        assertEquals("2026-11-29", pv.get(0).get("due"));
        List<String> made = f.e.pmFlows.generateDue(LocalDate.parse("2026-11-19"), 10, f.e.user);
        assertEquals(1, made.size(), "ten days reach the forecast date");
        assertEquals("2026-11-29", f.e.engine.get("pm", PmDocTypes.ORDER, made.get(0), f.e.user).data().get("plannedDate"));
        // equipment without a usable rate is never forecast
        Doc idle = f.e.create("pm", PmDocTypes.EQUIPMENT, ErpEnv.m("name", "Idle (test)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT"), null);
        Doc idlePlan = f.e.create("pm", PmDocTypes.PLAN, ErpEnv.m("equipment", idle.number(), "description", "x", "kind", "METER", "intervalMeter", 50L, "lastDoneMeter", 0L), null);
        assertNull(f.e.maintenance.planning().forecastDue(idlePlan, idle));
    }

    @Test void weekendDatesMoveToMondayWhenConfiguredAndTheHorizonComesFromConfiguration() {
        PmScenarioTest.Fix f = new PmScenarioTest.Fix();
        f.e.create("pm", PmDocTypes.PLAN, ErpEnv.m("equipment", f.pump.number(), "description", "Weekend due (test)", "kind", "CALENDAR", "intervalDays", 30L, "lastDoneDate", "2026-10-22"), null);   // due Saturday 2026-11-21
        assertTrue(f.e.pmFlows.generateDue(LocalDate.parse("2026-11-19"), f.e.user).isEmpty());
        f.e.p.config().values.put(PmModuleConfig.Keys.SCHEDULE_HORIZON_DAYS, 3L);
        f.e.p.config().values.put(PmModuleConfig.Keys.SKIP_WEEKENDS, true);
        List<String> made = f.e.pmFlows.generateDue(LocalDate.parse("2026-11-19"), f.e.user);
        assertEquals(1, made.size(), "due within the configured three days");
        assertEquals("2026-11-23", f.e.engine.get("pm", PmDocTypes.ORDER, made.get(0), f.e.user).data().get("plannedDate"), "Saturday becomes Monday");
        f.e.p.config().values.put(PmModuleConfig.Keys.SKIP_WEEKENDS, false);
        assertEquals(LocalDate.parse("2026-11-21"), f.e.maintenance.planning().adjust(LocalDate.parse("2026-11-21")));
    }

    @Test void sensorReadingsOlderThanTheRetentionRollUpIntoDailyAggregatesOnceAndHistoryMergesBoth() {
        ErpEnv e = ErpEnv.inMemory();
        Doc eq = PmPredictiveTest.pump(e);
        PmPredictiveTest.profile(e, eq);
        e.predictive.ingest(List.of(PmPredictiveTest.r(eq.number(), "1", "2026-09-01T08:00:00Z"), PmPredictiveTest.r(eq.number(), "3", "2026-09-01T12:00:00Z"), PmPredictiveTest.r(eq.number(), "2", "2026-09-01T18:00:00Z"),
                PmPredictiveTest.r(eq.number(), "1.5", "2026-09-02T08:00:00Z"), PmPredictiveTest.r(eq.number(), "2", "2026-11-18T08:00:00Z")), "integration");
        Map<String, Object> run = e.sensorRollup.rollup("planner");
        assertEquals(2L, Data.lng(run, "aggregatesWritten"));
        assertEquals(4L, Data.lng(run, "readingsCovered"), "yesterday's reading is inside the 30-day window");
        assertEquals(0L, Data.lng(e.sensorRollup.rollup("planner"), "aggregatesWritten"), "idempotent");
        List<Doc> aggs = e.engine.list("pm", PmDocTypes.SENSORAGG, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PmDocTypes.SENSORAGG), e.user);
        Doc sep1 = aggs.stream().filter(a -> "2026-09-01".equals(a.data().get("day"))).findFirst().orElseThrow();
        assertEquals(3L, Data.lng(sep1.data(), "count"));
        assertEquals(1_000L, com.alphaxine.alphavyne.platform.common.records.Qty.milli(sep1.data().get("min")));
        assertEquals(3_000L, com.alphaxine.alphavyne.platform.common.records.Qty.milli(sep1.data().get("max")));
        assertEquals(2_000L, com.alphaxine.alphavyne.platform.common.records.Qty.milli(sep1.data().get("avg")));
        assertThrows(PlatformException.Invalid.class, () -> e.create("pm", PmDocTypes.SENSORAGG, ErpEnv.m("equipment", eq.number(), "measure", "VIBRATION", "day", "2026-09-05", "count", 1L, "min", 1L, "max", 1L, "avg", 1L), null), "aggregates are written by the roll-up only");
        var hist = e.sensorRollup.history(eq.number(), "vibration", null, null);
        assertEquals(3, hist.size());
        assertEquals("AGGREGATE", hist.get(0).get("source"));
        assertEquals("READINGS", hist.get(2).get("source"), "recent days come from the raw readings");
        assertEquals(5, ((List<?>) e.engine.list("pm", PmDocTypes.SENSORREADING, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PmDocTypes.SENSORREADING), e.user)).size(), "raw readings are kept");
    }

    @Test void anAlertAtAConfiguredLevelOpensAMaintenanceOrderOnlyWhenSwitchedOn() {
        ErpEnv e = ErpEnv.inMemory();
        Doc eq = PmPredictiveTest.pump(e);
        PmPredictiveTest.profile(e, eq);
        Map<String, Object> res = e.predictive.ingest(List.of(PmPredictiveTest.r(eq.number(), "8", "2026-11-18T08:00:00Z")), "integration");
        List<String> raised = (List<String>) res.get("notifications");
        assertEquals(1, raised.size());
        assertTrue(((List<?>) e.pmFlows.ordersFromAlerts(raised, e.user).get("orders")).isEmpty(), "off by default: the notification waits for a person");
        e.p.config().values.put(PmModuleConfig.Keys.AUTO_ORDER, true);
        Map<String, Object> out = e.pmFlows.ordersFromAlerts(raised, e.user);
        List<String> orders = (List<String>) out.get("orders");
        assertEquals(1, orders.size());
        Doc o = e.engine.get("pm", PmDocTypes.ORDER, orders.get(0), e.user);
        assertEquals("CORRECTIVE", o.data().get("type"));
        assertEquals("ORDERED", e.engine.get("pm", PmDocTypes.NOTIFICATION, raised.get(0), e.user).status());
        // a WARN alert is not in the configured levels (ALARM only)
        Doc eq2 = PmPredictiveTest.pump(e);
        PmPredictiveTest.profile(e, eq2);
        List<String> warn = (List<String>) e.predictive.ingest(List.of(PmPredictiveTest.r(eq2.number(), "5", "2026-11-18T08:00:00Z")), "integration").get("notifications");
        Map<String, Object> w = e.pmFlows.ordersFromAlerts(warn, e.user);
        assertTrue(((List<?>) w.get("orders")).isEmpty());
        assertEquals(1, ((List<?>) w.get("notOrdered")).size());
    }

    @Test void theSparesReorderTriggerCreatesOneDraftRequisitionPerPlantWithoutRequestingTwice() {
        PmScenarioTest.Fix f = new PmScenarioTest.Fix();                       // 10 bearings in plant 1010
        f.e.create("pm", PmDocTypes.PLAN, ErpEnv.m("equipment", f.pump.number(), "description", "Overhaul (test)", "kind", "CALENDAR", "intervalDays", 30L, "lastDoneDate", "2026-10-01", "storageLocation", "0001"), List.of(ErpEnv.m("material", f.spare, "qty", 14L, "uom", "EA")));
        Map<String, String> made = f.e.spares.autoRequisitions(f.e.user);
        assertEquals(1, made.size());
        Doc pr = f.e.engine.get("mm", com.alphaxine.alphavyne.mm.api.MmDocTypes.PR, made.get("1010"), f.e.user);
        assertEquals("DRAFT", pr.status());
        assertEquals(4_000L, com.alphaxine.alphavyne.platform.common.records.Qty.milli(Data.lines(pr.data()).get(0).get("qty")));
        assertTrue(f.e.spares.autoRequisitions(f.e.user).isEmpty(), "the second run finds the shortfall already requested");
    }
}
