package com.alphaxine.alphavyne.p2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import com.alphaxine.alphavyne.wm.internal.service.WarehouseService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** WM-001: putaway strategies beyond the defaults (nearest bin, best fit, split over bins) and the pick path. */
class WarehouseStrategyTest {
    P2pEnv env(String putaway, String pick, Object[][] bins) {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        for (Object[] t : new Object[][] {{"REC", "RECEIVING", null, null}, {"STO", "STORAGE", putaway, pick}, {"ISS", "ISSUING", null, null}}) {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("name", "Type " + t[0]); f.put("role", t[1]);
            if (t[2] != null) { f.put("putawayStrategy", t[2]); f.put("pickStrategy", t[3]); }
            e.refs.create("wm", WmDocTypes.STORAGE_TYPE, new ReferenceService.Change((String) t[0], true, f), e.finance);
        }
        bin(e, "R1", "REC", null, null);
        bin(e, "I1", "ISS", null, null);
        for (Object[] b : bins) bin(e, (String) b[0], "STO", (Integer) b[1], (Integer) b[2]);
        return e;
    }

    void bin(P2pEnv e, String code, String type, Integer capacity, Integer sequence) {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("plant", "1010"); f.put("storageLocation", "0002"); f.put("binCode", code); f.put("storageType", type);
        if (capacity != null) f.put("capacity", capacity);
        if (sequence != null) f.put("sequence", sequence);
        e.engine.create("wm", WmDocTypes.BIN, f, null, e.buyer);
    }

    @Test void nearestBinPutawayTakesTheLowestSequenceThatFits() {
        P2pEnv e = env("NEAREST_BIN", "PICK_PATH", new Object[][] {{"A1", 100, 30}, {"A2", 100, 10}, {"A3", 100, 20}});
        var s = e.warehouse.suggestPutaway("1010", "0002", e.steel, 50_000).orElseThrow();
        assertEquals("A2", s.bin());
        assertTrue(s.reason().contains("sequence 10"), s.reason());
        // a bin that is too small is passed over even if it is nearest
        P2pEnv f = env("NEAREST_BIN", "PICK_PATH", new Object[][] {{"A1", 100, 30}, {"A2", 20, 10}});
        assertEquals("A1", f.warehouse.suggestPutaway("1010", "0002", f.steel, 50_000).orElseThrow().bin());
    }

    @Test void bestFitTakesTheBinWithTheLeastRoomLeftAndSkipsUnlimitedBins() {
        P2pEnv e = env("BEST_FIT", "FIFO", new Object[][] {{"A1", 200, null}, {"A2", 60, null}, {"A3", 55, null}, {"A4", null, null}});
        var s = e.warehouse.suggestPutaway("1010", "0002", e.steel, 50_000).orElseThrow();
        assertEquals("A3", s.bin());
        assertTrue(s.reason().contains("5 free"), s.reason());
    }

    @Test void aQuantityThatFitsNoSingleBinIsSplitOverTheBinsAndEachPartGetsATask() {
        P2pEnv e = env("NEAREST_BIN", "PICK_PATH", new Object[][] {{"A1", 60, 2}, {"A2", 60, 1}, {"A3", 60, 3}});
        List<WarehouseService.PutawayLine> plan = e.warehouse.planPutaway("1010", "0002", e.steel, 150_000);
        assertEquals(List.of("A2:60000", "A1:60000", "A3:30000"), plan.stream().map(l -> l.bin() + ":" + l.qtyMilli()).toList());
        Doc po = e.releasedPo(e.vendor, e.steel, 150, 5_000);
        e.act(MmDocTypes.GR, e.gr(po.number(), "0002", 150).number(), "post", e.buyer);
        List<Doc> tasks = e.engine.list("wm", WmDocTypes.TASK, RecordStore.Query.of(WmDocTypes.TASK).status("OPEN"), e.buyer);
        assertEquals(3, tasks.size());
        assertEquals(150_000, tasks.stream().mapToLong(t -> com.alphaxine.alphavyne.platform.common.records.Qty.milli(t.data(), "qty")).sum());
        assertEquals(List.of("A1", "A2", "A3"), tasks.stream().map(t -> Data.str(t.data(), "toBin")).sorted().toList());
        // the open putaway tasks already claim the bins (60+60+30 of 180): only 30 is left, the rest has no bin and the plan says so
        var big = e.warehouse.planPutaway("1010", "0002", e.steel, 200_000);
        assertEquals("A3:30000", big.get(0).bin() + ":" + big.get(0).qtyMilli());
        assertEquals("", big.get(big.size() - 1).bin());
        assertEquals(170_000, big.get(big.size() - 1).qtyMilli());
    }

    @Test void pickPathPicksTheBinsInSequenceOrder() {
        P2pEnv e = env("NEXT_EMPTY_BIN", "PICK_PATH", new Object[][] {{"A1", 100, 3}, {"A2", 100, 1}, {"A3", 100, 2}});
        // stock three bins by moving receipts through putaway tasks in turn
        for (String bin : new String[] {"A1", "A2", "A3"}) {
            Doc po = e.releasedPo(e.vendor, e.steel, 40, 5_000);
            e.act(MmDocTypes.GR, e.gr(po.number(), "0002", 40).number(), "post", e.buyer);
            Doc t = e.engine.list("wm", WmDocTypes.TASK, RecordStore.Query.of(WmDocTypes.TASK).status("OPEN"), e.buyer).get(0);
            e.engine.transition("wm", WmDocTypes.TASK, t.number(), "confirm", Map.of("toBin", bin), e.buyer);
        }
        var plan = e.warehouse.planPick("1010", "0002", e.steel, 60_000);
        assertEquals(List.of("A2:40000", "A3:20000"), plan.stream().map(l -> l.fromBin() + ":" + l.qtyMilli()).toList(), "bin sequence 1, then 2, not putaway order");
    }
}
