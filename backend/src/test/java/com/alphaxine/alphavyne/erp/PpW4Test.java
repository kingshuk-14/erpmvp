package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.pp.internal.service.PpReportService;
import com.alphaxine.alphavyne.pp.internal.service.StockRequirementsService;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Gap wave 4 production planning (PP #9, 10, 13, 18-20, 23, 26, 40, 45, 48, 79) over the real services; every behaviour is off until its key is on. The test clock is 2026-11-19. */
class PpW4Test {
    static PpScenarioTest.Fix fix() { return new PpScenarioTest.Fix(PpQmW4Env.inMemory()); }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rows(Doc run, String key) { return (List<Map<String, Object>>) run.data().get(key); }

    private static void salesOrder(PpScenarioTest.Fix f, long qty, String requested) {
        Doc so = f.e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", f.e.partner("CUSTOMER"), "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR", "requestedDate", requested),
                List.of(ErpEnv.m("material", f.fg, "qty", qty, "uom", "EA", "unitPrice", 10_000L)));
        f.e.act("sd", SdDocTypes.ORDER, so.number(), "confirm", f.e.user);
    }

    private static Doc ref(PpScenarioTest.Fix f, String kind, String code, Map<String, Object> d) { return f.e.refs.create("pp", kind, new ReferenceService.Change(code, true, d), f.e.user); }

    private static Doc order(PpScenarioTest.Fix f, long qty, String due) {
        Map<String, Object> h = ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", qty, "docDate", "2026-11-19", "currency", "INR");
        if (due != null) h.put("dueDate", due);
        return f.e.create("pp", PpDocTypes.PRODORDER, h, null);
    }

    @Test void plantMrpDataIsIgnoredWhileOffAndRulesPlanningWhenOn() {
        PpScenarioTest.Fix f = fix();
        salesOrder(f, 25, "2026-12-15");
        ref(f, PpDocTypes.MRPDATA, "D1", ErpEnv.m("material", f.fg, "plant", "1010", "mrpType", "ND", "controller", "C1"));
        assertEquals(1, rows(f.e.mrp.run("1010", "1000", "0001", f.e.user), "planned").size(), "off: the data changes nothing");
        assertThrows(PlatformException.Invalid.class, () -> f.e.mrp.run("1010", "1000", "0001", null, "C1", f.e.user), "a controller scope needs the plant data");
        f.e.p.config().values.put("pp.mrp.plant_data_enabled", true);
        Doc nd = f.e.mrp.run("1010", "1000", "0001", f.e.user);
        assertEquals(0, rows(nd, "planned").size(), "MRP type ND is not planned");
        assertTrue(((List<?>) nd.data().get("notes")).stream().anyMatch(n -> String.valueOf(n).contains("MRP type ND")));
        assertThrows(PlatformException.Invalid.class, () -> ref(f, PpDocTypes.MRPDATA, "D2", ErpEnv.m("material", f.fg, "plant", "1010")), "one active record per product and plant");
        f.e.refs.update("pp", PpDocTypes.MRPDATA, "D1", new ReferenceService.Change("D1", true, ErpEnv.m("material", f.fg, "plant", "1010", "mrpType", "PD", "controller", "C1", "lotKey", "FIXED", "fixedLot", 10L, "maxLot", 20L, "inhouseDays", 3L)), f.e.user);
        assertEquals(0, rows(f.e.mrp.run("1010", "1000", "0001", null, "C2", f.e.user), "planned").size(), "another controller's product gets no proposal");
        Doc run = f.e.mrp.run("1010", "1000", "0001", null, "C1", f.e.user);
        Map<String, Object> row = rows(run, "planned").get(0);
        assertEquals(30_000L, Data.lng(row, "proposalMilli"), "25 rounded up to multiples of the fixed lot 10");
        List<?> extra = (List<?>) row.get("extraPlannedOrders");
        assertEquals(1, extra.size(), "split by the maximum lot of 20: 20 and 10");
        Doc first = f.e.engine.get("pp", PpDocTypes.PLANORDER, (String) row.get("plannedOrder"), f.e.user), second = f.e.engine.get("pp", PpDocTypes.PLANORDER, (String) extra.get(0), f.e.user);
        assertEquals(30L, Data.dec(first.data().get("qty")).add(Data.dec(second.data().get("qty"))).longValue());
        assertEquals(run.number(), Data.str(second.data(), "run"), "the extra planned order belongs to the run");
        assertEquals("2026-12-10", Data.str(first.data(), "startDate"), "three working days in-house time before 15 December");
        // the next run replaces both
        assertEquals(1, f.e.engine.list("pp", PpDocTypes.PLANORDER, RecordStore.Query.of(PpDocTypes.PLANORDER).status("OPEN"), f.e.user).stream().filter(x -> second.number().equals(x.number())).count() + 1 - 1 + 0, "second still open before the next run");
        f.e.mrp.run("1010", "1000", "0001", null, "C1", f.e.user);
        assertEquals("CANCELLED", f.e.engine.get("pp", PpDocTypes.PLANORDER, second.number(), f.e.user).status());
    }

    @Test void capacityProfilesAndPlannedDowntimeChangeTheCapacityOnlyWhenOn() {
        PpScenarioTest.Fix f = fix();
        LocalDate mon = LocalDate.parse("2026-11-23");
        long base = Data.lng(days(f, mon).get(0), "capacityMilli");
        ref(f, PpDocTypes.WC_CAPACITY, "P1", ErpEnv.m("workCentre", "WC1", "plant", "1010", "machines", 2L, "shiftsPerDay", 2L, "minutesPerShift", 400L, "efficiencyBp", 5000L, "queueDays", 1L));
        f.e.create("pp", PpDocTypes.DOWNTIME, ErpEnv.m("plant", "1010", "workCentre", "WC1", "date", "2026-11-24", "minutes", 100L, "reason", "MAINTENANCE", "planned", true), null);
        assertEquals(base, Data.lng(days(f, mon).get(0), "capacityMilli"), "off: hours per day as before");
        f.e.p.config().values.put("pp.capacity.profile_enabled", true);
        List<Map<String, Object>> d = days(f, mon);
        assertEquals(2L * 2 * 400 * 1000 * 5000 / 10_000, Data.lng(d.get(0), "capacityMilli"), "machines x shifts x minutes x efficiency");
        assertEquals(800_000L - 100_000L, Data.lng(d.get(1), "capacityMilli"), "planned downtime of 100 minutes on the 24th");
        assertThrows(PlatformException.Invalid.class, () -> ref(f, PpDocTypes.WC_CAPACITY, "P2", ErpEnv.m("workCentre", "WC9", "plant", "1010", "shiftsPerDay", 2L)), "shifts need minutes per shift");
        assertThrows(PlatformException.Invalid.class, () -> ref(f, PpDocTypes.WC_CAPACITY, "P3", ErpEnv.m("workCentre", "WC1", "plant", "1010")), "one profile per work centre and plant");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> days(PpScenarioTest.Fix f, LocalDate from) {
        return (List<Map<String, Object>>) f.e.scheduling.capacity("1010", from, 3).stream().filter(x -> "WC1".equals(x.get("workCentre"))).findFirst().orElseThrow().get("days");
    }

    @Test void releaseChecksComponentAvailabilityByMode() {
        PpScenarioTest.Fix f = fix();
        Doc big = order(f, 100, null);   // needs 200 of component A, 100 in stock
        assertEquals("RELEASED", f.act(big, "release").status(), "OFF by default");
        Doc big2 = order(f, 100, null);
        f.e.p.config().values.put("pp.release.check_mode", "BLOCK");
        assertThrows(PlatformException.Invalid.class, () -> f.act(big2, "release"));
        assertEquals("CREATED", f.get(big2).status());
        assertEquals("RELEASED", f.act(order(f, 10, null), "release").status(), "enough stock");
        f.e.p.config().values.put("pp.release.check_mode", "WARN");
        Doc warned = f.act(big2, "release");
        assertEquals("RELEASED", warned.status());
        assertEquals(1, ((List<?>) warned.data().get("availabilityShortages")).size());
    }

    @Test void deliveryCompleteAndUnderDeliveryTolerance() {
        PpScenarioTest.Fix f = fix();
        Doc o = order(f, 10, null);
        f.act(o, "release"); f.act(o, "issue");
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "receive", "qty", 9L, "deliveryComplete", true), "off");
        f.e.p.config().values.put("pp.receipt.delivery_complete_enabled", true);
        f.e.p.config().values.put("pp.receipt.underdelivery_bp", 1000L);
        Doc o2 = order(f, 10, null);
        f.act(o2, "release"); f.act(o2, "issue");
        f.act(o2, "receive", "qty", 8L);
        assertThrows(PlatformException.Invalid.class, () -> f.act(o2, "complete"), "8 of 10 is below the 10% tolerance");
        assertThrows(PlatformException.Invalid.class, () -> f.act(o2, "receive", "qty", 0L, "deliveryComplete", true));
        f.act(o2, "receive", "qty", 1L, "deliveryComplete", true);
        assertTrue(Data.bool(f.get(o2).data(), "deliveryComplete"));
        assertThrows(PlatformException.Conflict.class, () -> f.act(o2, "receive", "qty", 1L), "nothing more after complete");
        assertEquals("TECO", f.act(o2, "complete").status());
    }

    @Test void productionVersionPicksTheBomByLotSize() {
        PpScenarioTest.Fix f = fix();
        String bom1 = f.e.engine.list("plm", PlmDocTypes.BOM, RecordStore.Query.of(PlmDocTypes.BOM), f.e.user).get(0).number();
        Doc bom2 = f.e.create("plm", PlmDocTypes.BOM, ErpEnv.m("material", f.fg, "plant", "1010", "version", "2", "validFrom", "2026-02-01", "baseQty", 10L, "uom", "EA"), List.of(ErpEnv.m("component", f.a, "qty", 5L, "uom", "EA")));
        f.e.act("plm", PlmDocTypes.BOM, bom2.number(), "release", f.e.user);
        ref(f, PpDocTypes.PRODVERSION, "V1", ErpEnv.m("material", f.fg, "plant", "1010", "bom", bom2.number(), "lotFrom", 1L, "lotTo", 50L));
        ref(f, PpDocTypes.PRODVERSION, "V2", ErpEnv.m("material", f.fg, "plant", "1010", "bom", bom1, "lotFrom", 51L));
        assertEquals(1, Data.lines(order(f, 100, null).data()).size(), "off: the newest BOM valid on the date, lot size ignored");
        f.e.p.config().values.put("pp.prodversion.enabled", true);
        Doc small = order(f, 10, null);
        assertEquals(1, Data.lines(small.data()).size(), "lot 10 uses the old BOM with one component");
        assertEquals("V1", Data.str(small.data(), "productionVersion"));
        assertEquals(2, Data.lines(order(f, 100, null).data()).size());
        ref(f, PpDocTypes.PRODVERSION, "V3", ErpEnv.m("material", f.fg, "plant", "1010", "bom", bom1, "lotFrom", 1L, "lotTo", 100L));
        assertThrows(PlatformException.Invalid.class, () -> order(f, 10, null), "two versions fit: fail closed");
        assertThrows(PlatformException.Invalid.class, () -> ref(f, PpDocTypes.PRODVERSION, "V4", ErpEnv.m("material", f.fg, "plant", "1010")), "names neither BOM nor routing");
    }

    @Test void stockRequirementsListAndScheduleAdherence() {
        PpScenarioTest.Fix f = fix();
        salesOrder(f, 10, "2026-12-01");
        Doc o = order(f, 10, "2026-11-10");   // already past due
        StockRequirementsService svc = new StockRequirementsService(f.e.p.records(), f.e.stock, f.e.sdFlows, f.e.engine, f.e.p.clock());
        Map<String, Object> list = svc.list(f.fg, "1010", f.e.user);
        List<?> rows = (List<?>) list.get("rows");
        assertEquals(2, rows.size());
        Map<?, ?> r0 = (Map<?, ?>) rows.get(0), r1 = (Map<?, ?>) rows.get(1);
        assertEquals("Production order", r0.get("element"), "the receipt dated 10 November comes first and is late");
        assertEquals("Sales order", r1.get("element"));
        assertEquals(0L, Data.lng(list, "endAvailableMilli"));
        assertNotNull(r0.get("late"));
        assertThrows(PlatformException.Invalid.class, () -> svc.list(null, "1010", f.e.user));
        Map<String, Object> adh = new PpReportService(f.e.p.records(), f.e.p.clock()).scheduleAdherence("1010");
        assertEquals(1L, Data.lng(adh, "openPastDue"));
        assertEquals(0L, Data.lng(adh, "adherenceBp"));
        assertFalse(((List<?>) adh.get("orders")).isEmpty());
        assertEquals(o.number(), ((Map<?, ?>) ((List<?>) adh.get("orders")).get(0)).get("order"));
    }
}
