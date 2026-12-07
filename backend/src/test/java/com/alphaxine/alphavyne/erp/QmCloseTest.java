package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave 4 acceptance pass for QM: quality standards as master data and in-process plans (QM-001), in-process lots from production operations (QM-002), CAPA reminders and supplier notice (QM-003). */
class QmCloseTest {
    static Doc plan(PpScenarioTest.Fix f, String origin, String step, Object... kv) {
        Map<String, Object> h = ErpEnv.m("material", f.fg, "plant", "1010", "origin", origin, "sampleType", "ALL");
        if (step != null) h.put("processStep", step);
        for (int i = 0; i + 1 < kv.length; i += 2) h.put((String) kv[i], kv[i + 1]);
        return f.e.create("qm", QmDocTypes.PLAN, h, List.of(ErpEnv.m("characteristic", "Torque (Nm)", "type", "QUANTITATIVE", "lower", 9L, "upper", 11L, "unit", "Nm")));
    }

    @Test void plansAreMappedToConfiguredQualityStandardsAndInProcessPlansNameTheirStep() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        assertThrows(PlatformException.Invalid.class, () -> plan(f, "GOODS_RECEIPT", null, "standardRef", "NOT-CONFIGURED"), "a standard that is not configured");
        f.e.refs.create("qm", QmDocTypes.STANDARD, new ReferenceService.Change("STD-DEMO-1", true, Map.of("name", "Torque specification (demo standard)", "issuer", "Demo body", "version", "2026", "clause", "4.2")), f.e.user);
        Doc withStd = plan(f, "GOODS_RECEIPT", null, "standardRef", "STD-DEMO-1");
        assertEquals("STD-DEMO-1", Data.str(withStd.data(), "standardRef"));
        assertThrows(PlatformException.Invalid.class, () -> plan(f, "IN_PROCESS", null), "an in-process plan names the process step");
        Doc a = plan(f, "IN_PROCESS", "10");
        Doc b = plan(f, "IN_PROCESS", "20");
        f.e.act("qm", QmDocTypes.PLAN, a.number(), "activate", f.e.user);
        f.e.act("qm", QmDocTypes.PLAN, b.number(), "activate", f.e.user);
        assertEquals("ACTIVE", f.e.engine.get("qm", QmDocTypes.PLAN, a.number(), f.e.user).status(), "activating the plan of step 20 leaves the plan of step 10 active");
        Doc a2 = plan(f, "IN_PROCESS", "10");
        f.e.act("qm", QmDocTypes.PLAN, a2.number(), "activate", f.e.user);
        assertEquals("INACTIVE", f.e.engine.get("qm", QmDocTypes.PLAN, a.number(), f.e.user).status(), "a new plan of the same step replaces the old one");
    }

    @Test void aProductionOperationWithAnInProcessPlanOpensOneLotAtItsFirstConfirmation() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        Doc pl = plan(f, "IN_PROCESS", "10");
        f.e.act("qm", QmDocTypes.PLAN, pl.number(), "activate", f.e.user);
        Doc o = f.e.create("pp", PpDocTypes.PRODORDER, ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 10L, "docDate", "2026-11-20", "currency", "INR"), null);
        f.act(o, "release");
        f.act(o, "confirm", "operation", 10L, "minutes", 20L, "qty", 6L);
        Map<String, Object> op = (Map<String, Object>) ((List<?>) f.get(o).data().get("operations")).get(0);
        String lot = (String) op.get("inspectionLot");
        assertNotNull(lot, "the in-process lot is recorded on the operation");
        Doc l = f.e.engine.get("qm", QmDocTypes.LOT, lot, f.e.user);
        assertEquals("IN_PROCESS", Data.str(l.data(), "origin"));
        assertEquals(o.number() + "/10", Data.str(l.data(), "reference"));
        assertEquals(6_000L, Data.lng(l.data(), "qtyMilli"), "the confirmed quantity");
        f.act(o, "confirm", "operation", 10L, "minutes", 5L, "qty", 4L);
        long lots = f.e.engine.list("qm", QmDocTypes.LOT, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(QmDocTypes.LOT).limit(100), f.e.user).stream().filter(x -> "IN_PROCESS".equals(Data.str(x.data(), "origin"))).count();
        assertEquals(1, lots, "one lot per operation, not one per confirmation");
        // the usual workflow continues: record, decide
        f.e.engine.transition("qm", QmDocTypes.LOT, lot, "record", Map.of("line", 1L, "value", "10.2"), f.e.user);
        assertEquals("ACCEPTED", f.e.act("qm", QmDocTypes.LOT, lot, "accept", f.e.user).status());
        // without a plan for the operation nothing is opened
        Doc o2 = f.e.create("pp", PpDocTypes.PRODORDER, ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 10L, "docDate", "2026-11-20", "currency", "INR"), null);
        f.act(o2, "release");
        f.e.act("qm", QmDocTypes.PLAN, pl.number(), "deactivate", f.e.user);
        f.act(o2, "confirm", "operation", 10L, "minutes", 20L, "qty", 6L);
        assertNull(((Map<String, Object>) ((List<?>) f.get(o2).data().get("operations")).get(0)).get("inspectionLot"));
    }

    @Test void capaRemindersAreSentOncePerActionAndKindAndASupplierNoticeIsRecordedAndQueued() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        String supplier = f.e.partner("VENDOR");
        Doc n = f.e.create("qm", QmDocTypes.NCR, ErpEnv.m("title", "Cracked housings (test)", "severity", "MAJOR", "description", "Cracks found at goods receipt", "supplier", supplier), List.of());
        assertThrows(PlatformException.Invalid.class, () -> f.e.capa.notifySupplier(n.number(), " ", "qa"), "write the notice");
        Doc after = f.e.capa.notifySupplier(n.number(), "Please send your 8D report for the cracked housings.", "qa");
        assertEquals(1, ((List<?>) after.data().get("supplierNotices")).size());
        assertEquals("QUEUED", ((Map<?, ?>) ((List<?>) after.data().get("supplierNotices")).get(0)).get("delivery"));
        Doc noSupplier = f.e.create("qm", QmDocTypes.NCR, ErpEnv.m("title", "Internal scrap (test)", "severity", "MINOR", "description", "x"), List.of());
        assertThrows(PlatformException.Invalid.class, () -> f.e.capa.notifySupplier(noSupplier.number(), "x", "qa"), "no supplier on the report");
        f.e.engine.transition("qm", QmDocTypes.NCR, n.number(), "analyse", Map.of("rootCause", "Tool wear at the supplier"), f.e.user);
        LocalDate today = LocalDate.now(f.e.p.clock());
        f.e.engine.transition("qm", QmDocTypes.NCR, n.number(), "plan_action", Map.of("action", "Replace the die", "owner", "supplier QA", "dueDate", today.plusDays(2).toString()), f.e.user);
        List<Map<String, Object>> due = f.e.capa.due(null);
        assertEquals(1, due.size());
        assertEquals("DUE", due.get(0).get("state"));
        assertEquals(1, f.e.capa.remind(null, "system").get("sent"));
        assertEquals(0, f.e.capa.remind(null, "system").get("sent"), "reminded once");
        assertEquals(1, f.e.capa.remind(today.plusDays(5), "system").get("sent"), "overdue is a second reminder");
        assertEquals("OVERDUE", f.e.capa.due(today.plusDays(5)).get(0).get("state"));
        assertTrue(f.e.capa.due(today.minusDays(30)).isEmpty(), "far from its due date nothing is listed");
        assertTrue(f.e.outboxService.list("PENDING", 100).stream().anyMatch(x -> String.valueOf(x.data()).contains("qm.ncr.supplier_notice")), "the supplier notice waits in the outbox for a delivery adapter");
        assertThrows(PlatformException.Conflict.class, () -> {
            f.e.engine.transition("qm", QmDocTypes.NCR, n.number(), "close", Map.of("effectiveness", "Verified on the next three lots"), f.e.user);
            f.e.capa.notifySupplier(n.number(), "late", "qa");
        }, "a closed report takes no notice");
    }
}
