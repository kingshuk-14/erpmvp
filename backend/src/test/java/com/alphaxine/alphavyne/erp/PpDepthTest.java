package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.pp.internal.service.ReworkService.Defect;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Production strategies, rework loop, work instructions, alerts and OEE over the real services (in-memory stores). */
class PpDepthTest {
    private static List<Map<String, Object>> alertList(PpScenarioTest.Fix f, String status) {
        return f.e.engine.list("pp", PpDocTypes.ALERT, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PpDocTypes.ALERT).status(status).limit(500), f.e.user).stream().map(Doc::data).toList();
    }

    private static Doc order(PpScenarioTest.Fix f, long qty, Object... extra) {
        Map<String, Object> h = ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", qty, "docDate", "2026-11-20", "currency", "INR");
        for (int i = 0; i < extra.length; i += 2) h.put((String) extra[i], extra[i + 1]);
        return f.e.create("pp", PpDocTypes.PRODORDER, h, null);
    }

    private static Doc salesOrder(PpScenarioTest.Fix f, String customer, String material, long qty) {
        Doc so = f.e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR", "requestedDate", "2026-12-15"),
                List.of(ErpEnv.m("material", material, "qty", qty, "uom", "EA", "unitPrice", 10_000L)));
        return f.e.act("sd", SdDocTypes.ORDER, so.number(), "confirm", f.e.user);
    }

    @Test void madeToOrderPlansEachSalesOrderLineExactlyAndDoesNotPlanTwice() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        String customer = f.e.partner("CUSTOMER");
        f.e.refs.create("pp", PpDocTypes.MRP_PARAM, new ReferenceService.Change(f.fg, true, Map.of("name", "Pump MTO", "mode", "MTO", "lotSize", 10L)), f.e.user);
        Doc so1 = salesOrder(f, customer, f.fg, 5), so2 = salesOrder(f, customer, f.fg, 3);
        Doc run = f.e.mrp.run("1010", "1000", "0001", f.e.user);
        List<Map<String, Object>> planned = (List<Map<String, Object>>) run.data().get("planned");
        assertEquals(2, planned.size());
        Map<String, Map<String, Object>> by = new java.util.HashMap<>();
        for (Map<String, Object> r : planned) by.put((String) r.get("salesOrder"), r);
        assertEquals(5_000L, Data.lng(by.get(so1.number()), "proposalMilli"), "exact quantity: no lot-size rounding for a pegged line");
        assertEquals(3_000L, Data.lng(by.get(so2.number()), "proposalMilli"));
        Doc pl = f.e.engine.get("pp", PpDocTypes.PLANORDER, (String) by.get(so1.number()).get("plannedOrder"), f.e.user);
        assertEquals("MTO", Data.str(pl.data(), "mode"));
        assertEquals(so1.number(), Data.str(pl.data(), "salesOrder"));
        Doc prd = f.e.mrp.convert(pl.number(), f.e.user);
        assertEquals(so1.number(), Data.str(prd.data(), "salesOrder"));
        assertEquals("MTO", Data.str(prd.data(), "mode"));
        Doc run2 = f.e.mrp.run("1010", "1000", "0001", f.e.user);
        List<Map<String, Object>> again = (List<Map<String, Object>>) run2.data().get("planned");
        assertEquals(1, again.size(), "the order already made for sales order 1 covers it; only sales order 2 is planned again");
        assertEquals(so2.number(), again.get(0).get("salesOrder"));
    }

    @Test void modeRulesForMtoEtoAndCto() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        assertThrows(PlatformException.Invalid.class, () -> order(f, 5, "mode", "MTO"), "a made-to-order order names its sales order");
        Doc mto = order(f, 5, "mode", "MTO", "salesOrder", "SO-1");
        assertEquals("MTO", Data.str(mto.data(), "mode"));
        assertEquals("MTS", Data.str(order(f, 5).data(), "mode"), "no mode means make to stock");
        // engineer to order: no released BOM needed, components entered by engineering, engineering released before the order is
        String custom = f.e.material("Custom skid", "EA");
        Doc eto = f.e.create("pp", PpDocTypes.PRODORDER, ErpEnv.m("material", custom, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 1L, "docDate", "2026-11-20", "currency", "INR", "mode", "ETO", "salesOrder", "SO-9"), List.of(ErpEnv.m("component", f.a, "qty", 5L)));
        assertThrows(PlatformException.Invalid.class, () -> f.act(eto, "release"), "engineering is not released yet");
        f.act(eto, "eng_release");
        assertEquals("RELEASED", f.act(eto, "release").status());
        Doc bare = f.e.create("pp", PpDocTypes.PRODORDER, ErpEnv.m("material", custom, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 1L, "docDate", "2026-11-20", "currency", "INR", "mode", "ETO", "salesOrder", "SO-9"), null);
        f.act(bare, "eng_release");
        assertThrows(PlatformException.Invalid.class, () -> f.act(bare, "release"), "engineered, but there is nothing to make it from");
        // configure to order: the released BOM is the base, an entered line replaces one of its components and adds an option
        String seal2 = f.e.material("Premium seal", "EA"), extra = f.e.material("Gauge", "EA");
        Doc cto = f.e.create("pp", PpDocTypes.PRODORDER, ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 10L, "docDate", "2026-11-20", "currency", "INR", "mode", "CTO", "salesOrder", "SO-3"),
                List.of(ErpEnv.m("component", seal2, "qty", 10L, "replaces", f.b), ErpEnv.m("component", extra, "qty", 10L)));
        List<String> comps = Data.lines(cto.data()).stream().map(l -> Data.str(l, "component")).toList();
        assertEquals(List.of(f.a, seal2, extra), comps, "housing from the BOM, premium seal instead of the standard seal, and the option");
        assertEquals(Boolean.TRUE, Data.lines(cto.data()).get(1).get("option"));
    }

    @Test void reworkLoopCreatesAScheduledReworkOrderBlocksCompletionAndRestrictsReceipt() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        Doc o = order(f, 10);
        f.act(o, "release");
        f.act(o, "confirm", "operation", 10L, "minutes", 20L, "qty", 10L);
        assertThrows(PlatformException.Invalid.class, () -> f.e.rework.report(o.number(), new Defect(10, 11_000, "Too many", "REWORK", null), f.e.user));
        assertThrows(PlatformException.Invalid.class, () -> f.e.rework.report(o.number(), new Defect(99, 1_000, "No such operation", "REWORK", null), f.e.user));
        Map<String, Object> res = f.e.rework.report(o.number(), new Defect(10, 3_000, "Leak at the seal", "REWORK", "NCR-1"), f.e.user);
        String rw = (String) res.get("reworkOrder");
        assertEquals(Boolean.TRUE, res.get("scheduled"));
        Doc rework = f.e.engine.get("pp", PpDocTypes.PRODORDER, rw, f.e.user);
        assertEquals("RELEASED", rework.status());
        assertEquals("REWORK", Data.str(rework.data(), "orderType"));
        assertEquals(o.number(), Data.str(rework.data(), "parentOrder"));
        assertTrue(Data.str(rework.data(), "scheduledFinish") != null, "the rework order is re-planned against the capacity left");
        assertEquals(3_000L, Data.lng(rework.data(), "qtyMilli"));
        Doc parent = f.get(o);
        assertEquals(3_000L, Data.lng(parent.data(), "reworkMilli"));
        assertEquals(1, ((List<?>) parent.data().get("defects")).size());
        assertThrows(PlatformException.Invalid.class, () -> f.e.rework.report(o.number(), new Defect(10, 8_000, "More", "SCRAP", null), f.e.user), "only 7 are still good");
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "receive", "qty", 8L), "3 of the 10 went to rework");
        f.act(o, "receive", "qty", 7L);
        assertThrows(PlatformException.Conflict.class, () -> f.act(o, "complete"), "rework is still open");
        assertThrows(PlatformException.Conflict.class, () -> f.e.engine.transition("pp", PpDocTypes.PRODORDER, rw, "cancel", Map.of(), f.e.user));
        assertEquals(1, f.e.rework.openRework().size());
        f.e.engine.transition("pp", PpDocTypes.PRODORDER, rw, "confirm", Map.of("operation", 10L, "minutes", 6L), f.e.user);
        f.e.engine.transition("pp", PpDocTypes.PRODORDER, rw, "receive", Map.of("qty", 3L), f.e.user);
        f.e.engine.transition("pp", PpDocTypes.PRODORDER, rw, "complete", Map.of(), f.e.user);
        assertEquals(0, f.e.rework.openRework().size());
        assertEquals("TECO", f.act(o, "complete").status(), "all ten are now in stock: 7 first time and 3 after rework");
    }

    @Test void scrapShrinksTheGoodQuantityAndOpensAReplacementThatMrpCountsAsSupply() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        Doc o = order(f, 10);
        f.act(o, "release");
        Map<String, Object> res = f.e.rework.report(o.number(), new Defect(10, 2_000, "Cracked", "SCRAP", null), f.e.user);
        String repl = (String) res.get("replacementPlannedOrder");
        Doc pl = f.e.engine.get("pp", PpDocTypes.PLANORDER, repl, f.e.user);
        assertEquals("OPEN", pl.status());
        assertEquals(2_000L, com.alphaxine.alphavyne.platform.common.records.Qty.milli(pl.data().get("qty")));
        assertEquals(2_000L, Data.lng(f.get(o).data(), "scrapMilli"));
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "receive", "qty", 9L), "8 good pieces at most");
        f.e.refs.create("pp", PpDocTypes.MRP_PARAM, new ReferenceService.Change(f.fg, true, Map.of("name", "Pump", "safetyStock", 10L)), f.e.user);
        Doc run = f.e.mrp.run("1010", "1000", "0001", f.e.user);
        assertEquals(0, ((List<?>) run.data().get("planned")).size(), "8 still to come from the order plus the 2 replacement cover the safety stock of 10; nothing is planned twice");
        assertEquals("OPEN", f.e.engine.get("pp", PpDocTypes.PLANORDER, repl, f.e.user).status(), "an MRP run leaves a replacement that no run owns alone");
        f.e.p.config().values.put("pp.rework.auto_replan", false);
        Doc p = order(f, 10);
        f.act(p, "release");
        Map<String, Object> noPlan = f.e.rework.report(p.number(), new Defect(10, 1_000, "Cracked", "SCRAP", null), f.e.user);
        assertTrue(noPlan.get("replacementPlannedOrder") == null, "automatic re-planning is configurable");
    }

    @Test void workInstructionStepsGateOperationConfirmation() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        Doc wi = f.e.create("pp", PpDocTypes.WORKINSTR, ErpEnv.m("material", f.fg, "plant", "1010", "title", "Assemble the pump"),
                List.of(ErpEnv.m("operation", 10L, "step", 1L, "text", "Fit the seal", "type", "CHECK", "required", true),
                        ErpEnv.m("operation", 10L, "step", 2L, "text", "Torque the housing (Nm)", "type", "MEASURE", "required", true, "min", 9, "max", 11),
                        ErpEnv.m("operation", 10L, "step", 3L, "text", "Wipe down", "type", "ACTION")));
        f.e.act("pp", PpDocTypes.WORKINSTR, wi.number(), "release", f.e.user);
        Doc o = order(f, 10);
        f.act(o, "release");
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "confirm", "operation", 10L, "minutes", 5L), "required steps are not recorded");
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "record_step", "operation", 10L, "step", 9L, "done", true), "no such step");
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "record_step", "operation", 10L, "step", 2L), "a measurement needs a value");
        f.act(o, "record_step", "operation", 10L, "step", 2L, "value", "12");
        f.act(o, "record_step", "operation", 10L, "step", 1L, "done", true);
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "confirm", "operation", 10L, "minutes", 5L), "the measurement is outside 9 to 11");
        Doc ok = f.act(o, "record_step", "operation", 10L, "step", 2L, "value", "10,5");
        assertEquals(2, ((List<?>) ok.data().get("stepLog")).size(), "a repeated step replaces its earlier entry");
        assertEquals("IN_PROGRESS", f.act(o, "confirm", "operation", 10L, "minutes", 5L).status());
        f.e.p.config().values.put("pp.confirm.require_steps", false);
        Doc o2 = order(f, 10);
        f.act(o2, "release");
        assertEquals("IN_PROGRESS", f.act(o2, "confirm", "operation", 10L, "minutes", 5L).status(), "enforcement is configurable");
    }

    @Test void alertsAreIdempotentAndCloseWhenTheConditionClears() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        Doc late = order(f, 10, "dueDate", "2020-01-01");
        f.act(late, "release");
        Map<String, Object> first = f.e.alerts.scan("1010", "sup");
        assertEquals(1, first.get("opened"));
        assertEquals("CRITICAL", alertList(f, "OPEN").get(0).get("severity"));
        assertEquals(0, f.e.alerts.scan("1010", "sup").get("opened"), "a second scan opens nothing new");
        // a shortage: 100 pumps need 200 housings, 100 in stock
        Doc big = order(f, 100);
        f.act(big, "release");
        assertTrue(alertList(f, "OPEN").size() == 1);
        f.e.alerts.scan("1010", "sup");
        assertTrue(alertList(f, "OPEN").stream().anyMatch(a -> "SHORTAGE".equals(a.get("rule")) && Data.str(a, "subject").equals(big.number())), "component shortage on the released order");
        // overload at a lowered threshold: 100 pumps are 3.8 hours of a 8 hours day
        f.e.p.config().values.put("pp.alert.overload_bp", 3000L);
        f.e.scheduling.scheduleOrder(big.number(), null, "sup");
        f.e.alerts.scan("1010", "sup");
        assertTrue(alertList(f, "OPEN").stream().anyMatch(a -> "OVERLOAD".equals(a.get("rule")) && "WC1".equals(a.get("subject"))));
        f.e.p.config().values.put("pp.alert.overload_bp", 10000L);
        f.act(big, "cancel");
        Map<String, Object> after = f.e.alerts.scan("1010", "sup");
        assertTrue(((Number) after.get("closed")).intValue() >= 2, "shortage and overload cleared when the order was cancelled");
        assertEquals(1, alertList(f, "OPEN").size(), "only the late order is left");
        Doc a = f.e.engine.list("pp", PpDocTypes.ALERT, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PpDocTypes.ALERT).status("OPEN").limit(10), f.e.user).get(0);
        assertEquals("ACKNOWLEDGED", f.e.act("pp", PpDocTypes.ALERT, a.number(), "acknowledge", f.e.user).status());
    }

    @Test void oeeCombinesAvailabilityPerformanceAndQualityAndFlagsTheBottleneck() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        LocalDate today = LocalDate.now(f.e.p.clock());
        Doc o = order(f, 10);
        f.act(o, "release");
        f.e.scheduling.scheduleOrder(o.number(), null, "sup");
        f.act(o, "confirm", "operation", 10L, "minutes", 40L, "qty", 10L);
        f.e.rework.report(o.number(), new Defect(10, 2_000, "Cracked", "SCRAP", null), f.e.user);
        f.e.create("pp", PpDocTypes.DOWNTIME, ErpEnv.m("plant", "1010", "workCentre", "WC1", "date", today.toString(), "minutes", 60L, "reason", "BREAKDOWN"), null);
        f.e.create("pp", PpDocTypes.DOWNTIME, ErpEnv.m("plant", "1010", "workCentre", "WC1", "date", today.toString(), "minutes", 30L, "reason", "CHANGEOVER", "planned", true), null);
        Map<String, Object> d = f.e.oee.dashboard("1010", today, today);
        Map<String, Object> wc = ((List<Map<String, Object>>) d.get("workCentres")).get(0);
        assertEquals("WC1", wc.get("workCentre"));
        assertEquals(480_000L, Data.lng(wc, "capacityMilli"));
        assertEquals(30_000L, Data.lng(wc, "plannedDowntimeMilli"));
        assertEquals(60_000L, Data.lng(wc, "unplannedDowntimeMilli"));
        assertEquals(8667L, Data.lng(wc, "availabilityBp"), "(480-30-60)/(480-30)");
        assertEquals(5000L, Data.lng(wc, "performanceBp"), "10 pieces at 2 minutes standard = 20 earned of 40 confirmed");
        assertEquals(8000L, Data.lng(wc, "qualityBp"), "2 of the 10 pieces were scrapped");
        assertTrue(Math.abs(Data.lng(wc, "oeeBp") - 3467) <= 1, "0.8667 x 0.5 x 0.8");
        assertEquals(Boolean.TRUE, wc.get("bottleneck"), "the only loaded work centre");
        assertEquals(Boolean.TRUE, wc.get("qualityMeasured"));
        List<Map<String, Object>> par = (List<Map<String, Object>>) d.get("downtimePareto");
        assertEquals(1, par.size(), "planned downtime is not a loss");
        assertEquals("BREAKDOWN", par.get(0).get("reason"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.oee.dashboard("1010", today, today.minusDays(1)));
        assertFalse(((List<?>) f.e.oee.dashboard("1010", today.plusDays(60), today.plusDays(61)).get("workCentres")).isEmpty());
    }

    @Test void confirmationRecordsYieldAndScrapFeedsOeeQualityAndTheYieldReportRollsUpThroughput() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        Doc o = order(f, 10);
        f.act(o, "release");
        assertThrows(PlatformException.Invalid.class, () -> f.act(o, "confirm", "operation", 10L, "minutes", 30L, "qty", 4L, "scrap", 5L), "scrap cannot exceed the quantity produced");
        f.act(o, "confirm", "operation", 10L, "minutes", 30L, "qty", 4L, "scrap", 1L, "scrapReason", "Burr (test)");
        f.act(o, "confirm", "operation", 10L, "minutes", 20L, "qty", 6L);
        Map<String, Object> y = com.alphaxine.alphavyne.pp.internal.service.ProductionService.yield(f.get(o));
        Map<?, ?> row = (Map<?, ?>) ((List<?>) y.get("rows")).get(0);
        assertEquals(10_000L, ((Number) row.get("producedMilli")).longValue());
        assertEquals(1_000L, ((Number) row.get("scrapMilli")).longValue());
        assertEquals(9_000L, ((Number) row.get("yieldBp")).longValue(), "9 good of 10");
        assertEquals(9_000L, ((Number) y.get("throughputYieldBp")).longValue());
        Map<String, Object> oee = f.e.oee.dashboard("1010", java.time.LocalDate.parse("2026-11-01"), java.time.LocalDate.parse("2026-11-30"));
        Map<?, ?> wc = ((List<Map<?, ?>>) oee.get("workCentres")).stream().filter(r -> "WC1".equals(r.get("workCentre"))).findFirst().orElseThrow();
        assertEquals(9_000L, ((Number) wc.get("qualityBp")).longValue(), "the scrap from confirmations lowers the OEE quality factor");
    }
}
