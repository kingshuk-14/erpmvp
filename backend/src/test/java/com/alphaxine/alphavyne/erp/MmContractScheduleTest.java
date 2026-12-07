package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmScheduleTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** MM-004: contract maximum quantities enforced on orders and schedules, delivery schedules released to one order, consumption and open deliveries tracked (in-memory real services). */
class MmContractScheduleTest {
    private static String contract(SalesExtFixture f, long max) {
        Map<String, Object> data = ErpEnv.m("vendor", f.vendor, "validFrom", "2026-01-01", "validTo", "2027-12-31", "lines", List.of(ErpEnv.m("lineNo", 1L, "material", f.goods, "uom", "EA", "price", 4_000L, "maxQty", max)));
        f.e.p.records().of("src").insert(new Doc(0, "CONTRACT", "CT-9000001", "1000", "ACTIVE", f.vendor, java.time.LocalDate.parse("2026-01-01"), "INR", 0, data, "test", Instant.now(), "test", Instant.now(), 0));
        return "CT-9000001";
    }

    private static Doc po(SalesExtFixture f, String contract, long qty) {
        return f.e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", f.vendor, "docDate", "2026-11-19", "currency", "INR"),
                List.of(ErpEnv.m("material", f.goods, "qty", qty, "uom", "EA", "unitPrice", 4_000L, "contract", contract)));
    }

    private static Doc schedule(SalesExtFixture f, String contract, Object[]... lines) {
        List<Map<String, Object>> l = new java.util.ArrayList<>();
        for (Object[] x : lines) l.add(ErpEnv.m("material", f.goods, "qty", x[0], "deliveryDate", x[1]));
        return f.e.create("mm", MmScheduleTypes.SCHEDULE, ErpEnv.m("companyCode", "1000", "contract", contract, "plant", "1010", "docDate", "2026-11-19"), l);
    }

    @Test
    @SuppressWarnings("unchecked")
    void ordersCannotExceedTheContractMaximumAndACancelledOrderFreesIt() {
        SalesExtFixture f = new SalesExtFixture();
        String c = contract(f, 100);
        Doc first = po(f, c, 60);
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> po(f, c, 50));
        assertTrue(ex.getMessage().contains("maximum quantity 100") && ex.getMessage().contains("60"), ex.getMessage());
        po(f, c, 40);                                   // exactly the rest
        f.e.act("mm", MmDocTypes.PO, first.number(), "cancel", f.e.user);
        po(f, c, 50);                                   // 40 + 50 = 90 fits once the 60 is cancelled
        Map<String, Object> s = f.e.contractConsumption.status(c);
        Map<String, Object> line = ((List<Map<String, Object>>) s.get("lines")).get(0);
        assertEquals(90_000L, Data.lng(line, "orderedMilli"));
        assertEquals(10_000L, Data.lng(line, "remainingMilli"));
        assertEquals(9_000L, Data.lng(line, "utilisationBp"));
        assertEquals(360_000L, Data.lng(line, "orderedValue"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void deliverySchedulesAreCheckedReleasedToOneOrderAndTracked() {
        SalesExtFixture f = new SalesExtFixture();
        String c = contract(f, 100);
        Doc s1 = schedule(f, c, new Object[] {30L, "2026-11-10"}, new Object[] {20L, "2027-01-15"});
        assertThrows(PlatformException.Invalid.class, () -> schedule(f, c, new Object[] {60L, "2027-02-01"}), "50 scheduled + 60 > 100");
        assertThrows(PlatformException.Invalid.class, () -> schedule(f, c, new Object[] {1L, "2028-06-01"}), "after the contract validity");
        assertEquals(50_000L, Data.lng(((List<Map<String, Object>>) f.e.contractConsumption.status(c).get("lines")).get(0), "scheduledMilli"));
        Doc po = f.e.scheduleFlows.release(s1.number(), f.e.user);
        assertEquals(2, ((List<?>) po.data().get("lines")).size(), "one order line per scheduled delivery");
        assertEquals("2027-01-15", Data.str(Data.lines(po.data()).get(1), "deliveryDate"));
        assertEquals(4_000L, Data.lng(Data.lines(po.data()).get(0), "unitPrice"), "priced from the contract");
        assertEquals("RELEASED", f.e.engine.get("mm", MmScheduleTypes.SCHEDULE, s1.number(), f.e.user).status());
        assertEquals(po.number(), Data.str(f.e.engine.get("mm", MmScheduleTypes.SCHEDULE, s1.number(), f.e.user).data(), "po"));
        assertThrows(PlatformException.Conflict.class, () -> f.e.scheduleFlows.release(s1.number(), f.e.user), "released once");
        Map<String, Object> st = f.e.contractConsumption.status(c);
        assertEquals(0L, Data.lng(((List<Map<String, Object>>) st.get("lines")).get(0), "scheduledMilli"), "the released schedule is now an order");
        assertEquals(50_000L, Data.lng(((List<Map<String, Object>>) st.get("lines")).get(0), "orderedMilli"));
        f.e.act("mm", MmDocTypes.PO, po.number(), "release", f.e.user);
        List<Map<String, Object>> open = (List<Map<String, Object>>) f.e.contractConsumption.status(c).get("openDeliveries");
        assertEquals(2, open.size());
        assertEquals(Boolean.TRUE, open.get(0).get("overdue"), "2026-11-10 is before today");
        assertEquals(Boolean.FALSE, open.get(1).get("overdue"));
    }
}
