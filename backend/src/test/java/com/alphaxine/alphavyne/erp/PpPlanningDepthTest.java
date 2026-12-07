package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.pp.internal.service.MrpService;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** PP-001 (master schedule, lead times, horizon, multi-plant) and PP-003 (shop calendar, labour and tool limits, backward scheduling, sequencing) over the real services. The test clock is 2026-11-19. */
class PpPlanningDepthTest {
    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rows(Doc run, String key) { return (List<Map<String, Object>>) run.data().get(key); }

    private static Doc salesOrder(PpScenarioTest.Fix f, String customer, long qty, String requested) {
        Doc so = f.e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR", "requestedDate", requested),
                List.of(ErpEnv.m("material", f.fg, "qty", qty, "uom", "EA", "unitPrice", 10_000L)));
        return f.e.act("sd", SdDocTypes.ORDER, so.number(), "confirm", f.e.user);
    }

    private static void param(PpScenarioTest.Fix f, String material, Map<String, Object> data) { f.e.refs.create("pp", PpDocTypes.MRP_PARAM, new ReferenceService.Change(material, true, data), f.e.user); }

    private static Doc order(PpScenarioTest.Fix f, long qty, String due) {
        Map<String, Object> h = ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", qty, "docDate", "2026-11-19", "currency", "INR");
        if (due != null) h.put("dueDate", due);
        return f.e.create("pp", PpDocTypes.PRODORDER, h, null);
    }

    @Test void leadTimesDateThePlannedOrderAndPurchaseProposalOnThePlantCalendar() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        param(f, f.fg, Map.of("name", "Pump (test)", "leadTimeDays", 3L));
        param(f, f.a, Map.of("name", "Housing (test)", "safetyStock", 150L, "lotSize", 50L, "leadTimeDays", 2L));
        salesOrder(f, f.e.partner("CUSTOMER"), 10, "2026-12-15");
        Doc run = f.e.mrp.run("1010", "1000", "0001", f.e.user);
        Map<String, Object> p = rows(run, "planned").get(0), buy = rows(run, "purchases").get(0);
        assertEquals("2026-12-15", p.get("dueDate")); assertEquals("2026-12-10", p.get("startDate"), "three working days before Tuesday 15 December");
        assertEquals("2026-12-10", buy.get("needDate"), "the component is needed when the parent order starts");
        assertEquals("2026-12-08", buy.get("orderDate"), "two working days of procurement lead time");
        Doc po = f.e.engine.get("pp", PpDocTypes.PLANORDER, (String) p.get("plannedOrder"), f.e.user);
        assertEquals("2026-12-10", po.data().get("startDate"));
        assertEquals("2026-12-15", po.data().get("dueDate"));
        Doc pr = f.e.mrp.requisition(run.number(), f.e.user);
        assertEquals("2026-12-10", Data.str(Data.lines(pr.data()).get(0), "requiredDate"), "the requisition asks for the need date");
        // a plant holiday moves both dates earlier
        f.e.refs.create("pp", PpDocTypes.SHOP_HOLIDAY, new ReferenceService.Change("1010-2026-12-09", true, Map.of("plant", "1010", "date", "2026-12-09", "name", "Holiday (test)")), f.e.user);
        Doc again = f.e.mrp.run("1010", "1000", "0001", f.e.user);
        assertEquals("2026-12-10", rows(again, "planned").get(0).get("startDate"));
        assertEquals("2026-12-07", rows(again, "purchases").get(0).get("orderDate"), "9 December is a holiday: 8 and 7 December are the two days");
    }

    @Test void aPlanningHorizonLeavesLaterDemandAndAReleasedMasterScheduleIsIndependentDemand() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        salesOrder(f, f.e.partner("CUSTOMER"), 10, "2026-12-15");
        Doc cut = f.e.mrp.run("1010", "1000", "0001", 10, f.e.user);
        assertEquals(0, rows(cut, "planned").size(), "demand of 15 December is beyond a ten day horizon");
        assertTrue(((List<?>) cut.data().get("notes")).stream().anyMatch(n -> String.valueOf(n).contains("planning horizon")));
        assertEquals("2026-11-29", cut.data().get("horizonEnd"));
        f.e.p.config().values.put("pp.mrp.horizon_days", 60L);
        assertEquals(1, rows(f.e.mrp.run("1010", "1000", "0001", f.e.user), "planned").size(), "the configured horizon of 60 days reaches it");
        f.e.p.config().values.put("pp.mrp.horizon_days", 0L);
        // master production schedule: a draft counts for nothing, a released one is planned
        Doc mps = f.e.create("pp", PpDocTypes.MPS, ErpEnv.m("plant", "1010", "title", "December build (test)"), List.of(ErpEnv.m("material", f.fg, "date", "2026-12-01", "qty", 7L)));
        Doc before = f.e.mrp.run("1010", "1000", "0001", f.e.user);
        assertEquals(10_000L, Data.lng(rows(before, "planned").get(0), "proposalMilli"), "only the sales order so far");
        f.e.act("pp", PpDocTypes.MPS, mps.number(), "release", f.e.user);
        Doc with = f.e.mrp.run("1010", "1000", "0001", f.e.user);
        assertEquals(17_000L, Data.lng(rows(with, "planned").get(0), "grossMilli"), "10 from the order and 7 from the schedule");
        assertEquals("2026-12-01", rows(with, "planned").get(0).get("dueDate"), "the earliest demand date");
        assertEquals(1L, Data.lng(with.data(), "mpsLines"));
        f.e.act("pp", PpDocTypes.MPS, mps.number(), "close", f.e.user);
        assertEquals(10_000L, Data.lng(rows(f.e.mrp.run("1010", "1000", "0001", f.e.user), "planned").get(0), "grossMilli"), "a closed schedule is no longer demand");
    }

    @Test void oneCallPlansSeveralPlantsAndRefusesBadInput() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        salesOrder(f, f.e.partner("CUSTOMER"), 10, "2026-12-15");
        List<Doc> runs = f.e.mrp.runPlants(List.of(new MrpService.PlantRun("1010", "1000", "0001"), new MrpService.PlantRun("1020", "1000", "0001")), null, f.e.user);
        assertEquals(2, runs.size());
        assertEquals("1010", runs.get(0).data().get("plant")); assertEquals(1, rows(runs.get(0), "planned").size());
        assertEquals("1020", runs.get(1).data().get("plant")); assertEquals(0, rows(runs.get(1), "planned").size(), "each plant is planned on its own demand");
        assertThrows(PlatformException.Invalid.class, () -> f.e.mrp.runPlants(List.of(new MrpService.PlantRun("1010", "1000", "0001"), new MrpService.PlantRun("1010", "1000", "0001")), null, f.e.user));
        assertThrows(PlatformException.Invalid.class, () -> f.e.mrp.runPlants(List.of(), null, f.e.user));
    }

    @Test void holidaysAndSaturdayWorkMoveTheSchedule() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        f.e.p.config().values.put("pp.sched.default_hours_per_day", 1L);
        LocalDate fri = LocalDate.parse("2026-11-20");
        f.e.scheduling.scheduleOrder(order(f, 10, null).number(), fri, "t");
        f.e.refs.create("pp", PpDocTypes.SHOP_HOLIDAY, new ReferenceService.Change("1010-2026-11-23", true, Map.of("plant", "1010", "date", "2026-11-23", "name", "Holiday (test)")), f.e.user);
        Doc b = f.e.scheduling.scheduleOrder(order(f, 10, null).number(), fri, "t");
        assertEquals("2026-11-24", b.data().get("scheduledFinish"), "10 minutes Friday, the rest on Tuesday: Monday is a holiday");
        f.e.p.config().values.put("pp.sched.saturday_working", true);
        Doc c = f.e.scheduling.scheduleOrder(b.number(), fri, "t");
        assertEquals("2026-11-21", c.data().get("scheduledFinish"), "with Saturday working the rest goes to Saturday");
    }

    @Test void aLabourPoolOrToolLimitsWhatTheWorkCentreCouldDo() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        f.e.p.config().values.put("pp.sched.default_hours_per_day", 2L);   // 120 minutes at the work centre
        f.e.refs.create("pp", PpDocTypes.PP_RESOURCE, new ReferenceService.Change("FIT", true, Map.of("name", "Fitters (test)", "plant", "1010", "type", "LABOUR", "hoursPerDay", 1L)), f.e.user);
        f.e.refs.create("pp", PpDocTypes.WC_RESOURCE, new ReferenceService.Change("WC1-FIT", true, Map.of("workCentre", "WC1", "resource", "FIT", "ratioPct", 100L)), f.e.user);
        LocalDate fri = LocalDate.parse("2026-11-20");
        Doc a = f.e.scheduling.scheduleOrder(order(f, 10, null).number(), fri, "t");
        Doc b = f.e.scheduling.scheduleOrder(order(f, 10, null).number(), fri, "t");
        assertEquals("2026-11-20", a.data().get("scheduledFinish"));
        assertEquals("2026-11-23", b.data().get("scheduledFinish"), "the work centre has room on Friday but the fitters have only 60 minutes");
        var res = f.e.scheduling.resourceCapacity("1010", fri, 2);
        @SuppressWarnings("unchecked") var days = (List<Map<String, Object>>) res.get(0).get("days");
        assertEquals("FIT", res.get(0).get("resource"));
        assertEquals(10_000L, days.get(0).get("utilisationBp"), "Friday is full for the fitters");
        assertEquals(6_666L, days.get(1).get("utilisationBp"));
        // half the minutes need the fitters: both orders fit on Friday
        f.e.refs.update("pp", PpDocTypes.WC_RESOURCE, "WC1-FIT", new ReferenceService.Change("WC1-FIT", true, Map.of("workCentre", "WC1", "resource", "FIT", "ratioPct", 50L)), f.e.user);
        f.e.scheduling.scheduleOrder(a.number(), fri, "t");   // bookings are made at the ratio of the day they were made: book both again
        Doc again = f.e.scheduling.scheduleOrder(b.number(), fri, "t");
        assertEquals("2026-11-20", again.data().get("scheduledFinish"));
    }

    @Test void backwardSchedulingFindsTheLatestStartAndFlagsAStartInThePast() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        f.e.p.config().values.put("pp.sched.default_hours_per_day", 1L);
        LocalDate fri = LocalDate.parse("2026-11-27");
        f.e.scheduling.scheduleOrder(order(f, 10, null).number(), fri, "t");   // 50 of 60 minutes on 27 November
        Doc y = f.e.scheduling.scheduleOrderBackward(order(f, 10, "2026-11-27").number(), null, "t");
        assertEquals("BACKWARD", y.data().get("scheduleMode"));
        assertEquals("2026-11-27", y.data().get("scheduledFinish"));
        assertEquals("2026-11-26", y.data().get("scheduledStart"), "10 minutes are left on the 27th, 40 go to the day before");
        assertEquals(false, y.data().get("scheduleLate"));
        assertEquals(false, y.data().get("startInPast"));
        Doc z = f.e.scheduling.scheduleOrderBackward(order(f, 10, null).number(), LocalDate.parse("2026-11-18"), "t");
        assertEquals(true, z.data().get("startInPast"), "finishing on 18 November would have required starting before today");
        PlatformException e = assertThrows(PlatformException.Invalid.class, () -> f.e.scheduling.scheduleOrderBackward(order(f, 10, null).number(), null, "t"));
        assertTrue(e.getMessage().contains("finish date"));
        // a second backward run of the same order does not count its own booking
        Doc again = f.e.scheduling.scheduleOrderBackward(y.number(), null, "t");
        assertEquals("2026-11-26", again.data().get("scheduledStart"));
    }

    @Test void dispatchingRulesAreComparedAndTheBestSequenceIsStored() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        f.e.p.config().values.put("pp.sched.default_hours_per_day", 1L);
        Doc o1 = order(f, 10, "2026-12-30"), o2 = order(f, 10, "2026-11-20"), o3 = order(f, 10, "2026-11-23");
        LocalDate fri = LocalDate.parse("2026-11-20");
        Map<String, Object> fifo = f.e.scheduling.sequence("1010", "FIFO", fri);
        assertEquals(4L, fifo.get("totalTardinessDays"), "O2 finishes on Monday (3 days late) and O3 on Tuesday (1 day late)");
        assertEquals(2L, fifo.get("lateOrders"));
        Map<String, Object> edd = f.e.scheduling.sequence("1010", "EDD", fri);
        assertEquals(0L, edd.get("totalTardinessDays"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> eddRows = (List<Map<String, Object>>) edd.get("orders");
        assertEquals(List.of(o2.number(), o3.number(), o1.number()), eddRows.stream().map(r -> (String) r.get("order")).toList());
        Map<String, Object> cmp = f.e.scheduling.compareRules("1010", fri);
        assertEquals("EDD", cmp.get("best"));
        assertEquals(4, ((List<?>) cmp.get("results")).size());
        assertThrows(PlatformException.Invalid.class, () -> f.e.scheduling.sequence("1010", "MAGIC", fri));
        f.e.scheduling.applySequence("1010", "EDD", fri, "t");
        Doc s3 = f.e.engine.get("pp", PpDocTypes.PRODORDER, o3.number(), f.e.user), s1 = f.e.engine.get("pp", PpDocTypes.PRODORDER, o1.number(), f.e.user);
        assertEquals(2L, Data.lng(s3.data(), "sequenceNo")); assertEquals("EDD", s3.data().get("sequenceRule"));
        assertEquals("2026-11-23", s3.data().get("scheduledFinish")); assertEquals("2026-11-24", s1.data().get("scheduledFinish"));
        // applying again does not collide with its own earlier bookings
        f.e.scheduling.applySequence("1010", "EDD", fri, "t");
        assertEquals("2026-11-24", f.e.engine.get("pp", PpDocTypes.PRODORDER, o1.number(), f.e.user).data().get("scheduledFinish"));
    }
}
