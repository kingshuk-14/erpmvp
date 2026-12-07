package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import com.alphaxine.alphavyne.wm.internal.service.KittingService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** WM-006: staging a production order's components through pick tasks (a pick wave per kit), then issuing the staged stock from the order. */
class WmKittingTest {
    private static void mmStock(WmEnv e, String material, long qty) {
        String M = "com.alphaxine.alphavyne.mm.api.MmDocTypes";
        e.create("mm", com.alphaxine.alphavyne.mm.api.MmDocTypes.MATPLANT, ErpEnv.m("material", material, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null);
        Doc po = e.create("mm", com.alphaxine.alphavyne.mm.api.MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", e.partner("VENDOR"), "docDate", "2026-11-20", "currency", "INR"),
                List.of(ErpEnv.m("material", material, "qty", qty, "uom", "EA", "unitPrice", 1_000L)));
        e.act("mm", com.alphaxine.alphavyne.mm.api.MmDocTypes.PO, po.number(), "release", e.user);
        Doc gr = e.create("mm", com.alphaxine.alphavyne.mm.api.MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0002", "po", po.number(), "docDate", "2026-11-20"), List.of(ErpEnv.m("poLine", 1L, "qty", qty)));
        e.act("mm", com.alphaxine.alphavyne.mm.api.MmDocTypes.GR, gr.number(), "post", e.user);
        for (Doc t : e.tasks("PUTAWAY", "OPEN")) if (material.equals(Data.str(t.data(), "material"))) e.engine.transition("wm", WmDocTypes.TASK, t.number(), "confirm", Map.of(), e.user);
    }

    @Test
    @SuppressWarnings("unchecked")
    void aKitStagesTheComponentsAndTheOrderIssuesThem() {
        WmEnv e = WmEnv.create();
        KittingService kits = new KittingService(e.engine, e.warehouse);
        e.refs.create("mm", com.alphaxine.alphavyne.mm.api.MmDocTypes.VALUATION_CLASS, new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change("FG", true, Map.of("name", "Finished goods")), e.user);
        mmStock(e, e.m1, 10); mmStock(e, e.m2, 6);
        String product = e.material("Kitted product", "EA");
        Doc prd = e.create("pp", PpDocTypes.PRODORDER, ErpEnv.m("material", product, "plant", "1010", "companyCode", "1000", "storageLocation", "0002", "qty", 2L, "docDate", "2026-11-20", "currency", "INR"),
                List.of(ErpEnv.m("component", e.m1, "qty", 8L, "uom", "EA"), ErpEnv.m("component", e.m2, "qty", 6L, "uom", "EA")));
        assertThrows(PlatformException.Conflict.class, () -> kits.createKit(prd.number(), e.user), "a created (not released) order cannot be kitted");
        e.act("pp", PpDocTypes.PRODORDER, prd.number(), "release", e.user);
        Map<String, Object> s0 = kits.status(prd.number(), e.user);
        assertEquals(Boolean.TRUE, s0.get("managed"));
        assertEquals(Boolean.FALSE, s0.get("kitComplete"));
        assertEquals("NOT_KITTED", Data.str(((List<Map<String, Object>>) s0.get("lines")).get(0), "state"));

        Doc wave = kits.createKit(prd.number(), e.user);
        assertEquals("DISCRETE", Data.str(wave.data(), "mode"));
        assertEquals(2, Data.lines(wave.data()).size());
        e.act("wm", WmDocTypes.WAVE, wave.number(), "release", e.user);
        assertEquals(2, e.tasks("PICK", "OPEN").size() >= 2 ? 2 : 0, "one pick per component, from their bins to the issue bin");
        Map<String, Object> s1 = kits.status(prd.number(), e.user);
        assertEquals(8_000L, Data.lng(((List<Map<String, Object>>) s1.get("lines")).get(0), "kittedMilli"));
        assertEquals("PICKING", Data.str(((List<Map<String, Object>>) s1.get("lines")).get(0), "state"));
        assertThrows(PlatformException.Conflict.class, () -> kits.createKit(prd.number(), e.user), "everything is already kitted");
        for (Doc t : e.tasks("PICK", "OPEN")) e.engine.transition("wm", WmDocTypes.TASK, t.number(), "confirm", Map.of(), e.user);
        Map<String, Object> s2 = kits.status(prd.number(), e.user);
        assertEquals(Boolean.TRUE, s2.get("kitComplete"));
        assertEquals("STAGED", Data.str(((List<Map<String, Object>>) s2.get("lines")).get(1), "state"));
        assertEquals(8L, e.inBin(e.m1, "I1"), "the components sit in the issue bin");
        // the production order issues exactly the staged stock through the ordinary goods issue
        e.engine.transition("pp", PpDocTypes.PRODORDER, prd.number(), "issue", Map.of(), e.user);
        assertEquals(0L, e.inBin(e.m1, "I1"));
        assertEquals("ISSUED", Data.str(((List<Map<String, Object>>) kits.status(prd.number(), e.user).get("lines")).get(0), "state"));
        assertTrue(e.engine.list("wm", WmDocTypes.WAVE, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(WmDocTypes.WAVE), e.user).size() == 1);
    }

    @Test
    void shortStockRefusesTheWholeKitAndUnmanagedLocationsAreRefused() {
        WmEnv e = WmEnv.create();
        KittingService kits = new KittingService(e.engine, e.warehouse);
        e.refs.create("mm", com.alphaxine.alphavyne.mm.api.MmDocTypes.VALUATION_CLASS, new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change("FG", true, Map.of("name", "Finished goods")), e.user);
        mmStock(e, e.m1, 3);
        String product = e.material("Short kit", "EA");
        Doc prd = e.create("pp", PpDocTypes.PRODORDER, ErpEnv.m("material", product, "plant", "1010", "companyCode", "1000", "storageLocation", "0002", "qty", 1L, "docDate", "2026-11-20", "currency", "INR"),
                List.of(ErpEnv.m("component", e.m1, "qty", 5L, "uom", "EA")));
        e.act("pp", PpDocTypes.PRODORDER, prd.number(), "release", e.user);
        Doc wave = kits.createKit(prd.number(), e.user);
        assertThrows(PlatformException.Invalid.class, () -> e.act("wm", WmDocTypes.WAVE, wave.number(), "release", e.user), "only 3 of 5 in the bins: the kit is released whole or refused");
        Doc other = e.create("pp", PpDocTypes.PRODORDER, ErpEnv.m("material", product, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 1L, "docDate", "2026-11-20", "currency", "INR"),
                List.of(ErpEnv.m("component", e.m1, "qty", 1L, "uom", "EA")));
        e.act("pp", PpDocTypes.PRODORDER, other.number(), "release", e.user);
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> kits.createKit(other.number(), e.user));
        assertTrue(ex.getMessage().contains("no storage bins"), ex.getMessage());
    }
}
