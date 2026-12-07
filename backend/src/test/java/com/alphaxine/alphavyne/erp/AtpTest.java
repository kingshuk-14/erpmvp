package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.internal.service.SalesOrderService.Promise;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** SD-002: availability promising from stock, reservations, open supply with dates; refusal of late promises by configuration. */
class AtpTest {
    @Test void promiseUsesStockThenDatedSupplyAndReservationsReduceWhatIsFree() {
        O2cScenarioTest.Fixture f = new O2cScenarioTest.Fixture();
        LocalDate today = LocalDate.now(f.e.p.clock());
        Promise now = f.e.salesOrders.promise(f.goods, "1010", 60_000, null, null, "1000");
        assertEquals("AVAILABLE", now.status());
        assertEquals(today, now.date());
        Promise short1 = f.e.salesOrders.promise(f.goods, "1010", 150_000, null, null, "1000");
        assertEquals("SHORT", short1.status(), "no supply is known yet");
        // an open purchase order of 100 due in January covers 150 from that date
        Doc po = f.e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", f.vendor, "docDate", "2026-11-19", "currency", "INR"),
                List.of(ErpEnv.m("material", f.goods, "qty", 100L, "uom", "EA", "unitPrice", 4_000L, "deliveryDate", "2027-01-15")));
        f.e.act("mm", MmDocTypes.PO, po.number(), "release", f.e.user);
        Promise sched = f.e.salesOrders.promise(f.goods, "1010", 150_000, null, null, "1000");
        assertEquals("SCHEDULED", sched.status());
        assertEquals(LocalDate.parse("2027-01-15"), sched.date());
        assertEquals(po.number(), sched.source());
        assertEquals("LATE", f.e.salesOrders.promise(f.goods, "1010", 150_000, LocalDate.parse("2026-12-01"), null, "1000").status());
        // a reservation of 70 leaves 30 free now
        f.e.p.config().values.put("mm.reservation.skip_availability_check", false);
        f.e.create("mm", MmDocTypes.RESV, ErpEnv.m("companyCode", "1000", "plant", "1010", "costObjectType", "COST_CENTER", "costObject", "CC1000", "requiredDate", "2026-12-01"), List.of(ErpEnv.m("material", f.goods, "qty", 70)));
        assertEquals(30_000, f.e.salesOrders.promise(f.goods, "1010", 60_000, null, null, "1000").freeNowMilli());
        assertEquals("SCHEDULED", f.e.salesOrders.promise(f.goods, "1010", 60_000, null, null, "1000").status());
        // supply switched off: only stock counts
        f.e.p.config().values.put("sd.atp.include_supply", false);
        assertEquals("SHORT", f.e.salesOrders.promise(f.goods, "1010", 60_000, null, null, "1000").status());
    }

    @Test void confirmingAnOrderRecordsThePromiseDateAndCanRefuseALatePromise() {
        O2cScenarioTest.Fixture f = new O2cScenarioTest.Fixture();
        Doc po = f.e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", f.vendor, "docDate", "2026-11-19", "currency", "INR"),
                List.of(ErpEnv.m("material", f.goods, "qty", 100L, "uom", "EA", "unitPrice", 4_000L, "deliveryDate", "2027-01-15")));
        f.e.act("mm", MmDocTypes.PO, po.number(), "release", f.e.user);
        Map<String, Object> l = ErpEnv.m("material", f.goods, "qty", 150L, "uom", "EA");
        Doc so = f.e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", f.customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR", "requestedDate", "2026-12-01"), List.of(l));
        Doc ok = f.e.act("sd", SdDocTypes.ORDER, so.number(), "confirm", f.e.user);
        Map<String, Object> line = Data.lines(ok.data()).get(0);
        assertEquals("LATE", line.get("atpStatus"));
        assertEquals("2027-01-15", line.get("atpDate"));
        f.e.p.config().values.put("sd.atp.block_on_late", true);
        Doc so2 = f.e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", f.customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR", "requestedDate", "2026-12-01"), List.of(ErpEnv.m("material", f.goods, "qty", 20L, "uom", "EA")));
        // 20 are free after the first order's 150? stock 100 - committed 150 < 0, supply covers 100 more: still late
        try { f.e.act("sd", SdDocTypes.ORDER, so2.number(), "confirm", f.e.user); throw new AssertionError("expected refusal"); }
        catch (PlatformException.Invalid e) { assertTrue(e.getMessage().contains("later than the requested"), e.getMessage()); }
    }
}
