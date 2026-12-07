package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.service.MmHooks;
import com.alphaxine.alphavyne.mm.internal.service.TransferOrderService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** MM-005 / WM-001: stock transfer order between warehouses (storage locations of one or two plants) with an in-transit location. */
class StockTransferOrderTest {
    private final com.alphaxine.alphavyne.fi.FiEnv fi = new com.alphaxine.alphavyne.fi.FiEnv().company("1000", "INR", null, 2026);
    private final ErpEnv.Parts parts = ErpEnv.inMemoryParts(fi);
    private final ErpEnv e = new ErpEnv(parts) {
        @Override protected void extendHooks(List<DocHook> hooks) { hooks.add(new MmHooks.StoHook(new TransferOrderService(stock, parts.org()))); }
    };
    private final String m;

    StockTransferOrderTest() {
        e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished goods")), e.user);
        m = e.material("Transferred item", "EA");
        for (String plant : new String[] {"1010", "1020"})
            e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", m, "companyCode", "1000", "plant", plant, "currency", "INR", "valuationClass", "FG"), List.of());
        Doc init = e.create("mm", MmDocTypes.MOVE, ErpEnv.m("movementType", "INITIAL_STOCK", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-20", "currency", "INR"),
                List.of(ErpEnv.m("material", m, "qty", 100, "unitPrice", 4_000L)));
        e.act("mm", MmDocTypes.MOVE, init.number(), "post", e.user);
    }

    private Doc order(String fromPlant, String fromSloc, String toPlant, String toSloc, long qty) {
        return e.create("mm", MmDocTypes.STO, ErpEnv.m("companyCode", "1000", "fromPlant", fromPlant, "fromStorageLocation", fromSloc, "toPlant", toPlant, "toStorageLocation", toSloc, "docDate", "2026-11-21"),
                List.of(ErpEnv.m("material", m, "qty", qty)));
    }

    @Test void shippingPutsGoodsInTransitOutOfAvailabilityAndReceivingBooksThemIntoTheOtherPlantAtTheirValue() {
        Doc o = order("1010", "0001", "1020", "0001", 30);
        e.act("mm", MmDocTypes.STO, o.number(), "ship", e.user);
        assertEquals(70_000, e.stock.onHand(m, "1010", "0001"));
        assertEquals(30_000, e.stock.onHand(m, "1010", "TR"), "in transit, still in the shipping plant");
        assertEquals(0, e.stock.onHand(m, "1020", "0001"));
        assertEquals(70_000, e.stock.atp(m, "1010"), "goods in transit are not available to promise");
        long valueBefore = e.stock.overview(m, "1010").stream().mapToLong(r -> r.valuePlant()).findFirst().orElse(0);
        assertEquals(100 * 4_000, valueBefore, "valuation stays in the shipping plant while the goods are on the way");
        // goods in transit cannot be issued
        Doc issue = e.create("mm", MmDocTypes.MOVE, ErpEnv.m("movementType", "ISSUE_COST_OBJECT", "companyCode", "1000", "plant", "1010", "storageLocation", "TR", "costObject", "CC1", "docDate", "2026-11-21", "currency", "INR"),
                List.of(ErpEnv.m("material", m, "qty", 1)));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.act("mm", MmDocTypes.MOVE, issue.number(), "post", e.user)).getMessage().contains("in transit"));
        Doc rec = e.act("mm", MmDocTypes.STO, o.number(), "receive", e.user);
        assertEquals("RECEIVED", rec.status());
        assertEquals(0, e.stock.onHand(m, "1010", "TR"));
        assertEquals(30_000, e.stock.onHand(m, "1020", "0001"));
        var shipPlant = e.stock.overview(m, "1010").get(0);
        assertEquals(70 * 4_000, shipPlant.valuePlant());
        var recvPlant = e.stock.overview(m, "1020").get(0);
        assertEquals(30 * 4_000, recvPlant.valuePlant(), "the value travelled with the goods; no FI posting needed");
        assertEquals(4_000, recvPlant.unitPrice());
    }

    @Test void aTransferBetweenWarehousesOfOnePlantAndTheRefusals() {
        Doc o = order("1010", "0001", "1010", "0002", 10);
        e.act("mm", MmDocTypes.STO, o.number(), "ship", e.user);
        assertEquals(10_000, e.stock.onHand(m, "1010", "TR"));
        e.act("mm", MmDocTypes.STO, o.number(), "receive", e.user);
        assertEquals(10_000, e.stock.onHand(m, "1010", "0002"));
        assertEquals(100_000, e.stock.onHand(m, "1010", "0001") + e.stock.onHand(m, "1010", "0002"));
        assertThrows(PlatformException.Invalid.class, () -> order("1010", "0001", "1010", "0001", 1), "same location");
        assertThrows(PlatformException.Invalid.class, () -> order("1010", "TR", "1020", "0001", 1), "reserved location");
        Doc big = order("1010", "0001", "1020", "0001", 500);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.act("mm", MmDocTypes.STO, big.number(), "ship", e.user)).getMessage().contains("cannot take"));
        assertThrows(PlatformException.Conflict.class, () -> e.act("mm", MmDocTypes.STO, big.number(), "receive", e.user), "cannot receive what was not shipped");
    }

    @Test void plantsValuedDifferentlyAreRefusedBecauseTheDifferenceWouldNeedAPosting() {
        e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("RM", true, Map.of("name", "Raw")), e.user);
        String other = e.material("Differently valued", "EA");
        e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", other, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), List.of());
        e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", other, "companyCode", "1000", "plant", "1020", "currency", "INR", "valuationClass", "RM"), List.of());
        Doc init = e.create("mm", MmDocTypes.MOVE, ErpEnv.m("movementType", "INITIAL_STOCK", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-20", "currency", "INR"),
                List.of(ErpEnv.m("material", other, "qty", 10, "unitPrice", 100L)));
        e.act("mm", MmDocTypes.MOVE, init.number(), "post", e.user);
        Doc o = e.create("mm", MmDocTypes.STO, ErpEnv.m("companyCode", "1000", "fromPlant", "1010", "fromStorageLocation", "0001", "toPlant", "1020", "toStorageLocation", "0001", "docDate", "2026-11-21"),
                List.of(ErpEnv.m("material", other, "qty", 5)));
        e.act("mm", MmDocTypes.STO, o.number(), "ship", e.user);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.act("mm", MmDocTypes.STO, o.number(), "receive", e.user)).getMessage().contains("valued differently"));
        assertEquals(5_000, e.stock.onHand(other, "1010", "TR"), "the refusal leaves the goods in transit");
    }

    private void managedWarehouse(String sloc) {
        for (String[] t : new String[][] {{"REC", "RECEIVING"}, {"STO", "STORAGE"}, {"ISS", "ISSUING"}}) {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("name", "Type " + t[0]); f.put("role", t[1]);
            e.refs.create("wm", WmDocTypes.STORAGE_TYPE, new ReferenceService.Change(t[0], true, f), e.user);
        }
        for (String[] b : new String[][] {{"R1", "REC"}, {"S1", "STO"}, {"I1", "ISS"}}) {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("plant", "1010"); f.put("storageLocation", sloc); f.put("binCode", b[0]); f.put("storageType", b[1]);
            e.engine.create("wm", WmDocTypes.BIN, f, null, e.user);
        }
    }

    @Test void aWmManagedTargetGetsPutawayTasksAndAWmManagedSourceNeedsTheGoodsStaged() {
        managedWarehouse("0002");
        Doc o = order("1010", "0001", "1010", "0002", 12);
        e.act("mm", MmDocTypes.STO, o.number(), "ship", e.user);
        e.act("mm", MmDocTypes.STO, o.number(), "receive", e.user);
        List<Doc> tasks = e.engine.list("wm", WmDocTypes.TASK, RecordStore.Query.of(WmDocTypes.TASK).status("OPEN"), e.user);
        assertEquals(1, tasks.size(), "the receipt into the managed warehouse creates a put-away task");
        assertEquals(12_000, Qty12.milli(tasks.get(0)));
        // shipping out of the managed warehouse: nothing is staged in its issue bin yet
        Doc back = order("1010", "0002", "1010", "0001", 5);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.act("mm", MmDocTypes.STO, back.number(), "ship", e.user)).getMessage().contains("staged in issue bin"));
    }

    private static final class Qty12 { static long milli(Doc d) { return com.alphaxine.alphavyne.platform.common.records.Qty.milli(d.data(), "qty"); } }
}
