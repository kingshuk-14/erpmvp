package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.wm.internal.service.InventoryInsightService;
import com.alphaxine.alphavyne.wm.internal.service.SlottingService;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** WM-003 wave/batch picking and slotting, WM-004 cross-docking, WM-005 visibility and replenishment (in-memory stores, advanceable clock). */
class WmOpsTest {
    static Doc wave(WmEnv e, String mode, Object[]... lines) {
        List<Map<String, Object>> ls = new java.util.ArrayList<>();
        for (Object[] l : lines) ls.add(ErpEnv.m("reference", l[0], "material", l[1], "qty", l[2]));
        return e.create("wm", "WAVE", ErpEnv.m("plant", "1010", "storageLocation", "0002", "mode", mode), ls);
    }

    @Test void aBatchWaveRoutesOnePickPerBinAndSplitsTheTotalBackToTheOrders() {
        WmEnv e = WmEnv.create();
        e.stock(e.m1, 30, "GR-1", "A1");   // A1 sequence 10 and A2 sequence 20 get 30 each of m1; the pick path starts at A1
        e.stock(e.m1, 30, "GR-2", "A2");
        Doc w = wave(e, "BATCH", new Object[] {"DL-1", e.m1, 20}, new Object[] {"DL-2", e.m1, 25}, new Object[] {"DL-3", e.m1, 10});
        e.act("wm", "WAVE", w.number(), "release", e.user);
        Doc r = e.engine.get("wm", "WAVE", w.number(), e.user);
        assertEquals("RELEASED", r.status());
        assertEquals(2L, Data.lng(r.data(), "pickStops"), "55 units: 30 from A1 and 25 from A2");
        List<?> route = (List<?>) r.data().get("route");
        assertEquals("A1", ((Map<?, ?>) route.get(0)).get("bin"), "pick path order: nearest bin first");
        assertEquals(3L, Data.lng(r.data(), "stopsIfDiscrete"), "picked line by line: one stop per order line");
        assertEquals(1L, Data.lng(r.data(), "stopsSaved"));
        assertEquals(3, ((List<?>) r.data().get("sortList")).size());
        assertThrows(PlatformException.Invalid.class, () -> e.act("wm", "WAVE", w.number(), "complete", e.user), "open tasks");
        for (Doc t : e.tasks("PICK", "OPEN")) e.act("wm", "TASK", t.number(), "confirm", e.user);
        e.act("wm", "WAVE", w.number(), "complete", e.user);
        assertEquals(55, e.inBin(e.m1, "I1"));
        assertThrows(PlatformException.class, () -> e.act("wm", "WAVE", w.number(), "cancel", e.user), "completed waves cannot be cancelled");
    }

    @Test void aWaveIsReleasedWholeOrNotAtAllAndCancellingFreesTheReservations() {
        WmEnv e = WmEnv.create();
        e.stock(e.m1, 40, "GR-1", "A1");
        Doc big = wave(e, "BATCH", new Object[] {"DL-1", e.m1, 30}, new Object[] {"DL-2", e.m2, 5});
        assertThrows(PlatformException.Invalid.class, () -> e.act("wm", "WAVE", big.number(), "release", e.user), "m2 has no stock: nothing at all is released");
        assertEquals(0, e.tasks("PICK", "OPEN").size());
        Doc w = wave(e, "DISCRETE", new Object[] {"DL-1", e.m1, 15}, new Object[] {"DL-2", e.m1, 15});
        e.act("wm", "WAVE", w.number(), "release", e.user);
        assertEquals(2, e.tasks("PICK", "OPEN").size(), "discrete: one pick per line");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("wm", "WAVE", ErpEnv.m("plant", "1010", "storageLocation", "0002", "mode", "BATCH"), List.of(ErpEnv.m("reference", "X", "material", e.m1, "qty", 0)), e.user), "zero quantity");
        Doc second = wave(e, "BATCH", new Object[] {"DL-9", e.m1, 15});
        assertThrows(PlatformException.Invalid.class, () -> e.act("wm", "WAVE", second.number(), "release", e.user), "the first wave reserved 30 of 40");
        e.act("wm", "WAVE", w.number(), "cancel", e.user);
        assertEquals(0, e.tasks("PICK", "OPEN").size());
        e.act("wm", "WAVE", second.number(), "release", e.user);
    }

    @Test void slottingMovesFastMoversNearerAndSaysWhatItWouldSwap() {
        WmEnv e = WmEnv.create();
        e.stock(e.m1, 40, "GR-1", "A3");   // slow mover m1 sits in the nearest bin A1?  no: A3 is the farthest (sequence 30)
        e.stock(e.m2, 40, "GR-2", "A1");   // m2 holds the nearest bin
        for (int i = 0; i < 5; i++) { e.warehouse.pickTasks("1010", "0002", e.m1, 2_000, "DL-" + i, "t"); }
        e.warehouse.pickTasks("1010", "0002", e.m2, 1_000, "DL-X", "t");
        for (Doc t : e.tasks("PICK", "OPEN")) e.act("wm", "TASK", t.number(), "confirm", e.user);
        SlottingService.Result r = e.slotting.recommend("1010", "0002");
        assertEquals(6, r.pickTasks());
        SlottingService.Recommendation m1 = r.recommendations().stream().filter(x -> x.material().equals(e.m1)).findFirst().orElseThrow();
        assertEquals("A", m1.abcClass()); assertEquals("A3", m1.currentBin()); assertEquals("A1", m1.suggestedBin()); assertEquals("SWAP", m1.action()); assertEquals(e.m2, m1.occupant());
        assertTrue(m1.reason().contains("5 picks"), m1.reason());
        // history older than the look-back window is ignored
        e.clock.advance(Duration.ofDays(120));
        assertEquals(0, e.slotting.recommend("1010", "0002").pickTasks());
    }

    @Test void crossDockingReplacesPutawayByADockToDockMoveAndCancelRestoresIt() {
        WmEnv e = WmEnv.create();
        e.warehouse.receive("1010", "0002", e.m1, 50_000, "GR-1", "t");
        Doc x = e.create("wm", "XDOCK", ErpEnv.m("plant", "1010", "storageLocation", "0002", "material", e.m1, "qty", 20, "inboundRef", "GR-1", "outboundRef", "DL-77"), null);
        Doc tooMuch = e.create("wm", "XDOCK", ErpEnv.m("plant", "1010", "storageLocation", "0002", "material", e.m1, "qty", 80, "inboundRef", "GR-1", "outboundRef", "DL-78"), null);
        assertThrows(PlatformException.Invalid.class, () -> e.act("wm", "XDOCK", tooMuch.number(), "allocate", e.user), "only 50 wait for putaway");
        e.act("wm", "XDOCK", x.number(), "allocate", e.user);
        Doc a = e.engine.get("wm", "XDOCK", x.number(), e.user);
        assertEquals("ALLOCATED", a.status());
        List<Doc> put = e.tasks("PUTAWAY", "OPEN");
        assertEquals(1, put.size()); assertEquals(30, ((Number) put.get(0).data().get("qty")).intValue(), "the putaway task shrank by the cross-docked quantity");
        Doc cd = e.tasks("CROSSDOCK", "OPEN").get(0);
        assertEquals("R1", cd.data().get("fromBin")); assertEquals("I1", cd.data().get("toBin")); assertEquals("DL-77", cd.data().get("reference"));
        assertThrows(PlatformException.Invalid.class, () -> e.act("wm", "XDOCK", x.number(), "dispatch", e.user), "task not confirmed yet");
        e.act("wm", "TASK", cd.number(), "confirm", e.user);
        assertEquals(20, e.inBin(e.m1, "I1")); assertEquals(30, e.inBin(e.m1, "R1"));
        e.act("wm", "XDOCK", x.number(), "dispatch", e.user);
        assertThrows(PlatformException.class, () -> e.act("wm", "XDOCK", x.number(), "cancel", e.user), "dispatched cross-docks cannot be cancelled");
        // the staged goods are consumed by the normal goods issue
        e.warehouse.issue("1010", "0002", e.m1, 20_000, "DL-77", "t");
        assertEquals(0, e.inBin(e.m1, "I1"));
        // cancel before the move restores the putaway
        Doc y = e.create("wm", "XDOCK", ErpEnv.m("plant", "1010", "storageLocation", "0002", "material", e.m1, "qty", 30, "inboundRef", "GR-1", "outboundRef", "DL-79"), null);
        e.act("wm", "XDOCK", y.number(), "allocate", e.user);
        assertEquals(0, e.tasks("PUTAWAY", "OPEN").size(), "all of GR-1 was cross-docked");
        e.act("wm", "XDOCK", y.number(), "cancel", e.user);
        assertEquals(30, ((Number) e.tasks("PUTAWAY", "OPEN").get(0).data().get("qty")).intValue());
        assertEquals(0, e.tasks("CROSSDOCK", "OPEN").size());
    }

    @Test void visibilityIsLiveAndReplenishmentUsesDemandStatisticsThenTheStubProvider() {
        WmEnv e = WmEnv.create();
        e.bin("PF", "STO", 40, 5, e.m2);   // a fixed pick-face for m2
        e.stock(e.m1, 100, "GR-1", "A1");
        e.stock(e.m2, 100, "GR-2", "A2");
        InventoryInsightService.Visibility v0 = e.insight.visibility("1010", "0002", e.m1, p -> true);
        assertEquals(100_000, v0.positions().get(0).storageMilli()); assertEquals(0, v0.positions().get(0).issuingMilli());
        // 10 days of demand for m1: 5 a day, with two heavier days
        for (int d = 0; d < 10; d++) {
            e.warehouse.pickTasks("1010", "0002", e.m1, (d == 3 || d == 6 ? 9_000 : 5_000), "DL-" + d, "t");
            for (Doc t : e.tasks("PICK", "OPEN")) e.act("wm", "TASK", t.number(), "confirm", e.user);
            e.warehouse.issue("1010", "0002", e.m1, (d == 3 || d == 6 ? 9_000 : 5_000), "DL-" + d, "t");
            e.clock.advance(Duration.ofDays(1));
        }
        InventoryInsightService.Visibility v1 = e.insight.visibility("1010", "0002", e.m1, p -> true);
        assertEquals(100_000 - 58_000, v1.positions().get(0).storageMilli(), "live: the picks are reflected at once");
        assertEquals(10, v1.recent().size() >= 10 ? 10 : v1.recent().size());
        assertTrue(v1.recent().get(0).at().compareTo(v1.recent().get(1).at()) >= 0, "most recent first");
        assertEquals(0, e.insight.visibility("2020", null, null, p -> true).positions().size());
        assertEquals(0, e.insight.visibility("1010", "0002", e.m1, p -> false).positions().size(), "plants outside the scope are left out");
        // m1: mean 5.8 per day over the 28-day window is 58/28 = 2.07; lead 7 d: ROP = mean*7 + z*sigma*sqrt(7)
        InventoryInsightService.Replenishment r0 = e.insight.replenishment("1010", "0002");
        assertEquals("BASELINE", r0.provider());
        long onHand = 42_000;
        // position 42 is above the reorder point of about 14.5 + safety stock, so no REORDER yet
        assertTrue(r0.suggestions().stream().noneMatch(s -> s.kind().equals("REORDER")), r0.suggestions().toString());
        // the pick-face PF is empty: refill from the reserve bin holding m2 (A2)
        InventoryInsightService.Suggestion pf = r0.suggestions().stream().filter(s -> s.kind().equals("PICKFACE")).findFirst().orElseThrow();
        assertEquals("PF", pf.toBin()); assertEquals("A2", pf.fromBin()); assertEquals(40_000, pf.suggestedQtyMilli());
        List<Doc> tasks = e.insight.createRefillTasks("1010", "0002", e.user);
        assertEquals(1, tasks.size());
        assertThrows(PlatformException.Invalid.class, () -> e.insight.createRefillTasks("1010", "0002", e.user), "the open refill counts as inbound: nothing more to suggest");
        // run the position down below the reorder point: the suggestion orders up to the target
        e.warehouse.pickTasks("1010", "0002", e.m1, 38_000, "DL-BIG", "t");
        for (Doc t : e.tasks("PICK", "OPEN")) if ("DL-BIG".equals(t.data().get("reference"))) e.act("wm", "TASK", t.number(), "confirm", e.user);
        InventoryInsightService.Suggestion re = e.insight.replenishment("1010", "0002").suggestions().stream().filter(s -> s.kind().equals("REORDER") && s.material().equals(e.m1)).findFirst().orElseThrow();
        assertEquals(4_000, re.positionMilli());
        assertTrue(re.reorderPointMilli() > re.meanPerDayMilli() * 7 - 10 && re.safetyStockMilli() > 0, re.toString());
        assertEquals(re.orderUpToMilli() - 4_000, re.suggestedQtyMilli());
        // the provider seam: STUB is selected by config, and an unknown provider falls back with a note
        e.p.config().values.put("wm.replen.provider", "STUB");
        InventoryInsightService.Replenishment rs = e.insight.replenishment("1010", "0002");
        assertEquals("STUB", rs.provider()); assertTrue(rs.suggestions().stream().anyMatch(s -> "stub-ewma-1".equals(s.model())));
        e.p.config().values.put("wm.replen.provider", "ACME-AI");
        InventoryInsightService.Replenishment rf = e.insight.replenishment("1010", "0002");
        assertEquals("BASELINE", rf.provider()); assertTrue(rf.notes().get(0).contains("ACME-AI"));
    }
}
