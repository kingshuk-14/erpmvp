package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.pp.internal.service.ReworkService.Defect;
import com.alphaxine.alphavyne.pp.internal.service.SalesOrderCheck;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave 4 acceptance pass for PP: sales-order validation against Sales, automatic NCR in Quality, alert routing/escalation, OEE standard-rate fallback. */
class PpCloseTest {
    private static Doc order(PpScenarioTest.Fix f, long qty) {
        return f.e.create("pp", PpDocTypes.PRODORDER, ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", qty, "docDate", "2026-11-20", "currency", "INR"), null);
    }

    @Test void madeToOrderIsCheckedAgainstAnOpenSalesOrderLineOfTheProduct() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        String customer = f.e.partner("CUSTOMER");
        Doc so = f.e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR", "requestedDate", "2026-12-15"),
                List.of(ErpEnv.m("material", f.fg, "qty", 5L, "uom", "EA", "unitPrice", 10_000L)));
        f.e.act("sd", SdDocTypes.ORDER, so.number(), "confirm", f.e.user);
        SalesOrderCheck check = new SalesOrderCheck(f.e.sdFlows, f.e.p.config());
        Map<String, Object> ok = ErpEnv.m("mode", "MTO", "salesOrder", so.number(), "plant", "1010", "material", f.fg);
        check.validate(ok, f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> check.validate(ErpEnv.m("mode", "MTO", "salesOrder", "SO-NOPE", "plant", "1010", "material", f.fg), f.e.user), "no such sales order");
        assertThrows(PlatformException.Invalid.class, () -> check.validate(ErpEnv.m("mode", "ETO", "salesOrder", so.number(), "plant", "1010", "material", f.a), f.e.user), "the order has no line for this product");
        assertThrows(PlatformException.Invalid.class, () -> check.validate(ErpEnv.m("mode", "CTO", "salesOrder", so.number(), "plant", "9999", "material", f.fg), f.e.user), "wrong plant");
        check.validate(ErpEnv.m("mode", "MTS", "plant", "1010", "material", f.fg), f.e.user);
        check.validate(ErpEnv.m("mode", "MTO", "orderType", "REWORK", "salesOrder", "SO-NOPE", "plant", "1010", "material", f.fg), f.e.user);
        f.e.p.config().values.put("pp.mode.validate_sales_order", false);
        check.validate(ErpEnv.m("mode", "MTO", "salesOrder", "SO-NOPE", "plant", "1010", "material", f.fg), f.e.user);
    }

    @Test void aDefectOpensANonConformanceReportInQualityByItsPublicApi() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        Doc o = order(f, 10);
        f.act(o, "release");
        f.act(o, "confirm", "operation", 10L, "minutes", 20L, "qty", 10L);
        Map<String, Object> res = f.e.rework.report(o.number(), new Defect(10, 3_000, "Leak at the seal", "REWORK", null), f.e.user);
        String ncr = (String) res.get("ncr");
        assertNotNull(ncr);
        Doc n = f.e.engine.get("qm", QmDocTypes.NCR, ncr, f.e.user);
        assertEquals("OPEN", n.status());
        assertEquals(f.fg, Data.str(n.data(), "material"));
        assertEquals(o.number(), Data.str(n.data(), "sourceRef"));
        assertEquals("MINOR", Data.str(n.data(), "severity"), "rework is minor, scrap is major");
        List<?> defects = (List<?>) f.get(o).data().get("defects");
        assertEquals(Boolean.TRUE, ((Map<?, ?>) defects.get(0)).get("ncrAuto"));
        Map<String, Object> scrap = f.e.rework.report(o.number(), new Defect(10, 1_000, "Cracked", "SCRAP", null), f.e.user);
        assertEquals("MAJOR", Data.str(f.e.engine.get("qm", QmDocTypes.NCR, (String) scrap.get("ncr"), f.e.user).data(), "severity"));
        Map<String, Object> typed = f.e.rework.report(o.number(), new Defect(10, 1_000, "Scratch", "SCRAP", "NC-HAND"), f.e.user);
        assertEquals("NC-HAND", typed.get("ncr"), "a typed reference is kept and no second report is opened");
        f.e.p.config().values.put("pp.rework.auto_ncr", false);
        assertNull(f.e.rework.report(o.number(), new Defect(10, 1_000, "More", "SCRAP", null), f.e.user).get("ncr"), "switched off in configuration");
        // the NCR continues in QM: root cause, action, close
        f.e.engine.transition("qm", QmDocTypes.NCR, ncr, "analyse", Map.of("rootCause", "Worn seat"), f.e.user);
    }

    @Test void alertsAreRoutedByRuleDeliveredThroughChannelsAndEscalatedWhenNotAcknowledged() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        f.e.create("pp", PpDocTypes.PRODORDER, ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 1L, "docDate", "2026-11-20", "currency", "INR", "dueDate", "2020-01-01"), null);
        Doc l2 = f.e.engine.list("pp", PpDocTypes.PRODORDER, RecordStore.Query.of(PpDocTypes.PRODORDER).limit(10), f.e.user).stream().filter(x -> "2020-01-01".equals(Data.str(x.data(), "dueDate"))).findFirst().orElseThrow();
        f.act(l2, "release");
        f.e.alerts.scan("1010", "sup");
        Doc a = f.e.engine.list("pp", PpDocTypes.ALERT, RecordStore.Query.of(PpDocTypes.ALERT).status("OPEN").limit(10), f.e.user).get(0);
        assertNotNull(Data.str(a.data(), "raisedAt"));
        assertTrue(f.e.outboxService.dispatch(100).delivered() >= 1, "the raised event is delivered to the notifier");
        Doc told = f.e.engine.get("pp", PpDocTypes.ALERT, a.number(), f.e.user);
        List<Map<String, Object>> log = Data.lines(Map.of("lines", told.data().get("notified")));
        assertEquals(List.of("pp_planner", "pp_supervisor"), log.stream().map(x -> (String) x.get("to")).toList(), "LATE is routed to planner and supervisor");
        assertEquals("SENT", log.get(0).get("status"));
        f.e.alertNotifier.handle("pp.alert.raised", null, Data.mapOf("alert", a.number(), "recipients", List.of("pp_planner", "pp_supervisor")));
        assertEquals(2, ((List<?>) f.e.engine.get("pp", PpDocTypes.ALERT, a.number(), f.e.user).data().get("notified")).size(), "idempotent per recipient and event");
        // not acknowledged for longer than the limit: escalated once
        f.e.p.records().of("pp").update(told.put("raisedAt", java.time.Instant.now(f.e.p.clock()).minusSeconds(5 * 3600).toString()));
        Map<String, Object> scan = f.e.alerts.scan("1010", "sup");
        assertEquals(1, scan.get("escalated"));
        assertEquals(0, f.e.alerts.scan("1010", "sup").get("escalated"), "escalated once");
        f.e.outboxService.dispatch(100);
        List<Map<String, Object>> log2 = Data.lines(Map.of("lines", f.e.engine.get("pp", PpDocTypes.ALERT, a.number(), f.e.user).data().get("notified")));
        assertTrue(log2.stream().anyMatch(x -> "ESCALATED".equals(x.get("event")) && "pp_manager".equals(x.get("to"))));
        // a channel without an adapter is recorded as such, not silently dropped
        f.e.p.config().values.put("pp.alert.channels", "LOG,EMAIL");
        f.e.alertNotifier.handle("pp.alert.escalated", null, Data.mapOf("alert", a.number(), "recipients", List.of("pp_director")));
        List<Map<String, Object>> log3 = Data.lines(Map.of("lines", f.e.engine.get("pp", PpDocTypes.ALERT, a.number(), f.e.user).data().get("notified")));
        assertTrue(log3.stream().anyMatch(x -> "EMAIL".equals(x.get("channel")) && "NO_ADAPTER".equals(x.get("status"))));
    }

    @Test void oeeEstimatesQualityAtTheStandardRateWhenConfirmationsCarryNoQuantity() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        LocalDate today = LocalDate.now(f.e.p.clock());
        Doc o = order(f, 20);
        f.act(o, "release");
        f.e.scheduling.scheduleOrder(o.number(), null, "sup");
        f.act(o, "confirm", "operation", 10L, "minutes", 40L);
        f.e.rework.report(o.number(), new Defect(10, 2_000, "Cracked", "SCRAP", null), f.e.user);
        Map<String, Object> wc = ((List<Map<String, Object>>) f.e.oee.dashboard("1010", today, today).get("workCentres")).get(0);
        assertEquals("STANDARD_RATE_ASSUMED", wc.get("performanceBasis"));
        assertEquals("ESTIMATED_AT_STANDARD_RATE", wc.get("qualityBasis"));
        assertEquals(Boolean.FALSE, wc.get("performanceMeasured"));
        assertEquals(10_000L, Data.lng(wc, "performanceBp"), "no quantity: on standard by assumption, and said so");
        assertEquals(20_000L, Data.lng(wc, "estimatedProducedMilli"), "40 minutes at 2 minutes per piece");
        assertEquals(9000L, Data.lng(wc, "qualityBp"), "2 scrapped of 20 estimated");
    }
}
