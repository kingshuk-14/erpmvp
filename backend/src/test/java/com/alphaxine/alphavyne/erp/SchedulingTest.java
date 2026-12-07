package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Capacity and lead-time scheduling of production orders and capable-to-promise (PP, SD-002). The test routing is 30 minutes setup + 2 minutes per piece on one work centre. */
class SchedulingTest {
    Doc order(PpScenarioTest.Fix f, long qty, String dueDate) {
        Map<String, Object> h = ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", qty, "docDate", "2026-11-20", "currency", "INR");
        if (dueDate != null) h.put("dueDate", dueDate);
        return f.e.create("pp", PpDocTypes.PRODORDER, h, null);
    }

    @Test void ordersBookCapacityDayByDayAndTheNextOrderQueuesBehindThem() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        f.e.p.config().values.put("pp.sched.default_hours_per_day", 1L);   // 60 minutes a day
        LocalDate fri = LocalDate.parse("2026-11-20");
        Doc a = f.e.scheduling.scheduleOrder(order(f, 10, null).number(), fri, "t");
        assertEquals("2026-11-20", a.data().get("scheduledFinish"), "50 minutes fit on Friday");
        assertEquals(1L, a.data().get("leadTimeDays"));
        Doc b = f.e.scheduling.scheduleOrder(order(f, 10, null).number(), fri, "t");
        assertEquals("2026-11-20", b.data().get("scheduledStart"));
        assertEquals("2026-11-23", b.data().get("scheduledFinish"), "10 minutes Friday, 40 on Monday: the weekend is skipped");
        assertEquals(2L, b.data().get("leadTimeDays"));
        var cap = f.e.scheduling.capacity("1010", fri, 3);
        @SuppressWarnings("unchecked") var days = (List<Map<String, Object>>) cap.stream().filter(c -> "WC1".equals(c.get("workCentre"))).findFirst().orElseThrow().get("days");
        assertEquals(List.of("2026-11-20", "2026-11-23", "2026-11-24"), days.stream().map(d -> (String) d.get("date")).toList());
        assertEquals(10_000L, days.get(0).get("utilisationBp"), "Friday is full");
        assertEquals(6_666L, days.get(1).get("utilisationBp"), "Monday 40 of 60 minutes");
        assertEquals(0L, days.get(2).get("utilisationBp"));
        // scheduling an order again does not count its own earlier booking against itself
        Doc again = f.e.scheduling.scheduleOrder(b.number(), fri, "t");
        assertEquals("2026-11-23", again.data().get("scheduledFinish"));
    }

    @Test void aDueDateEarlierThanTheFinishFlagsTheOrderLateAndAClosedOrderCannotBeScheduled() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        f.e.p.config().values.put("pp.sched.default_hours_per_day", 1L);
        f.e.scheduling.scheduleOrder(order(f, 10, null).number(), LocalDate.parse("2026-11-20"), "t");
        Doc late = f.e.scheduling.scheduleOrder(order(f, 10, "2026-11-20").number(), LocalDate.parse("2026-11-20"), "t");
        assertEquals(true, late.data().get("scheduleLate"));
        f.e.p.config().values.put("pp.sched.queue_days", 1L);
        Doc q = order(f, 10, null);
        f.e.act("pp", PpDocTypes.PRODORDER, q.number(), "cancel", f.e.user);
        try { f.e.scheduling.scheduleOrder(q.number(), null, "t"); throw new AssertionError("expected refusal"); }
        catch (PlatformException.Conflict e) { assertTrue(e.getMessage().contains("no longer be scheduled")); }
    }

    @Test void capableToPromiseUsesTheRoutingAndTheLoadAlreadyBooked() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        f.e.p.config().values.put("pp.sched.default_hours_per_day", 1L);
        LocalDate fri = LocalDate.parse("2026-11-20");
        f.e.scheduling.scheduleOrder(order(f, 10, null).number(), fri, "t");
        f.e.scheduling.scheduleOrder(order(f, 10, null).number(), fri, "t");
        // 80 more pieces = 30 + 160 = 190 minutes: Mon 20 free, Tue 60, Wed 60, Thu 50
        assertEquals(LocalDate.parse("2026-11-26"), f.e.scheduling.finishDate(f.fg, "1010", 80_000, fri).orElseThrow());
        assertTrue(f.e.scheduling.finishDate(f.a, "1010", 1_000, fri).isEmpty(), "a raw material has no routing");
        // the sales promise: 20 pieces are on the two orders (SCHEDULED supply), more than that is capable-to-promise
        var p = f.e.salesOrders.promise(f.fg, "1010", 100_000, null, null, "1000");
        assertEquals("CAPABLE", p.status());
        // the sales promise starts today (Thursday 2026-11-19 on the test clock): Thu 60 free, Fri 0, Mon 20, Tue 60, Wed 50
        assertEquals(LocalDate.parse("2026-11-25"), p.date());
        assertEquals("production capacity", p.source());
        f.e.p.config().values.put("sd.atp.include_capable_to_promise", false);
        assertEquals("SHORT", f.e.salesOrders.promise(f.fg, "1010", 100_000, null, null, "1000").status());
    }
}
