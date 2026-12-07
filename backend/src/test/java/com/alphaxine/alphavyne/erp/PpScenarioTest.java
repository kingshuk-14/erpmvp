package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Plan to produce over the real services (in-memory stores, in-memory ledger): MRP, planned order, production order, issue, confirmation, receipt with inspection lots, settlement, and the ledger and Controlling figures that result. */
class PpScenarioTest {
    static final class Fix {
        final ErpEnv e;
        final String fg, a, b;

        Fix() { this(ErpEnv.inMemory()); }

        Fix(ErpEnv env) {
            this.e = env;
            fg = e.material("Pump", "EA"); a = e.material("Housing", "EA"); b = e.material("Seal", "EA");
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("RM", true, Map.of("name", "Raw")), e.user);
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished")), e.user);
            e.refs.create("plm", PlmDocTypes.WORK_CENTRE, new ReferenceService.Change("WC1", true, Map.of("name", "Assembly (test)", "plant", "1010", "costCentre", "CC-ASM")), e.user);
            e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-ASM", true, Map.of("name", "CC-ASM", "activityRatePerHour", 60_000L, "profitCentre", "PC-1")), e.user);
            stock(a, 1_000L); stock(b, 500L);
            e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", fg, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG", "priceControl", "STANDARD", "standardPrice", 7_500L), null);
            Doc bom = e.create("plm", PlmDocTypes.BOM, ErpEnv.m("material", fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01", "baseQty", 10L, "uom", "EA"),
                    List.of(ErpEnv.m("component", a, "qty", 20L, "uom", "EA"), ErpEnv.m("component", b, "qty", 10L, "uom", "EA")));
            e.act("plm", PlmDocTypes.BOM, bom.number(), "release", e.user);
            Doc rt = e.create("plm", PlmDocTypes.ROUTING, ErpEnv.m("material", fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01"), List.of(ErpEnv.m("operation", 10L, "workCentre", "WC1", "description", "Assemble", "setupMinutes", 30L, "runMinutes", 2L)));
            e.act("plm", PlmDocTypes.ROUTING, rt.number(), "release", e.user);
            Doc est = e.create("co", CoDocTypes.ESTIMATE, ErpEnv.m("material", fg, "companyCode", "1000", "plant", "1010", "costingDate", "2026-11-19", "currency", "INR"), null);
            e.act("co", CoDocTypes.ESTIMATE, est.number(), "calculate", e.user);
            e.act("co", CoDocTypes.ESTIMATE, est.number(), "release", e.user);
        }

        void stock(String material, long price) {
            e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", material, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), null);
            Doc mv = e.create("mm", MmDocTypes.MOVE, ErpEnv.m("movementType", "INITIAL_STOCK", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", material, "qty", 100L, "unitPrice", price)));
            e.act("mm", MmDocTypes.MOVE, mv.number(), "post", e.user);
        }

        Doc act(Doc o, String action, Object... kv) { return e.engine.transition("pp", PpDocTypes.PRODORDER, o.number(), action, ErpEnv.m(kv), e.user); }
        Doc get(Doc o) { return e.engine.get("pp", PpDocTypes.PRODORDER, o.number(), e.user); }
    }

    @Test void mrpPlansTheProductExplodesTheBomAndProposesPurchases() {
        Fix f = new Fix();
        f.e.refs.create("pp", PpDocTypes.MRP_PARAM, new ReferenceService.Change(f.fg, true, Map.of("name", "Pump (test)", "safetyStock", 10L, "lotSize", 10L)), f.e.user);
        f.e.refs.create("pp", PpDocTypes.MRP_PARAM, new ReferenceService.Change(f.a, true, Map.of("name", "Housing (test)", "safetyStock", 150L, "lotSize", 50L)), f.e.user);
        Doc run1 = f.e.mrp.run("1010", "1000", "0001", f.e.user);
        Doc run2 = f.e.mrp.run("1010", "1000", "0001", f.e.user);
        List<?> planned = (List<?>) run2.data().get("planned"), purchases = (List<?>) run2.data().get("purchases");
        assertEquals(1, planned.size());
        assertEquals(10_000L, ((Number) ((Map<?, ?>) planned.get(0)).get("proposalMilli")).longValue(), "safety stock 10, nothing in stock: one lot of 10");
        // housing: dependent demand 20 + safety 150 - stock 100 = 70, rounded up to a multiple of 50
        assertEquals(1, purchases.size());
        assertEquals(100_000L, ((Number) ((Map<?, ?>) purchases.get(0)).get("proposalMilli")).longValue());
        assertEquals(70_000L, ((Number) ((Map<?, ?>) purchases.get(0)).get("netMilli")).longValue());
        String old = (String) ((Map<?, ?>) ((List<?>) run1.data().get("planned")).get(0)).get("plannedOrder");
        assertEquals("CANCELLED", f.e.engine.get("pp", PpDocTypes.PLANORDER, old, f.e.user).status(), "a new run replaces the open proposals of the previous one");
        Doc pr = f.e.mrp.requisition(run2.number(), f.e.user);
        assertEquals(1, Data.lines(pr.data()).size());
        assertThrows(PlatformException.Conflict.class, () -> f.e.mrp.requisition(run2.number(), f.e.user), "one requisition per run");
        Doc ord = f.e.mrp.convert((String) ((Map<?, ?>) planned.get(0)).get("plannedOrder"), f.e.user);
        assertEquals("CONVERTED", f.e.engine.get("pp", PpDocTypes.PLANORDER, (String) ((Map<?, ?>) planned.get(0)).get("plannedOrder"), f.e.user).status());
        assertEquals(2, Data.lines(ord.data()).size());
        assertEquals(50_000L, Data.lng(((List<Map<String, Object>>) ord.data().get("operations")).get(0), "plannedMinutesMilli"), "30 setup + 2 x 10");
    }

    @Test void productionOrderFromIssueToSettlementPostsWipActivityReceiptAndVariance() {
        Fix f = new Fix();
        f.e.act("qm", QmDocTypes.PLAN, f.e.create("qm", QmDocTypes.PLAN, ErpEnv.m("material", f.fg, "plant", "1010", "origin", "PRODUCTION", "sampleType", "ALL"),
                List.of(ErpEnv.m("characteristic", "Leak test", "type", "QUALITATIVE"))).number(), "activate", f.e.user);
        Doc o = f.e.create("pp", PpDocTypes.PRODORDER, ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 10L, "docDate", "2026-11-20", "currency", "INR"), null);
        assertEquals(20_000L, Data.lng(Data.lines(o.data()).get(0), "qtyMilli"), "20 housings planned for 10 pumps");
        assertThrows(PlatformException.Conflict.class, () -> f.act(o, "issue"), "not released yet");
        f.act(o, "release");
        assertEquals(0L, f.e.ledgerBalance.applyAsLong("140300"));
        f.act(o, "issue");
        assertEquals(25_000L, f.e.ledgerBalance.applyAsLong("140300"), "20 x 10.00 + 10 x 5.00 into work in progress");
        assertEquals(80_000L, f.e.stock.available(f.a, "1010"), "housings left in stock");
        f.act(o, "issue", "component", f.b, "qty", 2L);
        assertEquals(26_000L, f.e.ledgerBalance.applyAsLong("140300"), "two extra seals are issued: over-consumption");
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "issue", "component", f.fg, "qty", 1L), "a component that is not on the order");
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "confirm", "operation", 99L, "minutes", 5L));
        f.act(o, "confirm", "operation", 10L, "minutes", 48L);
        assertEquals(74_000L, f.e.ledgerBalance.applyAsLong("140300"));
        assertEquals(-48_000L, f.e.ledgerBalance.applyAsLong("510400"), "activity absorbed");
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "receive", "qty", 11L), "more than ordered");
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "complete"), "nothing received yet");
        assertThrows(PlatformException.Conflict.class, () -> f.act(o, "settle"), "settle follows technical completion");
        f.act(o, "receive", "qty", 4L);
        Doc afterAll = f.act(o, "receive", "qty", 6L);
        assertEquals(10_000L, Data.lng(afterAll.data(), "receivedMilli"));
        assertEquals(2, ((List<?>) afterAll.data().get("inspectionLots")).size(), "an active production inspection plan opens a lot per receipt");
        assertEquals(75_000L, f.e.ledgerBalance.applyAsLong("140200"), "finished goods at the standard price 75.00 x 10");
        assertEquals(-1_000L, f.e.ledgerBalance.applyAsLong("140300"), "standard receipt exceeds the actual cost by 10.00");
        assertThrows(PlatformException.Conflict.class, () -> f.act(o, "cancel"), "goods are booked");
        f.act(o, "complete");
        Doc settled = f.act(o, "settle");
        assertEquals("SETTLED", settled.status());
        assertEquals(0L, f.e.ledgerBalance.applyAsLong("140300"), "work in progress is cleared");
        assertEquals(-1_000L, f.e.ledgerBalance.applyAsLong("510900"), "favourable variance");
        assertEquals(1_000L, Data.lng(settled.data(), "materialVariance"));
        // CO-003 categories: the 2 extra seals are quantity variance, the 48 against 50 standard minutes at the standard rate are efficiency variance; nothing is left unexplained
        Doc stl = f.e.p.records().of("co").find(CoDocTypes.SETTLEMENT, settled.data().get("settlement").toString()).orElseThrow();
        assertEquals(1_000L, Data.lng(stl.data(), "materialQuantity"));
        assertEquals(0L, Data.lng(stl.data(), "materialPrice"));
        assertEquals(-2_000L, Data.lng(stl.data(), "activityEfficiency"));
        assertEquals(0L, Data.lng(stl.data(), "activityRate"));
        assertEquals(0L, Data.lng(stl.data(), "activityLotSize"), "the lot equals the costing lot");
        assertEquals(0L, Data.lng(stl.data(), "materialResidual") + Data.lng(stl.data(), "activityResidual"));
        assertEquals(1_000L, ((Number) ((Map<?, ?>) f.e.costing.variances("1000", null, null, null).get("categories")).get("materialQuantity")).longValue());
        assertEquals(-2_000L, Data.lng(settled.data(), "activityVariance"));
        assertThrows(PlatformException.Conflict.class, () -> f.act(o, "settle"));
        Map<String, Object> act = f.e.costing.actuals("1000", null, null, "CC-ASM");
        assertEquals(-48_000L, ((Number) act.get("total")).longValue(), "Controlling sees the absorbed activity as a credit on the cost centre");
        assertEquals(-1_000L, ((Number) f.e.costing.variances("1000", null, null, null).get("totalVariance")).longValue());
    }

    @Test void cancelAndGuards() {
        Fix f = new Fix();
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("pp", PpDocTypes.PRODORDER, ErpEnv.m("material", f.a, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 1L, "docDate", "2026-11-20", "currency", "INR"), null), "no released BOM for a raw material");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("pp", PpDocTypes.PRODORDER, ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 1L, "docDate", "2026-11-20", "currency", "USD"), null), "currency");
        Doc o = f.e.create("pp", PpDocTypes.PRODORDER, ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 1000L, "docDate", "2026-11-20", "currency", "INR"), null);
        f.act(o, "release");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.act(o, "issue")).getMessage().contains("in stock"), "stock is checked before anything moves");
        assertEquals(0L, f.e.ledgerBalance.applyAsLong("140300"));
        assertEquals("CANCELLED", f.act(o, "cancel").status());
        Doc p = f.e.create("pp", PpDocTypes.PRODORDER, ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 1L, "docDate", "2026-11-20", "currency", "INR"), null);
        f.act(p, "release");
        assertThrows(PlatformException.Conflict.class, () -> f.act(p, "complete"), "not started");
    }
}
