package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import com.alphaxine.alphavyne.qm.internal.config.QmConfig;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Gap wave 4 quality (QM #1-3, 5, 19, 20, 23-25, 31, 32, 40, 45, 46, 62) over the real services with in-memory stores; every behaviour is off until its key is on. */
class QmW4Test {
    static final class Fix {
        final PpQmW4Env e = PpQmW4Env.inMemory();
        final String part = e.material("Report", "EA"), part2 = e.material("Report B", "EA");

        void on(String... keys) { for (String k : keys) e.p.config().values.put(k, true); }

        Doc ref(String kind, String code, Map<String, Object> f) { return e.refs.create("qm", kind, new ReferenceService.Change(code, true, f), e.user); }

        Doc plan(String material, Map<String, Object> extra, List<Map<String, Object>> lines) {
            Map<String, Object> h = ErpEnv.m("material", material, "plant", "1010", "origin", "GOODS_RECEIPT", "sampleType", "ALL");
            h.putAll(extra);
            Doc p = e.create("qm", QmDocTypes.PLAN, h, lines);
            return e.act("qm", QmDocTypes.PLAN, p.number(), "activate", e.user);
        }

        static Map<String, Object> line(String name, String type, Object lo, Object up) {
            Map<String, Object> l = ErpEnv.m("characteristic", name, "type", type);
            if (lo != null) l.put("lower", lo);
            if (up != null) l.put("upper", up);
            return l;
        }

        Doc lot(String material, long qty) {
            String n = e.quality.createLot(material, "1010", "GOODS_RECEIPT", "GR-X", qty * 1000, "tester").orElseThrow();
            return e.engine.get("qm", QmDocTypes.LOT, n, e.user);
        }

        Doc rec(Doc lot, long line, Object value, String verdict) {
            Map<String, Object> p = ErpEnv.m("line", line);
            if (value != null) p.put("value", value);
            if (verdict != null) p.put("verdict", verdict);
            return e.engine.transition("qm", QmDocTypes.LOT, lot.number(), "record", p, e.user);
        }

        Doc get(String n) { return e.engine.get("qm", QmDocTypes.LOT, n, e.user); }
    }

    @Test void everythingIsOffByDefaultAndRefusedFailClosed() {
        Fix f = new Fix();
        f.ref(QmDocTypes.MASTERCHAR, "MC1", ErpEnv.m("name", "Page count", "type", "QUANTITATIVE", "lower", 1L, "upper", 10L));
        assertThrows(PlatformException.Invalid.class, () -> f.plan(f.part, ErpEnv.m(), List.of(ErpEnv.m("characteristic", "x", "type", "QUANTITATIVE", "lower", 1L, "master", "MC1"))), "master characteristic while off");
        assertThrows(PlatformException.Invalid.class, () -> f.plan(f.part, ErpEnv.m(), List.of(ErpEnv.m("characteristic", "x", "type", "QUALITATIVE", "operation", 10L))), "operation while off");
        Doc plan = f.plan(f.part, ErpEnv.m(), List.of(Fix.line("Layout", "QUALITATIVE", null, null)));
        Doc lot = f.lot(f.part, 5);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("qm", QmDocTypes.DEFECT, ErpEnv.m("lot", lot.number(), "defectCode", "D1"), List.of()), "defects off");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("qm", QmDocTypes.LOT, ErpEnv.m("material", f.part, "plant", "1010", "origin", "GOODS_RECEIPT", "reference", "R", "qty", 3L, "plan", plan.number(), "batch", "B1"), List.of(Fix.line("Layout", "QUALITATIVE", null, null))), "batch off");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("qm", QmDocTypes.NCR, ErpEnv.m("title", "t", "severity", "MINOR", "description", "d", "notifType", "INTERNAL"), List.of()), "types off");
        Doc l2 = f.rec(lot, 1, null, "PASS");
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("qm", QmDocTypes.LOT, l2.number(), "accept", ErpEnv.m("code", "UD1"), f.e.approver), "decision code off");
        assertThrows(PlatformException.Invalid.class, () -> f.e.quality.autoDecide(l2.number(), "x"), "auto decision off");
        // identical result: the plain flow still works and stores no wave 4 data
        Doc acc = f.e.engine.transition("qm", QmDocTypes.LOT, l2.number(), "accept", Map.of(), f.e.approver);
        assertEquals("ACCEPTED", acc.status());
        assertFalse(acc.data().containsKey("qualityScoreBp") || acc.data().containsKey("decisionCode") || acc.data().containsKey("defectCounts"));
    }

    @Test void masterCharacteristicMethodAndOperationsFlowIntoPlanAndLot() {
        Fix f = new Fix();
        f.on(QmConfig.Keys.MASTCHAR);
        assertThrows(PlatformException.Invalid.class, () -> f.ref(QmDocTypes.MASTERCHAR, "BAD", ErpEnv.m("name", "x", "type", "QUANTITATIVE")), "needs a limit");
        f.ref(QmDocTypes.METHOD, "VISUAL", ErpEnv.m("name", "Visual check", "instruction", "Compare against the reference sheet"));
        f.ref(QmDocTypes.MASTERCHAR, "MC1", ErpEnv.m("name", "Page count", "type", "QUANTITATIVE", "lower", 1L, "upper", 10L, "unit", "pc", "method", "VISUAL", "revision", 1L));
        Doc plan = f.plan(f.part, ErpEnv.m(), List.of(ErpEnv.m("characteristic", "placeholder", "type", "QUALITATIVE", "master", "MC1", "operation", 10L, "workCentre", "QA-DESK")));
        Map<String, Object> l = Data.lines(plan.data()).get(0);
        assertEquals("Page count", Data.str(l, "characteristic"));
        assertEquals("QUANTITATIVE", Data.str(l, "type"));
        assertEquals("Compare against the reference sheet", Data.str(l, "instruction"));
        assertEquals(1L, Data.lng(l, "masterRevision"));
        Doc lot = f.lot(f.part, 5);
        Map<String, Object> ll = Data.lines(lot.data()).get(0);
        assertEquals("VISUAL", Data.str(ll, "method")); assertEquals(10L, Data.lng(ll, "operation"));
        assertEquals("FAIL", Data.str(Data.lines(f.rec(lot, 1, 11L, null).data()).get(0), "verdict"), "limits come from the master");
        assertFalse((Boolean) f.e.w4.masterWhereUsed("MC1").get(0).get("outdated"));
        f.e.refs.update("qm", QmDocTypes.MASTERCHAR, "MC1", new ReferenceService.Change("MC1", true, ErpEnv.m("name", "Page count", "type", "QUANTITATIVE", "lower", 2L, "upper", 10L, "revision", 2L)), f.e.user);
        assertTrue((Boolean) f.e.w4.masterWhereUsed("MC1").get(0).get("outdated"));
        assertEquals("Page count", f.e.w4.lineFromMaster("MC1").get("characteristic"));
    }

    @Test void productFamilyPlanServesMaterialsWithoutAPlanOfTheirOwn() {
        Fix f = new Fix();
        f.ref(QmDocTypes.FAMILY, "DOCS", ErpEnv.m("name", "Documents"));
        f.ref(QmDocTypes.FAMILY_ITEM, "DOCS-1", ErpEnv.m("family", "DOCS", "material", f.part));
        f.ref(QmDocTypes.FAMILY_ITEM, "DOCS-2", ErpEnv.m("family", "DOCS", "material", f.part2));
        assertThrows(PlatformException.Invalid.class, () -> f.ref(QmDocTypes.FAMILY_ITEM, "DOCS-3", ErpEnv.m("family", "DOCS", "material", f.part)), "one family per material");
        assertThrows(PlatformException.Invalid.class, () -> f.plan(f.part, ErpEnv.m("family", "DOCS"), List.of(Fix.line("Layout", "QUALITATIVE", null, null))), "family off");
        f.on(QmConfig.Keys.PLAN_GROUP);
        Doc plan = f.plan(f.part, ErpEnv.m("family", "DOCS"), List.of(Fix.line("Layout", "QUALITATIVE", null, null)));
        assertTrue(f.e.quality.hasPlan(f.part2, "1010", "GOODS_RECEIPT"), "the family plan serves the other material");
        Doc lot = f.lot(f.part2, 2);
        assertEquals(plan.number(), Data.str(lot.data(), "plan"));
        f.e.p.config().values.put(QmConfig.Keys.PLAN_GROUP, false);
        assertFalse(f.e.quality.hasPlan(f.part2, "1010", "GOODS_RECEIPT"), "off: only the material's own plan counts");
    }

    @Test void defectsCodesScoreFollowUpParetoAndBlockOnCritical() {
        Fix f = new Fix();
        f.on(QmConfig.Keys.DEFECTS, QmConfig.Keys.DEFECT_BLOCK_ACCEPT, QmConfig.Keys.DECISION_CODES, QmConfig.Keys.NCR_ITEMS);
        assertThrows(PlatformException.Invalid.class, () -> f.ref(QmDocTypes.CATALOG, "DEF-X", ErpEnv.m("name", "x", "catalogType", "DEFECT")), "defect code needs a class");
        f.ref(QmDocTypes.CATALOG, "DEF-TYPO", ErpEnv.m("name", "Typo", "catalogType", "DEFECT", "defectClass", "MINOR"));
        f.ref(QmDocTypes.CATALOG, "DEF-DATA", ErpEnv.m("name", "Wrong data", "catalogType", "DEFECT", "defectClass", "CRITICAL"));
        f.ref(QmDocTypes.CATALOG, "LOC-P1", ErpEnv.m("name", "Page 1", "catalogType", "LOCATION"));
        f.ref(QmDocTypes.CATALOG, "UD-OK", ErpEnv.m("name", "Release", "catalogType", "USAGE_DECISION", "outcome", "ACCEPT"));
        f.ref(QmDocTypes.CATALOG, "UD-NO", ErpEnv.m("name", "Return", "catalogType", "USAGE_DECISION", "outcome", "REJECT"));
        f.plan(f.part, ErpEnv.m(), List.of(Fix.line("Layout", "QUALITATIVE", null, null)));
        Doc lot = f.lot(f.part, 5);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("qm", QmDocTypes.DEFECT, ErpEnv.m("lot", lot.number(), "defectCode", "NOPE"), List.of()), "unknown code");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("qm", QmDocTypes.DEFECT, ErpEnv.m("lot", lot.number(), "defectCode", "LOC-P1"), List.of()), "wrong catalog type");
        Doc d1 = f.e.create("qm", QmDocTypes.DEFECT, ErpEnv.m("lot", lot.number(), "defectCode", "DEF-TYPO", "location", "LOC-P1", "qty", 3L), List.of());
        assertEquals("MINOR", Data.str(d1.data(), "defectClass"));
        Doc d2 = f.e.create("qm", QmDocTypes.DEFECT, ErpEnv.m("lot", lot.number(), "defectCode", "DEF-DATA"), List.of());
        assertEquals("CRITICAL", Data.str(d2.data(), "defectClass"));
        Doc l = f.rec(lot, 1, null, "PASS");
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("qm", QmDocTypes.LOT, l.number(), "accept", Map.of(), f.e.approver), "critical defect blocks a plain accept");
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("qm", QmDocTypes.LOT, l.number(), "reject", ErpEnv.m("comment", "bad", "code", "UD-OK"), f.e.approver), "outcome must match");
        f.e.engine.transition("qm", QmDocTypes.DEFECT, d2.number(), "cancel", ErpEnv.m("reason", "entered twice"), f.e.user);
        Doc acc = f.e.engine.transition("qm", QmDocTypes.LOT, l.number(), "accept", ErpEnv.m("code", "UD-OK", "followUp", "NCR"), f.e.approver);
        assertEquals("UD-OK", Data.str(acc.data(), "decisionCode"));
        assertEquals(10_000L - 3 * 100, Data.lng(acc.data(), "qualityScoreBp"), "three minor defects at the configured penalty");
        assertNotNull(Data.str(acc.data(), "ncr"), "follow-up opened a report");
        Map<String, Object> pareto = f.e.w4.defectPareto(null, null, null, null, null);
        assertEquals(3L, Data.lng(pareto, "total"));
        assertEquals("DEF-TYPO", ((Map<?, ?>) ((List<?>) pareto.get("rows")).get(0)).get("code"));
        // items from defects, close check
        List<String> items = f.e.w4Flows.itemsFromDefects(Data.str(acc.data(), "ncr"), f.e.user);
        assertEquals(1, items.size());
        assertEquals(0, f.e.w4Flows.itemsFromDefects(Data.str(acc.data(), "ncr"), f.e.user).size(), "idempotent");
        String ncr = Data.str(acc.data(), "ncr");
        Doc task = f.e.create("qm", QmDocTypes.NCRITEM, ErpEnv.m("ncr", ncr, "itemType", "TASK", "text", "Fix the typo", "owner", "qa.lead"), List.of());
        f.e.engine.transition("qm", QmDocTypes.NCR, ncr, "analyse", ErpEnv.m("rootCause", "typing"), f.e.user);
        f.e.engine.transition("qm", QmDocTypes.NCR, ncr, "plan_action", ErpEnv.m("action", "proofread", "owner", "qa.lead"), f.e.user);
        assertThrows(PlatformException.Conflict.class, () -> f.e.engine.transition("qm", QmDocTypes.NCR, ncr, "close", ErpEnv.m("effectiveness", "ok"), f.e.user), "open task blocks the close");
        f.e.engine.transition("qm", QmDocTypes.NCRITEM, task.number(), "complete", ErpEnv.m("result", "fixed"), f.e.user);
        assertEquals("CLOSED", f.e.engine.transition("qm", QmDocTypes.NCR, ncr, "close", ErpEnv.m("effectiveness", "ok"), f.e.user).status());
    }

    @Test void notificationTypesAreDerivedAndChecked() {
        Fix f = new Fix();
        f.on(QmConfig.Keys.NCR_TYPES);
        Doc n = f.e.create("qm", QmDocTypes.NCR, ErpEnv.m("title", "t", "severity", "MINOR", "description", "d"), List.of());
        assertEquals("INTERNAL", Data.str(n.data(), "notifType"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("qm", QmDocTypes.NCR, ErpEnv.m("title", "t", "severity", "MINOR", "description", "d", "notifType", "CUSTOMER"), List.of()));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("qm", QmDocTypes.NCR, ErpEnv.m("title", "t", "severity", "MINOR", "description", "d", "notifType", "VENDOR"), List.of()));
        String cust = f.e.partner("CUSTOMER");
        assertEquals("CUSTOMER", Data.str(f.e.create("qm", QmDocTypes.NCR, ErpEnv.m("title", "t", "severity", "MINOR", "description", "d", "notifType", "CUSTOMER", "customer", cust), List.of()).data(), "notifType"));
    }

    @Test void autoDecisionAcceptsOnlyCleanPassingLots() {
        Fix f = new Fix();
        f.on(QmConfig.Keys.DECISION_AUTO, QmConfig.Keys.DEFECTS);
        f.ref(QmDocTypes.CATALOG, "DEF-A", ErpEnv.m("name", "A", "catalogType", "DEFECT", "defectClass", "MINOR"));
        f.plan(f.part, ErpEnv.m(), List.of(Fix.line("Layout", "QUALITATIVE", null, null)));
        Doc clean = f.lot(f.part, 5), dirty = f.lot(f.part, 5), failing = f.lot(f.part, 5);
        f.rec(clean, 1, null, "PASS"); f.rec(dirty, 1, null, "PASS"); f.rec(failing, 1, null, "FAIL");
        f.e.create("qm", QmDocTypes.DEFECT, ErpEnv.m("lot", dirty.number(), "defectCode", "DEF-A"), List.of());
        assertTrue((Boolean) f.e.quality.autoDecide(clean.number(), "u").get("decided"));
        assertEquals("ACCEPTED", f.get(clean.number()).status());
        assertTrue(Data.bool(f.get(clean.number()).data(), "decisionAuto"));
        assertFalse((Boolean) f.e.quality.autoDecide(dirty.number(), "u").get("decided"));
        assertFalse((Boolean) f.e.quality.autoDecide(failing.number(), "u").get("decided"));
        assertEquals("IN_INSPECTION", f.get(dirty.number()).status());
        assertEquals(List.of(), f.e.quality.autoDecisionCandidates().stream().filter(x -> x.equals(clean.number())).toList());
    }

    @Test void resultsPerSampleUnitDriveTheLineVerdictAndAcceptNumber() {
        Fix f = new Fix();
        f.on(QmConfig.Keys.RESULT_UNITS);
        f.e.create("qm", QmDocTypes.SAMPLETABLE, ErpEnv.m("name", "demo", "source", "test"), List.of(ErpEnv.m("lotFrom", 1L, "lotTo", 1000L, "sampleSize", 3L, "acceptNumber", 1L, "rejectNumber", 2L)));
        String tn = f.e.engine.list("qm", QmDocTypes.SAMPLETABLE, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(QmDocTypes.SAMPLETABLE), f.e.user).get(0).number();
        f.e.act("qm", QmDocTypes.SAMPLETABLE, tn, "activate", f.e.user);
        Doc plan = f.e.create("qm", QmDocTypes.PLAN, ErpEnv.m("material", f.part, "plant", "1010", "origin", "GOODS_RECEIPT", "sampleType", "TABLE", "sampleTable", tn), List.of(Fix.line("Width", "QUANTITATIVE", 9L, 11L)));
        f.e.act("qm", QmDocTypes.PLAN, plan.number(), "activate", f.e.user);
        Doc lot = f.lot(f.part, 20);
        for (long u = 1; u <= 3; u++) lot = f.e.engine.transition("qm", QmDocTypes.LOT, lot.number(), "record_unit", ErpEnv.m("line", 1L, "unit", u, "value", u == 2 ? 12L : 10L), f.e.user);
        Map<String, Object> l = Data.lines(lot.data()).get(0);
        assertEquals(1L, Data.lng(l, "defectiveUnits"));
        assertEquals("PASS", Data.str(l, "verdict"), "one defective unit is within the acceptance number");
        assertEquals("PASS", Data.str(lot.data(), "autoResult"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("qm", QmDocTypes.LOT, f.get(f.lot(f.part, 20).number()).number(), "record_unit", ErpEnv.m("line", 1L, "unit", 4L, "value", 10L), f.e.user), "outside the sample");
    }

    @Test void batchStatusHistoryAndCapability() {
        Fix f = new Fix();
        f.on(QmConfig.Keys.LOT_BATCH);
        f.plan(f.part, ErpEnv.m(), List.of(Fix.line("Width", "QUANTITATIVE", 8L, 12L)));
        double[] vals = {9.5, 10, 10.5, 10, 9.8, 10.2};
        for (int i = 0; i < vals.length; i++) {
            Doc lot = f.lot(f.part, 5);
            f.e.quality.setLotBatch(lot.number(), "B" + (i % 2), null, "u");
            f.rec(lot, 1, vals[i], null);
            f.e.engine.transition("qm", QmDocTypes.LOT, lot.number(), "accept", Map.of(), f.e.approver);
        }
        Map<String, Object> st = f.e.w4.batchStatus("B0", f.part);
        assertEquals("ACCEPTED", st.get("status"));
        assertEquals(3, ((List<?>) st.get("lots")).size());
        Map<String, Object> h = f.e.w4.characteristicHistory(f.part, "Width", null, null, null);
        assertEquals(6L, Data.lng(h, "measured"));
        assertTrue(Math.abs(Data.lng(h, "meanMilli") - 10_000L) < 200, "mean about 10");
        assertTrue(Data.lng(h, "cpMilli") > 1500 && Data.lng(h, "cpkMilli") > 1500, "limits 8..12 around a 10 mean with a small spread");
        assertThrows(PlatformException.NotFound.class, () -> f.e.quality.setLotBatch("IL-NOPE", "b", null, "u"), "unknown lot");
    }
}
