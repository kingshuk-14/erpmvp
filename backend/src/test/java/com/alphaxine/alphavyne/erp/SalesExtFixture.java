package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.util.List;
import java.util.Map;

/** Stock of 100 widgets in plant 1010, a price condition (100.00), one customer: the base of the wave 2 sales tests. */
final class SalesExtFixture {
    final SalesExtEnv e = SalesExtEnv.inMemory();
    final String customer = e.partner("CUSTOMER"), other = e.partner("CUSTOMER"), vendor = e.partner("VENDOR"), goods = e.material("Widget", "EA"), spare = e.material("Spare", "EA");

    SalesExtFixture() {
        e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished goods")), e.user);
        for (String m : new String[] {goods, spare}) e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", m, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null);
        Doc po = e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"),
                List.of(ErpEnv.m("material", goods, "qty", 100L, "uom", "EA", "unitPrice", 4_000L), ErpEnv.m("material", spare, "qty", 100L, "uom", "EA", "unitPrice", 1_000L)));
        e.act("mm", MmDocTypes.PO, po.number(), "release", e.user);
        Doc gr = e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", 100L), ErpEnv.m("poLine", 2L, "qty", 100L)));
        e.act("mm", MmDocTypes.GR, gr.number(), "post", e.user);
        e.create("sd", SdDocTypes.CONDITION, ErpEnv.m("conditionType", "PRICE", "material", goods, "validFrom", "2026-01-01", "value", 10_000L), null);
    }

    Doc order(String customer, String contract, Object qty, Long price) {
        Map<String, Object> l = ErpEnv.m("material", goods, "qty", qty, "uom", "EA");
        if (price != null) l.put("unitPrice", price);
        Map<String, Object> h = ErpEnv.m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR");
        if (contract != null) h.put("contract", contract);
        return e.create("sd", SdDocTypes.ORDER, h, List.of(l));
    }
}
