package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** A-766: the storage location of a goods receipt is optional when EVERY line is kind=SERVICE and mandatory as soon as one stock line is on the receipt. */
class Wave9ReceiptStorageTest {
    private Doc po(Wave8ServiceAccrualTest.Fix x, boolean service, boolean goods) {
        List<Map<String, Object>> ls = new java.util.ArrayList<>();
        if (service) ls.add(x.line(10, 20_000, "COST_CENTER", "CC-IT"));
        if (goods) ls.add(ErpEnv.m("material", x.f.goods, "qty", 10L, "uom", "EA", "unitPrice", 100L));
        Doc p = x.e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", x.f.vendor, "docDate", "2026-10-01", "currency", "INR"), ls);
        return x.e.act("mm", MmDocTypes.PO, p.number(), "release", x.e.user);
    }

    private Doc gr(Wave8ServiceAccrualTest.Fix x, Doc po, String sloc, long... lines) {
        Map<String, Object> h = ErpEnv.m("companyCode", "1000", "plant", "1010", "po", po.number(), "docDate", "2026-10-05");
        if (sloc != null) h.put("storageLocation", sloc);
        List<Map<String, Object>> ls = new java.util.ArrayList<>();
        for (long n : lines) ls.add(ErpEnv.m("poLine", n, "qty", 10L));
        return x.e.create("mm", MmDocTypes.GR, h, ls);
    }

    @Test void aReceiptOfServiceLinesOnlyNeedsNoStorageLocationAndPosts() {
        var x = new Wave8ServiceAccrualTest.Fix();
        Doc g = gr(x, po(x, true, false), null, 1L);
        assertEquals("POSTED", x.e.act("mm", MmDocTypes.GR, g.number(), "post", x.e.user).status());
    }

    @Test void aStockLineMakesItMandatoryAgain() {
        var x = new Wave8ServiceAccrualTest.Fix();
        Doc goodsOnly = po(x, false, true);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> gr(x, goodsOnly, null, 1L)).getMessage().contains("Storage location is required"));
        assertThrows(PlatformException.Invalid.class, () -> gr(x, goodsOnly, "  ", 1L));
        Doc mixed = po(x, true, true);
        assertThrows(PlatformException.Invalid.class, () -> gr(x, mixed, null, 1L, 2L), "service plus stock: mandatory");
        assertEquals("DRAFT", gr(x, mixed, null, 1L).status(), "receiving only the service line of a mixed order needs none");
        Doc ok = gr(x, mixed, "0001", 1L, 2L);
        assertEquals("POSTED", x.e.act("mm", MmDocTypes.GR, ok.number(), "post", x.e.user).status());
    }

    @Test void theReceiptFromOrderShortcutFollowsTheSameRule() {
        var x = new Wave8ServiceAccrualTest.Fix();
        Doc svc = po(x, true, false), goods = po(x, false, true);
        assertTrue(x.e.purchasingFlows.createReceiptFromOrder(svc.number(), null, x.e.user).data().get("storageLocation") == null);
        assertThrows(PlatformException.Invalid.class, () -> x.e.purchasingFlows.createReceiptFromOrder(goods.number(), "", x.e.user));
    }
}
