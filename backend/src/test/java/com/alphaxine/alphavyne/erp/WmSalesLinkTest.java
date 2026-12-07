package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.internal.service.SalesDeliveryLookup;
import com.alphaxine.alphavyne.sd.internal.service.SalesOutboundLookup;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave 5: the Sales implementations of the warehouse and quality lookups, over real sales orders and deliveries (in-memory stores). */
class WmSalesLinkTest {
    @Test void salesAnswersTheWarehouseAboutDraftDeliveriesAndTheQualityModuleAboutGoodsIssue() {
        O2cScenarioTest.Fixture f = new O2cScenarioTest.Fixture();
        Doc order = f.confirmed(10);
        Doc dl = f.e.sdFlows.deliveryFromOrder(order.number(), null, null, f.e.user);
        var records = f.e.p.records();
        SalesOutboundLookup out = new SalesOutboundLookup(records);
        SalesDeliveryLookup del = new SalesDeliveryLookup(records);
        assertTrue(out.exists(dl.number()) && out.exists(order.number()));
        assertEquals(false, out.exists("DL-NOPE"));
        List<com.alphaxine.alphavyne.wm.api.OutboundDemandLookup.Line> lines = out.openDeliveryLines("1010", "0001");
        assertEquals(1, lines.size());
        assertEquals(f.goods, lines.get(0).material());
        assertEquals(10_000L, lines.get(0).qtyMilli());
        assertTrue(out.openDeliveryLines("1010", "0002").isEmpty(), "other storage locations are not mixed in");
        var before = del.find(dl.number()).orElseThrow();
        assertEquals("DRAFT", before.status());
        assertEquals(List.of(f.goods), before.materials());
        assertEquals(f.customer, before.customer());
        f.e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", f.e.user);
        assertEquals("POSTED", del.find(dl.number()).orElseThrow().status());
        assertTrue(out.openDeliveryLines("1010", "0001").isEmpty(), "a posted delivery is no longer open");
        assertTrue(del.find("DL-NOPE").isEmpty());
    }

    @Test void aCrossDockNamesARealOutboundDocumentAndOpenDeliveriesAreCandidates() {
        WmEnv e = WmEnv.create();
        e.outboundLookups.add(new com.alphaxine.alphavyne.wm.api.OutboundDemandLookup() {
            @Override public List<Line> openDeliveryLines(String plant, String sloc) { return List.of(new Line("DL-OPEN", e.m1, 12_000)); }
            @Override public boolean exists(String ref) { return ref.startsWith("DL-"); }
        });
        e.warehouse.receive("1010", "0002", e.m1, 30_000, "GR-1", "t");
        assertThrows(PlatformException.Invalid.class, () -> e.create("wm", "XDOCK", ErpEnv.m("plant", "1010", "storageLocation", "0002", "material", e.m1, "qty", 10, "inboundRef", "GR-1", "outboundRef", "NOT-A-DELIVERY"), null));
        e.create("wm", "XDOCK", ErpEnv.m("plant", "1010", "storageLocation", "0002", "material", e.m1, "qty", 10, "inboundRef", "GR-1", "outboundRef", "DL-77"), null);
        List<Map<String, Object>> cand = e.xdock.candidates("1010", "0002");
        assertEquals(1, cand.size());
        assertEquals("DL-OPEN", cand.get(0).get("outboundRef"));
        assertEquals(12_000L, Data.lng(cand.get(0), "qtyMilli"));
        e.p.config().values.put("wm.xdock.verify_outbound", false);
        e.create("wm", "XDOCK", ErpEnv.m("plant", "1010", "storageLocation", "0002", "material", e.m1, "qty", 5, "inboundRef", "GR-1", "outboundRef", "WHATEVER"), null);
    }
}
