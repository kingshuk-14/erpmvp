package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.ReservationApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** MM-014: reservations raised automatically by Production (components of a released order) and Plant Maintenance (spares of a released order), over the real services (in-memory stores). */
class AutoReservationTest {
    private static Doc order(PpScenarioTest.Fix f, long qty) {
        return f.e.create("pp", PpDocTypes.PRODORDER, ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", qty, "docDate", "2026-11-20", "dueDate", "2026-11-30", "currency", "INR"), null);
    }

    private static Doc resv(ErpEnv e, String number) { return e.p.records().of("mm").find(MmDocTypes.RESV, number).orElseThrow(); }

    private static long line(Doc r, String material, String key) {
        for (Map<String, Object> l : Data.lines(r.data())) if (material.equals(Data.str(l, "material"))) return key.equals("qty") ? com.alphaxine.alphavyne.platform.common.records.Qty.milli(l, "qty") : Data.lng(l, key);
        return -1;
    }

    @Test void releasingAProductionOrderReservesItsComponentsOnlyWhenSwitchedOnAndShowsAnyShortfall() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();                      // 100 housings and 100 seals; 10 pumps need 20 housings and 10 seals
        Doc off = f.act(order(f, 10), "release");
        assertNull(f.get(off).data().get("reservation"), "off by default: a planner reserves by hand");
        f.e.p.config().values.put("pp.reservation.auto", true);

        Doc o1 = order(f, 10);
        f.act(o1, "release");
        String r1 = Data.str(f.get(o1).data(), "reservation");
        Doc res = resv(f.e, r1);
        assertEquals("OPEN", res.status());
        assertEquals("PRODUCTION_ORDER", Data.str(res.data(), "costObjectType"));
        assertEquals(o1.number(), Data.str(res.data(), "costObject"));
        assertEquals(Boolean.TRUE, res.data().get("auto"));
        assertEquals(20_000L, line(res, f.a, "qty"));
        assertEquals(10_000L, line(res, f.b, "qty"));
        assertEquals(80_000L, f.e.stock.atp(f.a, "1010"), "the earmarked housings are no longer promised to others");
        assertTrue(((List<?>) f.get(o1).data().get("reservationShortfall")).isEmpty());
        assertTrue(f.e.p.links().flow(new com.alphaxine.alphavyne.platform.documents.api.DocumentRef("PP_PRODORDER", o1.number()), 20).stream().anyMatch(l -> l.target().type().equals("MM_RESV") && l.target().id().equals(r1)), "document flow: order to reservation");

        // 40 pumps need 80 housings: all free housings are taken; a third order finds none and records the shortfall instead of failing the release
        Doc o2 = order(f, 40);
        f.act(o2, "release");
        assertEquals(80_000L, line(resv(f.e, Data.str(f.get(o2).data(), "reservation")), f.a, "qty"));
        Doc o3 = order(f, 10);
        f.act(o3, "release");
        Doc d3 = f.get(o3);
        assertEquals("RELEASED", d3.status());
        List<Map<String, Object>> sf = Data.lines(Data.mapOf("lines", d3.data().get("reservationShortfall")));
        assertEquals(1, sf.size());
        assertEquals(f.a, sf.get(0).get("component"));
        assertEquals(20_000L, Data.lng(sf.get(0), "qtyMilli"));
        Doc r3 = resv(f.e, Data.str(d3.data(), "reservation"));
        assertEquals(-1L, line(r3, f.a, "qty"), "nothing of the housing could be reserved");
        assertEquals(10_000L, line(r3, f.b, "qty"));

        // the order's own issue takes its own earmarked stock; the reserved stock of others stays protected
        f.act(o1, "issue");
        Doc after = resv(f.e, r1);
        assertEquals("ISSUED", after.status(), "issuing the components consumed the reservation");
        assertEquals(20_000L, line(after, f.a, "issuedMilli"));
        assertTrue(f.e.p.links().flow(new com.alphaxine.alphavyne.platform.documents.api.DocumentRef("MM_RESV", r1), 20).stream().anyMatch(l -> l.source().type().equals("MM_RESV") && l.target().type().equals("PP_PRODORDER")), "document flow: reservation to the issuing order");
        PlatformException.Invalid blocked = assertThrows(PlatformException.Invalid.class, () -> f.act(o3, "issue"));
        assertTrue(String.join(" ", blocked.errors()).contains("reserved for other cost objects"), "order 3 may not take the housings earmarked for order 2: " + blocked.errors());

        // cancelling an untouched order releases its reservation
        String r2 = Data.str(f.get(o2).data(), "reservation");
        f.act(o2, "cancel");
        assertEquals("CANCELLED", resv(f.e, r2).status());
        assertEquals(80_000L, f.e.stock.atp(f.a, "1010") - 0L, "100 housings less the 20 issued, nothing reserved any more");
        assertEquals(0L, f.e.stock.reservedMilli(f.a, "1010", null));
    }

    @Test void aPartlyIssuedReservationIsClosedWhenTheOrderIsCompleted() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        f.e.p.config().values.put("pp.reservation.auto", true);
        Doc o = order(f, 10);
        f.act(o, "release");
        String r = Data.str(f.get(o).data(), "reservation");
        f.act(o, "issue", "component", f.a, "qty", 5L);
        assertEquals("PARTIALLY_ISSUED", resv(f.e, r).status());
        assertEquals(5_000L, line(resv(f.e, r), f.a, "issuedMilli"));
        f.act(o, "confirm", "operation", 10L, "minutes", 48L);
        f.act(o, "receive", "qty", 10L);
        f.act(o, "complete");
        assertEquals("CLOSED", resv(f.e, r).status(), "what was not issued is released when production is technically complete");
        assertEquals(0L, f.e.stock.reservedMilli(f.a, "1010", null));
        assertEquals(0L, f.e.stock.reservedMilli(f.b, "1010", null));
    }

    @Test void releasingAMaintenanceOrderReservesItsSparesAndTheSparesForecastDoesNotCountThemTwice() {
        PmScenarioTest.Fix f = new PmScenarioTest.Fix();                       // 10 bearings
        f.e.p.config().values.put("pm.reservation.auto", true);
        Doc o1 = f.order(f.pump, "CORRECTIVE", f.spare, 6L);
        Doc o2 = f.order(f.pump, "CORRECTIVE", f.spare, 6L);
        f.e.act("pm", PmDocTypes.ORDER, o1.number(), "release", f.e.user);
        Doc r1 = f.e.engine.get("pm", PmDocTypes.ORDER, o1.number(), f.e.user);
        Doc res1 = resv(f.e, Data.str(r1.data(), "reservation"));
        assertEquals("MAINTENANCE_ORDER", Data.str(res1.data(), "costObjectType"));
        assertEquals(6_000L, line(res1, f.spare, "qty"));
        f.e.act("pm", PmDocTypes.ORDER, o2.number(), "release", f.e.user);
        Doc r2 = f.e.engine.get("pm", PmDocTypes.ORDER, o2.number(), f.e.user);
        assertEquals(4_000L, line(resv(f.e, Data.str(r2.data(), "reservation")), f.spare, "qty"), "only 4 of the 6 bearings were still free");
        assertEquals(2_000L, Data.lng(Data.lines(Data.mapOf("lines", r2.data().get("reservationShortfall"))).get(0), "qtyMilli"));
        // 12 needed by the two orders, 10 in stock: the forecast says 2 short (not 12, as it would if the earmarked parts were counted twice)
        @SuppressWarnings("unchecked") Map<String, Object> row = ((List<Map<String, Object>>) f.e.spares.forecast("1010", null, f.e.user).get("rows")).get(0);
        assertEquals(2_000L, Data.lng(row, "shortfallMilli"));
        // issuing the parts consumes the reservation; cancelling the other order releases its reservation
        f.e.act("pm", PmDocTypes.ORDER, o1.number(), "issue_parts", f.e.user);
        assertEquals("ISSUED", resv(f.e, Data.str(r1.data(), "reservation")).status());
        f.e.act("pm", PmDocTypes.ORDER, o2.number(), "cancel", f.e.user);
        assertEquals("CANCELLED", resv(f.e, Data.str(r2.data(), "reservation")).status());
        assertEquals(0L, f.e.stock.reservedMilli(f.spare, "1010", null));
    }

    @Test void theReservationApiValidatesTheCostObjectKeepsAnExistingReservationAndIgnoresUnknownReleases() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        ReservationApi api = f.e.reservationService;
        ReservationApi.Request bad = new ReservationApi.Request("PRODUCTION_ORDER", "PRD-9999999", "1000", "1010", null, java.time.LocalDate.parse("2026-11-30"), List.of(new ReservationApi.Line(f.a, 1_000)), null);
        assertThrows(PlatformException.Invalid.class, () -> api.reserve(bad, "tester"));
        Doc o = order(f, 10);
        ReservationApi.Request ok = new ReservationApi.Request("PRODUCTION_ORDER", o.number(), "1000", "1010", "0001", java.time.LocalDate.parse("2026-11-30"), List.of(new ReservationApi.Line(f.a, 3_000)), "by hand");
        ReservationApi.Reserved first = api.reserve(ok, "tester");
        assertTrue(first.created());
        ReservationApi.Reserved again = api.reserve(ok, "tester");
        assertEquals(first.number(), again.number());
        assertEquals(false, again.created(), "one reservation per cost object");
        api.consume(first.number(), f.b, 1_000, "PP_PRODORDER", o.number(), "tester");      // a material that is not on it: nothing happens
        assertEquals("OPEN", resv(f.e, first.number()).status());
        api.consume(first.number(), f.a, 9_000, "PP_PRODORDER", o.number(), "tester");      // clamped to the 3 reserved
        assertEquals("ISSUED", resv(f.e, first.number()).status());
        api.release("PRODUCTION_ORDER", o.number(), "nothing open", "tester");               // no open reservation: no effect
        api.release("PRODUCTION_ORDER", "PRD-0000000", "unknown", "tester");
        assertEquals("ISSUED", resv(f.e, first.number()).status());
        assertEquals(java.util.Optional.empty(), api.openReservation("PRODUCTION_ORDER", o.number()));
    }
}
