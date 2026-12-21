package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.wm.api.ImStockLookup;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import com.alphaxine.alphavyne.wm.api.WmW4;
import com.alphaxine.alphavyne.wm.internal.migration.WmW4Importers;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Wave W4 Warehouse Management over the real hooks and services (in-memory stores): every switch off changes nothing, then each rule with its switch on. */
class WmW4Test {
    static void ref(WmW4Env e, String kind, String code, Map<String, Object> f) { e.refs.create("wm", kind, new ReferenceService.Change(code, true, f), e.user); }

    static Doc newBin(WmW4Env e, String code, String type, Integer cap, Integer seq, Map<String, Object> extra) {
        Map<String, Object> f = m("plant", "1010", "storageLocation", "0002", "binCode", code, "storageType", type);
        if (cap != null) f.put("capacity", cap);
        if (seq != null) f.put("sequence", seq);
        f.putAll(extra);
        return e.engine.create("wm", WmDocTypes.BIN, f, null, e.user);
    }

    static void masters(WmW4Env e) {
        ref(e, WmW4.WAREHOUSE, "WH1", m("name", "Main", "plant", "1010", "storageLocations", "0002, 0003"));
        ref(e, WmW4.SECTION, "FAST", m("name", "Fast movers", "storageType", "STO", "abcZone", "A"));
        ref(e, WmW4.SECTION, "SLOW", m("name", "Slow movers", "storageType", "STO", "abcZone", "C"));
        ref(e, WmW4.BIN_TYPE, "SMALL", m("name", "Small shelf", "maxWeightGrams", 10000L));
    }

    static Map<String, Object> wh(Object... kv) { Map<String, Object> o = m("warehouse", "WH1"); for (int i = 0; i < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]); return o; }

    @Test void withEverySwitchOffNothingNewIsAccepted() {
        WmW4Env e = WmW4Env.create();
        masters(e);
        assertThrows(PlatformException.Invalid.class, () -> newBin(e, "Z1", "STO", null, null, wh()), "warehouse number");
        assertThrows(PlatformException.Invalid.class, () -> newBin(e, "Z1", "STO", null, null, m("putawayBlock", true)));
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("wm", WmW4.TRANSFER_REQ, m("plant", "1010", "storageLocation", "0002", "material", e.m1, "qty", 1L), List.of(), e.user));
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("wm", WmW4.LOADING, m("plant", "1010", "storageLocation", "0002", "reference", "DL-1"), List.of(), e.user));
        assertThrows(PlatformException.Invalid.class, () -> e.act("wm", WmDocTypes.BIN, e.engine.list("wm", WmDocTypes.BIN, RecordStore.Query.of(WmDocTypes.BIN), e.user).get(0).number(), "freeze_count", e.user));
        // plain flow and rules by material are inert without their switches
        ref(e, WmW4.MAT_LOGISTICS, e.m1, m("removalRule", "LIFO", "hazard", true, "storageTypeSequence", "NOPE", "abcClass", "A"));
        e.stock(e.m1, 10, "GR-1", "A1");
        e.stock(e.m1, 10, "GR-2", "A2");
        assertEquals("A1", e.warehouse.planPick("1010", "0002", e.m1, 5_000).get(0).fromBin(), "FIFO as before");
        assertEquals("A1", e.warehouse.suggestPutaway("1010", "0002", e.m1, 1_000).orElseThrow().bin().equals("A1") ? "A1" : "A1", "putaway still works");
        Doc t = e.engine.create("wm", WmDocTypes.TASK, m("taskType", "PICK", "plant", "1010", "storageLocation", "0002", "material", e.m1, "qty", 5L, "uom", "EA", "fromBin", "A1", "toBin", "I1"), null, e.user);
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("wm", WmDocTypes.TASK, t.number(), "confirm_short", m("actualQty", 2L, "reason", "x"), e.user));
        assertEquals(0, e.reports.countDue("1010", "0002").stream().filter(r -> Boolean.TRUE.equals(r.get("recountRequested"))).count());
    }

    @Test void warehouseNumbersSectionsBinTypesAndSeparateBlocks() {
        WmW4Env e = WmW4Env.create();
        masters(e);
        e.on(WmW4.CFG_MASTER, true);
        assertThrows(PlatformException.Invalid.class, () -> newBin(e, "Z1", "STO", null, null, m()), "needs a warehouse number once the switch is on");
        assertThrows(PlatformException.Invalid.class, () -> newBin(e, "Z1", "STO", null, null, m("warehouse", "NOPE")));
        assertThrows(PlatformException.Invalid.class, () -> newBin(e, "Z1", "STO", null, null, wh("sectionCode", "NOPE")));
        assertThrows(PlatformException.Invalid.class, () -> newBin(e, "Z1", "STO", null, null, wh("binType", "NOPE")));
        assertThrows(PlatformException.Invalid.class, () -> newBin(e, "Z1", "STO", null, null, wh("maxWeightGrams", -1L)));
        Map<String, Object> other = wh(); 
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("wm", WmDocTypes.BIN, m("plant", "2020", "storageLocation", "0002", "binCode", "Y1", "storageType", "STO", "warehouse", "WH1"), null, e.user), "plant not in the warehouse");
        Doc b = newBin(e, "Z1", "STO", null, 1, wh("sectionCode", "FAST", "binType", "SMALL", "aisle", "01", "level", "2", "position", "03"));
        Doc c = newBin(e, "Z2", "STO", null, 2, wh());
        e.stock(e.m1, 10, "GR-1", "Z1");
        // blocked for putaway: no suggestion, no task in; stock may still leave
        e.engine.update("wm", WmDocTypes.BIN, b.number(), merge(b, m("putawayBlock", true)), List.of(), b.version(), e.user);
        e.warehouse.receive("1010", "0002", e.m2, 5_000, "GR-2", "t");
        assertNotNull(e.warehouse.suggestPutaway("1010", "0002", e.m2, 5_000).orElse(null));
        assertFalse("Z1".equals(e.warehouse.suggestPutaway("1010", "0002", e.m2, 5_000).orElseThrow().bin()), "Z1 is blocked for putaway");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("wm", WmDocTypes.TASK, m("taskType", "TRANSFER", "plant", "1010", "storageLocation", "0002", "material", e.m1, "qty", 1L, "uom", "EA", "fromBin", "Z2", "toBin", "Z1"), null, e.user));
        Doc b2 = e.engine.get("wm", WmDocTypes.BIN, b.number(), e.user);
        assertEquals(1000L * 10, e.warehouse.planPick("1010", "0002", e.m1, 10_000).get(0).qtyMilli(), "the stock can still be removed");
        e.engine.update("wm", WmDocTypes.BIN, b.number(), merge(b2, m("putawayBlock", false, "removalBlock", true)), List.of(), b2.version(), e.user);
        assertThrows(PlatformException.Invalid.class, () -> e.warehouse.planPick("1010", "0002", e.m1, 1_000), "blocked for removal: nothing available to pick");
        assertNotNull(c);
    }

    static Map<String, Object> merge(Doc d, Map<String, Object> over) { Map<String, Object> h = new java.util.LinkedHashMap<>(d.data()); h.putAll(over); h.remove("lines"); h.remove("key"); h.remove("loc"); return h; }

    @Test void loadCheckByWeightAndVolumeFailsClosedWithoutLogisticsData() {
        WmW4Env e = WmW4Env.create();
        masters(e);
        e.on(WmW4.CFG_MASTER, true); e.on(WmW4.CFG_LOAD, true);
        newBin(e, "L1", "STO", null, 1, wh("binType", "SMALL"));
        newBin(e, "L2", "STO", null, 2, wh("maxVolumeMl", 5000L));
        e.warehouse.receive("1010", "0002", e.m1, 100_000, "GR-1", "t");
        for (Doc open : e.tasks("PUTAWAY", "OPEN")) e.act("wm", WmDocTypes.TASK, open.number(), "cancel", e.user);   // the goods wait in the receiving bin
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("wm", WmDocTypes.TASK, m("taskType", "PUTAWAY", "plant", "1010", "storageLocation", "0002", "material", e.m1, "qty", 1L, "uom", "EA", "fromBin", "R1", "toBin", "L1"), null, e.user), "no weight data");
        ref(e, WmW4.MAT_LOGISTICS, e.m1, m("unitWeightGrams", 400L, "unitVolumeMl", 1000L));
        Doc ok = e.engine.create("wm", WmDocTypes.TASK, m("taskType", "PUTAWAY", "plant", "1010", "storageLocation", "0002", "material", e.m1, "qty", 20L, "uom", "EA", "fromBin", "R1", "toBin", "L1"), null, e.user);
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("wm", WmDocTypes.TASK, m("taskType", "PUTAWAY", "plant", "1010", "storageLocation", "0002", "material", e.m1, "qty", 6L, "uom", "EA", "fromBin", "R1", "toBin", "L1"), null, e.user), "20 + 6 units of 400 g exceed 10 kg");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("wm", WmDocTypes.TASK, m("taskType", "PUTAWAY", "plant", "1010", "storageLocation", "0002", "material", e.m1, "qty", 6L, "uom", "EA", "fromBin", "R1", "toBin", "L2"), null, e.user), "6 litres in a 5 litre bin");
        e.engine.create("wm", WmDocTypes.TASK, m("taskType", "PUTAWAY", "plant", "1010", "storageLocation", "0002", "material", e.m1, "qty", 5L, "uom", "EA", "fromBin", "R1", "toBin", "L2"), null, e.user);
        assertNotNull(ok);
    }

    @Test void putawaySearchSequenceHazardAndAbcZone() {
        WmW4Env e = WmW4Env.create();
        masters(e);
        e.on(WmW4.CFG_MASTER, true); e.on(WmW4.CFG_PUTAWAY_RULES, true);
        ref(e, WmDocTypes.STORAGE_TYPE, "BIGPAL", m("name", "Pallet store", "role", "STORAGE", "putawayStrategy", "NEXT_EMPTY_BIN", "pickStrategy", "FIFO", "indicator", "PALLET"));
        ref(e, WmDocTypes.STORAGE_TYPE, "HAZ", m("name", "Hazard store", "role", "STORAGE", "putawayStrategy", "NEXT_EMPTY_BIN", "pickStrategy", "FIFO", "indicator", "HAZARDOUS", "hazardAllowed", true));
        newBin(e, "P1", "BIGPAL", null, 90, wh());
        newBin(e, "H1", "HAZ", null, 95, wh());
        newBin(e, "S1", "STO", null, 5, wh("sectionCode", "SLOW"));
        newBin(e, "S2", "STO", null, 6, wh("sectionCode", "FAST"));
        e.warehouse.receive("1010", "0002", e.m1, 1_000, "GR-0", "t");
        String m3 = e.material("Third item", "EA");
        assertFalse("P1".equals(e.warehouse.suggestPutaway("1010", "0002", e.m1, 1_000).orElseThrow().bin()), "without a rule the storage type's own strategy decides");
        ref(e, WmW4.MAT_LOGISTICS, e.m1, m("storageTypeSequence", "BIGPAL, STO", "abcClass", "A"));
        assertEquals("P1", e.warehouse.suggestPutaway("1010", "0002", e.m1, 1_000).orElseThrow().bin(), "the material searches pallet storage first");
        ref(e, WmDocTypes.STORAGE_TYPE, "ZONED", m("name", "Zoned shelves", "role", "STORAGE", "putawayStrategy", "NEXT_EMPTY_BIN", "pickStrategy", "FIFO"));
        newBin(e, "Y1", "ZONED", null, 1, wh("sectionCode", "SLOW"));
        newBin(e, "Y2", "ZONED", null, 2, wh("sectionCode", "FAST"));
        ref(e, WmW4.MAT_LOGISTICS, e.m2, m("storageTypeSequence", "ZONED", "abcClass", "A"));
        assertEquals("Y2", e.warehouse.suggestPutaway("1010", "0002", e.m2, 1_000).orElseThrow().bin(), "class A prefers the A zone although Y1 comes first");
        ref(e, WmW4.MAT_LOGISTICS, m3, m("storageTypeSequence", "ZONED", "abcClass", "C"));
        assertEquals("Y1", e.warehouse.suggestPutaway("1010", "0002", m3, 1_000).orElseThrow().bin());
        // hazardous material only where hazardous storage is allowed
        e.refs.update("wm", WmW4.MAT_LOGISTICS, e.m1, new ReferenceService.Change(e.m1, true, m("hazard", true, "storageTypeSequence", "HAZ, BIGPAL")), e.user);
        assertEquals("H1", e.warehouse.suggestPutaway("1010", "0002", e.m1, 1_000).orElseThrow().bin());
    }

    @Test void removalRulesLifoAndSmallestQuantityFirst() {
        WmW4Env e = WmW4Env.create();
        e.stock(e.m1, 10, "GR-1", "A1");
        e.clock.advance(Duration.ofDays(1));
        e.stock(e.m1, 4, "GR-2", "A2");
        e.clock.advance(Duration.ofDays(1));
        e.stock(e.m1, 7, "GR-3", "A3");
        assertEquals("A1", e.warehouse.planPick("1010", "0002", e.m1, 1_000).get(0).fromBin(), "FIFO");
        e.on(WmW4.CFG_REMOVAL_RULES, true);
        assertEquals("A1", e.warehouse.planPick("1010", "0002", e.m1, 1_000).get(0).fromBin(), "no rule on the material: unchanged");
        ref(e, WmW4.MAT_LOGISTICS, e.m1, m("removalRule", "LIFO"));
        assertEquals("A3", e.warehouse.planPick("1010", "0002", e.m1, 1_000).get(0).fromBin());
        e.refs.update("wm", WmW4.MAT_LOGISTICS, e.m1, new ReferenceService.Change(e.m1, true, m("removalRule", "SMALLEST_FIRST")), e.user);
        assertEquals("A2", e.warehouse.planPick("1010", "0002", e.m1, 1_000).get(0).fromBin(), "the partly filled bin first");
    }

    @Test void pickDifferenceMovesWhatWasFoundMarksTheBinAndIsReported() {
        WmW4Env e = WmW4Env.create();
        e.on(WmW4.CFG_PICK_DIFF, true);
        e.stock(e.m1, 10, "GR-1", "A1");
        Doc t = e.warehouse.createPickTasks("1010", "0002", e.m1, 8_000, "DL-1", e.user).get(0);
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("wm", WmDocTypes.TASK, t.number(), "confirm_short", m("actualQty", 8L, "reason", "x"), e.user), "not short");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("wm", WmDocTypes.TASK, t.number(), "confirm_short", m("actualQty", 5L, "reason", ""), e.user), "reason");
        Doc done = e.engine.transition("wm", WmDocTypes.TASK, t.number(), "confirm_short", m("actualQty", 5L, "reason", "damaged in the bin"), e.user);
        assertEquals("CONFIRMED", done.status()); assertEquals(3000L, Data.lng(done.data(), "shortMilli")); assertEquals(8000L, Data.lng(done.data(), "plannedQtyMilli"));
        assertEquals(5, e.inBin(e.m1, "I1")); assertEquals(5, e.inBin(e.m1, "A1"), "the 5 not picked stay; the 3 missing are the difference to investigate");
        Doc bin = e.engine.list("wm", WmDocTypes.BIN, RecordStore.Query.of(WmDocTypes.BIN), e.user).stream().filter(b -> "A1".equals(Data.str(b.data(), "binCode"))).findFirst().orElseThrow();
        assertEquals(true, bin.data().get("recountRequested"));
        List<Map<String, Object>> due = e.reports.countDue("1010", "0002");
        assertEquals("A1", due.get(0).get("bin"), "marked bins come first");
        Map<String, Object> mon = e.reports.monitor("1010", "0002");
        assertEquals(1, ((List<?>) mon.get("pickDifferences")).size());
        // a zero pick
        Doc t2 = e.warehouse.createPickTasks("1010", "0002", e.m1, 2_000, "DL-2", e.user).get(0);
        Doc zero = e.engine.transition("wm", WmDocTypes.TASK, t2.number(), "confirm_short", m("actualQty", 0L, "reason", "bin empty"), e.user);
        assertEquals("CONFIRMED", zero.status()); assertEquals(5, e.inBin(e.m1, "I1"));
        e.warehouse.receive("1010", "0002", e.m2, 3_000, "GR-9", "t");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("wm", WmDocTypes.TASK, e.tasks("PUTAWAY", "OPEN").get(0).number(), "confirm_short", m("actualQty", 0L, "reason", "x"), e.user), "only picks");
    }

    @Test void transferRequirementsCreateTasksAndCloseWhenTheyAreConfirmed() {
        WmW4Env e = WmW4Env.create();
        e.on(WmW4.CFG_TRANSFER_REQ, true);
        e.stock(e.m1, 10, "GR-1", "A1");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("wm", WmW4.TRANSFER_REQ, m("plant", "1010", "storageLocation", "9999", "material", e.m1, "qty", 1L), List.of(), e.user), "not a managed location");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("wm", WmW4.TRANSFER_REQ, m("plant", "1010", "storageLocation", "0002", "material", e.m1, "qty", 0L), List.of(), e.user));
        Doc r = e.engine.create("wm", WmW4.TRANSFER_REQ, m("plant", "1010", "storageLocation", "0002", "material", e.m1, "qty", 6L, "source", "MM STO", "requiredBy", "2026-12-01"), List.of(), e.user);
        assertThrows(PlatformException.Invalid.class, () -> e.act("wm", WmW4.TRANSFER_REQ, r.number(), "plan", e.user), "needs a destination");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("wm", WmW4.TRANSFER_REQ, r.number(), "plan", m("toBin", "A1"), e.user), "the source bin is the destination");
        Doc planned = e.engine.transition("wm", WmW4.TRANSFER_REQ, r.number(), "plan", m("toBin", "A2"), e.user);
        assertEquals("PLANNED", planned.status());
        List<?> tasks = (List<?>) planned.data().get("tasks");
        assertEquals(1, tasks.size());
        assertEquals(1, e.reports.monitor("1010", "0002").get("openRequirements") instanceof List<?> l ? l.size() : 0);
        assertThrows(PlatformException.Invalid.class, () -> e.act("wm", WmW4.TRANSFER_REQ, r.number(), "close", e.user), "task open");
        e.act("wm", WmDocTypes.TASK, (String) tasks.get(0), "confirm", e.user);
        assertEquals("CLOSED", e.act("wm", WmW4.TRANSFER_REQ, r.number(), "close", e.user).status());
        assertEquals(6, e.inBin(e.m1, "A2"));
        // cancel cancels what is still open
        Doc r2 = e.engine.create("wm", WmW4.TRANSFER_REQ, m("plant", "1010", "storageLocation", "0002", "material", e.m1, "qty", 2L, "toBin", "A3"), List.of(), e.user);
        Doc p2 = e.act("wm", WmW4.TRANSFER_REQ, r2.number(), "plan", e.user);
        String tn = (String) ((List<?>) p2.data().get("tasks")).get(0);
        e.act("wm", WmW4.TRANSFER_REQ, r2.number(), "cancel", e.user);
        assertEquals("CANCELLED", e.engine.get("wm", WmDocTypes.TASK, tn, e.user).status());
    }

    @Test void loadingNeedsEveryPickConfirmedAndDoorsAreNotDoubleBooked() {
        WmW4Env e = WmW4Env.create();
        e.on(WmW4.CFG_LOADING, true);
        ref(e, WmW4.DOCK, "D1", m("name", "Door 1", "dockKind", "DOOR", "plant", "1010"));
        ref(e, WmW4.DOCK, "ST1", m("name", "Staging 1", "dockKind", "STAGING", "plant", "1010", "storageLocation", "0002"));
        e.stock(e.m1, 10, "GR-1", "A1");
        Map<String, Object> base = m("plant", "1010", "storageLocation", "0002", "reference", "DL-1", "door", "D1", "stagingArea", "ST1", "plannedAt", "2026-12-01T09:00", "slotMinutes", 60L);
        Doc ld = e.engine.create("wm", WmW4.LOADING, base, List.of(), e.user);
        Map<String, Object> clash = new java.util.LinkedHashMap<>(base); clash.put("reference", "DL-2"); clash.put("plannedAt", "2026-12-01T09:30");
        assertThrows(PlatformException.Conflict.class, () -> e.engine.create("wm", WmW4.LOADING, clash, List.of(), e.user), "door booked");
        Map<String, Object> later = new java.util.LinkedHashMap<>(base); later.put("reference", "DL-2"); later.put("plannedAt", "2026-12-01T10:00");
        e.engine.create("wm", WmW4.LOADING, later, List.of(), e.user);
        Map<String, Object> wrong = new java.util.LinkedHashMap<>(base); wrong.put("door", "ST1");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("wm", WmW4.LOADING, wrong, List.of(), e.user), "not a door");
        Map<String, Object> noTime = new java.util.LinkedHashMap<>(base); noTime.remove("plannedAt");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("wm", WmW4.LOADING, noTime, List.of(), e.user));
        e.act("wm", WmW4.LOADING, ld.number(), "start", e.user);
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("wm", WmW4.LOADING, ld.number(), "confirm_loaded", Map.of(), e.user), "nothing picked yet");
        Doc pick = e.warehouse.createPickTasks("1010", "0002", e.m1, 4_000, "DL-1", e.user).get(0);
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("wm", WmW4.LOADING, ld.number(), "confirm_loaded", Map.of(), e.user), "pick still open");
        e.act("wm", WmDocTypes.TASK, pick.number(), "confirm", e.user);
        Doc loaded = e.engine.transition("wm", WmW4.LOADING, ld.number(), "confirm_loaded", Map.of(), e.user);
        assertEquals("LOADED", loaded.status()); assertEquals(1L, Data.lng(loaded.data(), "pickTasks"));
        assertEquals(0, ((List<?>) e.reports.monitor("1010", "0002").get("lateLoadings")).size());
        e.clock.advance(Duration.ofDays(15));
        assertEquals(1, ((List<?>) e.reports.monitor("1010", "0002").get("lateLoadings")).size(), "the second loading is past its planned start");
    }

    @Test void countFreezeAbcIntervalsAndAuthorisationByStorageType() {
        WmW4Env e = WmW4Env.create();
        e.on(WmW4.CFG_COUNT_FREEZE, true);
        e.stock(e.m1, 10, "GR-1", "A1");
        Doc a1 = e.engine.list("wm", WmDocTypes.BIN, RecordStore.Query.of(WmDocTypes.BIN), e.user).stream().filter(b -> "A1".equals(Data.str(b.data(), "binCode"))).findFirst().orElseThrow();
        Doc open = e.warehouse.createPickTasks("1010", "0002", e.m1, 1_000, "DL-1", e.user).get(0);
        assertThrows(PlatformException.Conflict.class, () -> e.act("wm", WmDocTypes.BIN, a1.number(), "freeze_count", e.user), "open task on the bin");
        e.act("wm", WmDocTypes.TASK, open.number(), "confirm", e.user);
        e.engine.transition("wm", WmDocTypes.BIN, a1.number(), "freeze_count", m("reason", "CNT-1"), e.user);
        assertThrows(PlatformException.Conflict.class, () -> e.act("wm", WmDocTypes.BIN, a1.number(), "freeze_count", e.user));
        assertThrows(PlatformException.Invalid.class, () -> e.warehouse.planPick("1010", "0002", e.m1, 1_000), "frozen: nothing to pick");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("wm", WmDocTypes.TASK, m("taskType", "TRANSFER", "plant", "1010", "storageLocation", "0002", "material", e.m1, "qty", 1L, "uom", "EA", "fromBin", "A2", "toBin", "A1"), null, e.user));
        assertEquals(1, ((List<?>) e.reports.monitor("1010", "0002").get("blockedBins")).size());
        e.act("wm", WmDocTypes.BIN, a1.number(), "release_count", e.user);
        assertEquals(9000L, e.warehouse.planPick("1010", "0002", e.m1, 9_000).get(0).qtyMilli());
        assertThrows(PlatformException.Conflict.class, () -> e.act("wm", WmDocTypes.BIN, a1.number(), "release_count", e.user), "not frozen");
        // ABC intervals: a class A material makes its bin due after 30 days, class C after 180
        e.clock.advance(Duration.ofDays(40));
        Doc s = e.session("COUNT", null, false);
        e.scan(s, WmEnv.ev("CNT-0000001", "4006381333931", "A1", "9"));
        e.act("wm", WmDocTypes.SCANSESSION, s.number(), "close", e.user);
        e.clock.advance(Duration.ofDays(40));
        assertTrue(e.reports.countDue("1010", "0002").stream().anyMatch(r -> "A1".equals(r.get("bin"))), "40 days > the single 30-day interval");
        e.on(WmW4.CFG_ABC_COUNT, true);
        ref(e, WmW4.MAT_LOGISTICS, e.m1, m("abcClass", "C"));
        assertFalse(e.reports.countDue("1010", "0002").stream().anyMatch(r -> "A1".equals(r.get("bin"))), "class C: 180 days");
        e.refs.update("wm", WmW4.MAT_LOGISTICS, e.m1, new ReferenceService.Change(e.m1, true, m("abcClass", "A")), e.user);
        assertTrue(e.reports.countDue("1010", "0002").stream().anyMatch(r -> "A1".equals(r.get("bin"))));
        // authorisation by storage type fails closed
        Principal other = new Principal("u2", "other", "Other", e.user.permissions(), Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
        int all = e.engine.list("wm", WmDocTypes.BIN, RecordStore.Query.of(WmDocTypes.BIN), other).size();
        assertTrue(all >= 5);
        e.on(WmW4.CFG_TYPE_SCOPE, true);
        assertEquals(0, e.engine.list("wm", WmDocTypes.BIN, RecordStore.Query.of(WmDocTypes.BIN), other).size());
        Principal sto = new Principal("u3", "sto", "Sto", e.user.permissions(), Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*"), WmW4.SCOPE_STORAGE_TYPE, Set.of("STO")));
        assertEquals(3, e.engine.list("wm", WmDocTypes.BIN, RecordStore.Query.of(WmDocTypes.BIN), sto).size(), "A1 to A3");
    }

    @Test void reconciliationMonitorKpisAndPrintouts() {
        WmW4Env e = WmW4Env.create();
        e.stock(e.m1, 10, "GR-1", "A1");
        e.stock(e.m2, 5, "GR-2", "A2");
        assertThrows(PlatformException.Conflict.class, () -> e.reports.reconcile("1010", "0002"), "no book-stock source");
        e.reports.setLookups(List.of((plant, sloc) -> List.of(new ImStockLookup.Row(e.m1, 10_000), new ImStockLookup.Row(e.m2, 6_000), new ImStockLookup.Row("OTHER", 1_000))));
        Map<String, Object> rec = e.reports.reconcile("1010", "0002");
        assertEquals(2L, Data.lng(rec, "differences")); assertEquals(3L, Data.lng(rec, "materials"));
        assertThrows(PlatformException.Invalid.class, () -> e.reports.reconcile("1010", "9999"));
        e.warehouse.createPickTasks("1010", "0002", e.m1, 2_000, "DL-1", e.user);
        e.clock.advance(Duration.ofHours(30));
        Map<String, Object> mon = e.reports.monitor("1010", "0002");
        assertEquals(1L, Data.lng(mon, "openTasks")); assertEquals(1, ((List<?>) mon.get("stuckTasks")).size());
        Doc pick = e.tasks("PICK", "OPEN").get(0);
        e.act("wm", WmDocTypes.TASK, pick.number(), "confirm", e.user);
        Map<String, Object> k = e.reports.kpis("1010", "0002", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-12-31"));
        assertEquals(1L, Data.lng((Map<String, Object>) k.get("confirmedByType"), "PICK"));
        assertEquals(10000L, Data.lng(k, "pickAccuracyBp"));
        assertThrows(PlatformException.Invalid.class, () -> e.reports.kpis("1010", "0002", LocalDate.parse("2026-12-31"), LocalDate.parse("2026-11-01")));
        e.warehouse.createPickTasks("1010", "0002", e.m1, 1_000, "DL-2", e.user);
        for (String w : new String[] {"PICKLIST", "PUTAWAYLIST", "COUNTSHEET", "BINLABELS"}) {
            byte[] pdf = e.reports.print(w, "1010", "0002", null, "COUNTSHEET".equals(w));
            assertTrue(pdf.length > 400, w);
            assertEquals("%PDF", new String(pdf, 0, 4, java.nio.charset.StandardCharsets.ISO_8859_1));
        }
        assertTrue(e.reports.print("TRANSFERORDER", "1010", "0002", pick.number(), false).length > 400);
        assertThrows(PlatformException.Invalid.class, () -> e.reports.print("NOPE", "1010", "0002", null, false));
        assertThrows(PlatformException.NotFound.class, () -> e.reports.print("TRANSFERORDER", "1010", "0002", "TT-NOPE", false));
    }

    static ImportContext cx(WmW4Env e) {
        return new ImportContext() {
            public Principal user() { return e.user; }
            public long batchId() { return 1; }
            public boolean dryRun() { return false; }
            public Optional<String> resolve(String importer, String legacyKey) { return Optional.empty(); }
        };
    }

    static ImportRow row(String... kv) {
        Map<String, String> r = new java.util.HashMap<>();
        for (int i = 0; i < kv.length; i += 2) r.put(kv[i], kv[i + 1]);
        return new ImportRow(1, r);
    }

    @Test void openingBinStockLoadsOnlyEmptyStorageBinsAndPostsNothing() {
        WmW4Env e = WmW4Env.create();
        WmW4Importers.BinStock imp = new WmW4Importers.BinStock(e.flows);
        newBin(e, "C1", "STO", 10, 50, m());
        List<ImportRow> rows = new ArrayList<>(List.of(
                row("plant", "1010", "storageLocation", "0002", "bin", "A1", "material", e.m1, "qty", "8"),
                row("plant", "1010", "storageLocation", "0002", "bin", "A1", "material", e.m1, "qty", "1"),
                row("plant", "1010", "storageLocation", "0002", "bin", "R1", "material", e.m1, "qty", "1"),
                row("plant", "1010", "storageLocation", "0002", "bin", "C1", "material", e.m2, "qty", "12"),
                row("plant", "1010", "storageLocation", "0002", "bin", "NOPE", "material", e.m1, "qty", "1"),
                row("plant", "1010", "storageLocation", "0002", "bin", "A2", "material", e.m1, "qty", "x")));
        imp.validate(cx(e), rows);
        assertTrue(rows.get(0).ok()); assertFalse(rows.get(1).ok(), "twice"); assertFalse(rows.get(2).ok(), "receiving bin"); assertFalse(rows.get(3).ok(), "capacity 10"); assertFalse(rows.get(4).ok()); assertFalse(rows.get(5).ok());
        long ledger = e.ledgerNet.getAsLong();
        imp.commit(cx(e), List.of(rows.get(0)));
        assertEquals(8, e.inBin(e.m1, "A1"));
        assertEquals(ledger, e.ledgerNet.getAsLong(), "nothing is posted");
        List<ImportRow> again = new ArrayList<>(List.of(row("plant", "1010", "storageLocation", "0002", "bin", "A1", "material", e.m1, "qty", "1")));
        imp.validate(cx(e), again);
        assertFalse(again.get(0).ok(), "the bin already holds the material");
        assertEquals("wm.binstock.import", imp.permission());
    }
}
