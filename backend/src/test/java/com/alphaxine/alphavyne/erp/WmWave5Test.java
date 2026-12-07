package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.wm.internal.service.SlottingService;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave 5 WM: zone picking, executing slotting moves, cross-dock consolidation, dwell limit and candidates, replenishment requisitions (in-memory stores, advanceable clock). */
class WmWave5Test {
    static Doc zoned(WmEnv e, String code, int seq, String zone) {
        return e.create("wm", "BIN", ErpEnv.m("plant", "1010", "storageLocation", "0002", "binCode", code, "storageType", "STO", "sequence", seq, "zone", zone), null);
    }

    @Test void zonePickingSplitsTheRoutePerZoneInsteadOfOnePathForEveryone() {
        WmEnv e = WmEnv.create();
        zoned(e, "B1", 40, "ZONE-A"); zoned(e, "B2", 5, "ZONE-B");
        e.stock(e.m1, 30, "GR-1", "B1");
        e.stock(e.m2, 30, "GR-2", "B2");
        Doc plain = WmOpsTest.wave(e, "BATCH", new Object[] {"DL-1", e.m1, 10}, new Object[] {"DL-2", e.m2, 10});
        e.act("wm", "WAVE", plain.number(), "release", e.user);
        List<?> r0 = (List<?>) e.engine.get("wm", "WAVE", plain.number(), e.user).data().get("route");
        assertEquals("B2", ((Map<?, ?>) r0.get(0)).get("bin"), "one picker walks the nearest bin first");
        e.act("wm", "WAVE", plain.number(), "cancel", e.user);
        Doc w = e.create("wm", "WAVE", ErpEnv.m("plant", "1010", "storageLocation", "0002", "mode", "BATCH", "byZone", true), List.of(ErpEnv.m("reference", "DL-1", "material", e.m1, "qty", 10), ErpEnv.m("reference", "DL-2", "material", e.m2, "qty", 10)));
        e.act("wm", "WAVE", w.number(), "release", e.user);
        Doc rel = e.engine.get("wm", "WAVE", w.number(), e.user);
        List<?> route = (List<?>) rel.data().get("route");
        assertEquals("ZONE-A", ((Map<?, ?>) route.get(0)).get("zone"), "zones in name order, each its own picker");
        assertEquals("B1", ((Map<?, ?>) route.get(0)).get("bin"));
        assertEquals(2, ((List<?>) rel.data().get("zones")).size());
    }

    @Test void slottingMovesAreExecutedAsTransferTasksAndTheNextRecommendationIsEmpty() {
        WmEnv e = WmEnv.create();
        e.stock(e.m1, 40, "GR-1", "A3");
        e.stock(e.m2, 40, "GR-2", "A1");
        for (int i = 0; i < 5; i++) e.warehouse.pickTasks("1010", "0002", e.m1, 2_000, "DL-" + i, "t");
        e.warehouse.pickTasks("1010", "0002", e.m2, 1_000, "DL-X", "t");
        for (Doc t : e.tasks("PICK", "OPEN")) e.act("wm", "TASK", t.number(), "confirm", e.user);
        Map<String, Object> done = e.slotting.execute("1010", "0002", List.of(), e.user);
        List<?> made = (List<?>) done.get("tasks");
        assertEquals(2, made.size(), "a swap moves the occupant out and the fast mover in");
        List<Doc> tt = e.tasks("TRANSFER", "OPEN");
        assertEquals("SLOTTING", tt.get(0).data().get("reference"));
        Map<String, Object> again = e.slotting.execute("1010", "0002", List.of(), e.user);
        assertTrue(((List<?>) again.get("tasks")).isEmpty() && !((List<?>) again.get("skipped")).isEmpty(), "open slotting tasks are not duplicated");
        for (Doc t : tt) e.act("wm", "TASK", t.number(), "confirm", e.user);
        assertEquals(30, e.inBin(e.m1, "A1"), "what was left of m1 after the picks");
        assertEquals(39, e.inBin(e.m2, "A3"));
        assertTrue(e.slotting.recommend("1010", "0002").recommendations().stream().noneMatch(x -> x.material().equals(e.m1)), "m1 now sits in the nearest bin");
        Map<String, Object> next = e.slotting.execute("1010", "0002", List.of(), e.user);
        assertEquals(1, ((List<?>) next.get("tasks")).size(), "the slower item now moves up to the second-nearest bin");
        for (Doc t : e.tasks("TRANSFER", "OPEN")) e.act("wm", "TASK", t.number(), "confirm", e.user);
        assertEquals(39, e.inBin(e.m2, "A2"));
        assertThrows(PlatformException.Invalid.class, () -> e.slotting.execute("1010", "0002", List.of(), e.user), "nothing left to re-slot");
    }

    @Test void aCrossDockCanConsolidateSeveralReceiptsAndCancellingRestoresEachOfThem() {
        WmEnv e = WmEnv.create();
        e.warehouse.receive("1010", "0002", e.m1, 30_000, "GR-1", "t");
        e.warehouse.receive("1010", "0002", e.m1, 30_000, "GR-2", "t");
        Doc x = e.create("wm", "XDOCK", ErpEnv.m("plant", "1010", "storageLocation", "0002", "material", e.m1, "qty", 45, "inboundRef", "GR-1, GR-2", "outboundRef", "DL-5"), null);
        e.act("wm", "XDOCK", x.number(), "allocate", e.user);
        List<Doc> put = e.tasks("PUTAWAY", "OPEN");
        assertEquals(1, put.size(), "GR-1 went entirely, GR-2 keeps 15");
        assertEquals("GR-2", put.get(0).data().get("reference"));
        assertEquals(15, ((Number) put.get(0).data().get("qty")).intValue());
        assertEquals(2, ((List<?>) e.engine.get("wm", "XDOCK", x.number(), e.user).data().get("sources")).size());
        e.act("wm", "XDOCK", x.number(), "cancel", e.user);
        List<Doc> back = e.tasks("PUTAWAY", "OPEN");
        assertEquals(60, back.stream().mapToInt(t -> ((Number) t.data().get("qty")).intValue()).sum(), "all 60 wait for putaway again");
        assertEquals(List.of("GR-1", "GR-2"), back.stream().map(t -> (String) t.data().get("reference")).distinct().sorted().toList());
    }

    @Test void anAllocatedCrossDockWhoseMoveStaysOpenIsReportedAsOverdueAndOpenWavesNameCandidates() {
        WmEnv e = WmEnv.create();
        e.warehouse.receive("1010", "0002", e.m1, 30_000, "GR-1", "t");
        e.warehouse.receive("1010", "0002", e.m2, 40_000, "GR-3", "t");
        WmOpsTest.wave(e, "DISCRETE", new Object[] {"DL-9", e.m2, 25});
        List<Map<String, Object>> cand = e.xdock.candidates("1010", "0002");
        assertEquals(1, cand.size());
        assertEquals("GR-3", cand.get(0).get("inboundRef"));
        assertEquals("DL-9", cand.get(0).get("outboundRef"));
        assertEquals(25_000L, Data.lng(cand.get(0), "qtyMilli"));
        Doc x = e.create("wm", "XDOCK", ErpEnv.m("plant", "1010", "storageLocation", "0002", "material", e.m1, "qty", 10, "inboundRef", "GR-1", "outboundRef", "DL-5"), null);
        e.act("wm", "XDOCK", x.number(), "allocate", e.user);
        assertEquals(0L, Data.lng(e.xdock.dwell("1010", "0002"), "overdue"));
        e.clock.advance(Duration.ofHours(30));
        Map<String, Object> d = e.xdock.dwell("1010", "0002");
        assertEquals(1L, Data.lng(d, "overdue"));
        assertEquals(30L, Data.lng((Map<String, Object>) ((List<?>) d.get("rows")).get(0), "ageHours"));
        e.act("wm", "TASK", e.tasks("CROSSDOCK", "OPEN").get(0).number(), "confirm", e.user);
        assertEquals(0L, Data.lng(e.xdock.dwell("1010", "0002"), "open"), "a confirmed move leaves the list");
    }

    @Test void replenishmentSuggestionsBecomeOneDraftRequisitionThatIsNotRequestedTwice() {
        WmEnv e = WmEnv.create();
        e.stock(e.m1, 100, "GR-1", "A1");
        for (int d = 0; d < 10; d++) {
            e.warehouse.pickTasks("1010", "0002", e.m1, 5_000, "DL-" + d, "t");
            for (Doc t : e.tasks("PICK", "OPEN")) e.act("wm", "TASK", t.number(), "confirm", e.user);
            e.warehouse.issue("1010", "0002", e.m1, 5_000, "DL-" + d, "t");
            e.clock.advance(Duration.ofDays(1));
        }
        e.warehouse.pickTasks("1010", "0002", e.m1, 46_000, "DL-BIG", "t");
        for (Doc t : e.tasks("PICK", "OPEN")) e.act("wm", "TASK", t.number(), "confirm", e.user);
        List<Map<String, Object>> pv = e.requisitions.preview("1010", "0002", e.user);
        assertEquals(1, pv.size());
        long ask = Data.lng(pv.get(0), "toRequestMilli");
        assertTrue(ask > 0, pv.toString());
        Doc pr = e.requisitions.create("1010", "0002", "1000", e.user);
        assertEquals("DRAFT", pr.status());
        assertEquals(ask, com.alphaxine.alphavyne.platform.common.records.Qty.milli(Data.lines(pr.data()).get(0).get("qty")));
        assertEquals(0L, Data.lng(e.requisitions.preview("1010", "0002", e.user).get(0), "toRequestMilli"), "the draft already holds it");
        assertThrows(PlatformException.Invalid.class, () -> e.requisitions.create("1010", "0002", "1000", e.user));
    }
}
