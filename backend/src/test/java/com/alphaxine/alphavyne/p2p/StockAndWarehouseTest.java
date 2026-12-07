package com.alphaxine.alphavyne.p2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.config.MmConfigKeys;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StockAndWarehouseTest {
    static final String INVENTORY = "140100", GRIR = "230600", VARIANCE = "510500", CONSUMPTION = "510600", INV_DIFF = "510800", AP = "220100";

    Doc move(P2pEnv e, String type, String sloc, String material, Object qty, Long price, Map<String, Object> extra) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("movementType", type); h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("storageLocation", sloc); h.put("docDate", "2026-11-19"); h.put("currency", "INR");
        h.putAll(extra);
        Map<String, Object> l = new LinkedHashMap<>();
        l.put("material", material); l.put("qty", qty);
        if (price != null) l.put("unitPrice", price);
        Doc d = e.engine.create("mm", MmDocTypes.MOVE, h, List.of(l), e.buyer);
        return e.act(MmDocTypes.MOVE, d.number(), "post", e.buyer);
    }

    void receive(P2pEnv e, long price, Object qty, String sloc) {
        Doc po = e.releasedPo(e.vendor, e.steel, qty, price);
        e.act(MmDocTypes.GR, e.gr(po.number(), sloc, qty).number(), "post", e.buyer);
    }

    @Test void movingAveragePriceFollowsReceiptsAndIssuesAreValuedAtTheAverage() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        receive(e, 5_000, 100, "0001");
        receive(e, 6_000, 100, "0001");
        var row = e.stock.overview(e.steel, "1010").get(0);
        assertEquals(200_000, row.qtyMilli());
        assertEquals(1_100_000, row.valuePlant());
        assertEquals(5_500, row.unitPrice());
        Doc issue = move(e, "ISSUE_COST_OBJECT", "0001", e.steel, 50, null, Map.of("costObject", "CC-100"));
        assertEquals("POSTED", issue.status());
        assertEquals(275_000, e.balance(CONSUMPTION));
        assertEquals(1_100_000 - 275_000, e.balance(INVENTORY));
        // cannot issue more than is there
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> move(e, "ISSUE_COST_OBJECT", "0001", e.steel, 500, null, Map.of("costObject", "CC-100"))).getMessage().contains("holds only"));
        // the last unit takes the remaining value (no rounding residue)
        move(e, "ISSUE_COST_OBJECT", "0001", e.steel, 150, null, Map.of("costObject", "CC-100"));
        assertEquals(0, e.balance(INVENTORY));
        assertEquals(0, e.stock.valuations(e.steel, "1010").get(0).value());
    }

    @Test void standardPriceBooksTheDifferenceToPriceVarianceAtReceipt() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", "STANDARD", 5_000L);
        receive(e, 5_400, 10, "0001");
        assertEquals(50_000, e.balance(INVENTORY), "stock at standard");
        assertEquals(-54_000, e.balance(GRIR), "GR/IR at the order price");
        assertEquals(4_000, e.balance(VARIANCE));
        assertEquals(5_000, e.stock.overview(e.steel, "1010").get(0).unitPrice());
        // the price control cannot be changed while stock exists
        Doc setup = e.engine.list("mm", MmDocTypes.MATPLANT, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(MmDocTypes.MATPLANT), e.buyer).get(0);
        Map<String, Object> h = new LinkedHashMap<>(setup.data());
        h.put("priceControl", "MOVING_AVERAGE");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.update("mm", MmDocTypes.MATPLANT, setup.number(), h, null, null, e.buyer));
    }

    @Test void overDeliveryIsRefusedUnlessTheToleranceAllowsIt() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        Doc po = e.releasedPo(e.vendor, e.steel, 100, 5_000);
        Doc gr = e.gr(po.number(), "0001", 105);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.act(MmDocTypes.GR, gr.number(), "post", e.buyer)).getMessage().contains("tolerance"));
        e.config.values.put(MmConfigKeys.OVER_DELIVERY, 500L);   // 5%
        assertEquals("POSTED", e.act(MmDocTypes.GR, gr.number(), "post", e.buyer).status());
        assertEquals("RECEIVED", e.engine.get("mm", MmDocTypes.PO, po.number(), e.buyer).status());
    }

    @Test void receiptReversalRestoresStockAndValueButNotOnceInvoicedOrConsumed() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        Doc po = e.releasedPo(e.vendor, e.steel, 100, 5_000);
        Doc gr = e.gr(po.number(), "0001", 100);
        e.act(MmDocTypes.GR, gr.number(), "post", e.buyer);
        Doc iv = e.iv(po.number(), "R1", 100, 5_000, 0);
        e.act(MmDocTypes.IV, iv.number(), "post", e.buyer);
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("mm", MmDocTypes.GR, gr.number(), "reverse", Map.of("reason", "wrong"), e.buyer));
        assertTrue(ex.getMessage().toLowerCase().contains("invoice"), ex.getMessage());
        e.engine.transition("mm", MmDocTypes.IV, iv.number(), "cancel", Map.of("reason", "x"), e.buyer);
        move(e, "ISSUE_COST_OBJECT", "0001", e.steel, 30, null, Map.of("costObject", "CC-1"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("mm", MmDocTypes.GR, gr.number(), "reverse", Map.of("reason", "wrong"), e.buyer)).getMessage().contains("left"));
    }

    @Test void inventoryCountAndTransferBetweenStorageLocations() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        receive(e, 5_000, 100, "0001");
        // count finds 97: a loss of 3 at the average price
        move(e, "STOCK_ADJUSTMENT", "0001", e.steel, 97, null, Map.of("reason", "count"));
        assertEquals(15_000, e.balance(INV_DIFF));
        assertEquals(485_000, e.balance(INVENTORY));
        // count equal to the book is an error, a gain of 1 is valued at the average
        assertThrows(PlatformException.Invalid.class, () -> move(e, "STOCK_ADJUSTMENT", "0001", e.steel, 97, null, Map.of()));
        move(e, "STOCK_ADJUSTMENT", "0001", e.steel, 98, null, Map.of());
        assertEquals(490_000, e.balance(INVENTORY));
        // transfer: no accounting
        long entries = e.fi.store.entries("1000").size();
        move(e, "TRANSFER_SLOC", "0001", e.steel, 20, null, Map.of("toStorageLocation", "0002"));
        assertEquals(entries, e.fi.store.entries("1000").size());
        assertEquals(20_000, e.stock.onHand(e.steel, "1010", "0002"));
        assertEquals(78_000, e.stock.onHand(e.steel, "1010", "0001"));
        assertEquals(98_000, e.stock.overview(e.steel, "1010").stream().mapToLong(r -> r.qtyMilli()).sum());
        assertTrue(e.stock.history(e.steel, "1010", 50).size() >= 5);
    }

    @Test void paymentRunProposesOnlyDueInvoicesLetsYouExcludeAVendorAndNeedsApprovalWhenConfigured() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        for (String v : new String[] {e.vendor, e.vendor2}) {
            Doc po = e.releasedPo(v, e.steel, 10, 10_000);
            e.act(MmDocTypes.GR, e.gr(po.number(), "0001", 10).number(), "post", e.buyer);
            e.act(MmDocTypes.IV, e.iv(po.number(), "P-" + v, 10, 10_000, 0).number(), "post", e.buyer);
        }
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", "1000"); h.put("dueUntil", "2026-12-01"); h.put("postingDate", "2026-12-01");
        Doc early = e.engine.create("fi", FiDocTypes.PAYRUN, h, null, e.finance);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("fi", FiDocTypes.PAYRUN, early.number(), "propose", Map.of(), e.finance)).getMessage().contains("Nothing to pay"));
        h.put("dueUntil", "2026-12-19");
        Doc run = e.engine.create("fi", FiDocTypes.PAYRUN, h, null, e.finance);
        e.chain("fi.PAYRUN", "fi.payrun.post");
        assertEquals(200_000, e.engine.transition("fi", FiDocTypes.PAYRUN, run.number(), "propose", Map.of(), e.finance).amount());
        Doc ex = e.engine.transition("fi", FiDocTypes.PAYRUN, run.number(), "exclude", Map.of("vendor", e.vendor2), e.finance);
        assertEquals(100_000, ex.amount());
        assertEquals("IN_APPROVAL", e.engine.transition("fi", FiDocTypes.PAYRUN, run.number(), "post", Map.of(), e.finance).status());
        assertEquals("POSTED", e.approve("fi", FiDocTypes.PAYRUN, run.number()).status());
        assertEquals(-100_000, e.balance("220100"), "only the second vendor's payable is left");
        assertEquals(1, e.fi.subledger.openItems("1000", "AP", e.vendor2, true).size());
        assertTrue(e.fi.subledger.openItems("1000", "AP", e.vendor, true).isEmpty());
    }

    @Test void warehouseManagedLocationPutsAwayAndPicksThroughTasks() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        for (Object[] t : new Object[][] {{"REC", "RECEIVING", null, null}, {"STO", "STORAGE", "NEXT_EMPTY_BIN", "FIFO"}, {"ISS", "ISSUING", null, null}}) {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("name", "Type " + t[0]); f.put("role", t[1]);
            if (t[2] != null) { f.put("putawayStrategy", t[2]); f.put("pickStrategy", t[3]); }
            e.refs.create("wm", WmDocTypes.STORAGE_TYPE, new ReferenceService.Change((String) t[0], true, f), e.finance);
        }
        for (String[] b : new String[][] {{"R1", "REC"}, {"A1", "STO"}, {"A2", "STO"}, {"I1", "ISS"}}) {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("plant", "1010"); f.put("storageLocation", "0002"); f.put("binCode", b[0]); f.put("storageType", b[1]);
            if (b[0].startsWith("A")) f.put("capacity", 60);
            e.engine.create("wm", WmDocTypes.BIN, f, null, e.buyer);
        }
        Doc po = e.releasedPo(e.vendor, e.steel, 100, 5_000);
        e.act(MmDocTypes.GR, e.gr(po.number(), "0002", 50).number(), "post", e.buyer);
        e.act(MmDocTypes.GR, e.gr(po.number(), "0002", 50).number(), "post", e.buyer);
        var rows = e.warehouse.binStock("1010", "0002", e.steel);
        assertEquals(100_000, rows.stream().filter(r -> r.bin().equals("R1")).mapToLong(r -> r.qtyMilli()).sum(), "everything is in the receiving bin");
        List<Doc> tasks = e.engine.list("wm", WmDocTypes.TASK, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(WmDocTypes.TASK).status("OPEN"), e.buyer);
        assertEquals(2, tasks.size());
        // goods cannot be issued while they are not put away and picked
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> move(e, "ISSUE_COST_OBJECT", "0002", e.steel, 10, null, Map.of("costObject", "CC-1"))).getMessage().contains("staged"));
        // first task goes to A1; the second cannot fit A1 (capacity 60) and is refused there, then goes to A2
        tasks = tasks.stream().sorted(java.util.Comparator.comparing(Doc::number)).toList();
        Doc t1 = tasks.get(0), t2 = tasks.get(1);
        assertEquals("A1", Data.str(t1.data(), "toBin"));
        e.engine.transition("wm", WmDocTypes.TASK, t1.number(), "confirm", Map.of(), e.buyer);
        assertEquals("A2", Data.str(e.engine.get("wm", WmDocTypes.TASK, t2.number(), e.buyer).data(), "toBin"), "the suggestion moves on after A1 is nearly full");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("wm", WmDocTypes.TASK, t2.number(), "confirm", Map.of("toBin", "A1"), e.buyer));
        e.engine.transition("wm", WmDocTypes.TASK, t2.number(), "confirm", Map.of(), e.buyer);
        // picking 70: FIFO takes A1 first (50) then A2 (20)
        var plan = e.warehouse.planPick("1010", "0002", e.steel, 70_000);
        assertEquals(List.of("A1", "A2"), plan.stream().map(p -> p.fromBin()).toList());
        assertEquals(List.of(50_000L, 20_000L), plan.stream().map(p -> p.qtyMilli()).toList());
        List<Doc> picks = e.warehouse.createPickTasks("1010", "0002", e.steel, 70_000, "DLV-1", e.buyer);
        for (Doc p : picks) e.engine.transition("wm", WmDocTypes.TASK, p.number(), "confirm", Map.of(), e.buyer);
        Doc issue = move(e, "ISSUE_COST_OBJECT", "0002", e.steel, 70, null, Map.of("costObject", "CC-1"));
        assertEquals("POSTED", issue.status());
        assertEquals(30_000, e.warehouse.binStock("1010", "0002", e.steel).stream().filter(r -> r.bin().equals("A2")).mapToLong(r -> r.qtyMilli()).sum());
        assertEquals(30_000, e.stock.onHand(e.steel, "1010", "0002"));
    }
}
