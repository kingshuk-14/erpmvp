package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** PLM-006 requirements traceability matrix and PLM-007 as-built records / digital product record over the real services (in-memory stores). */
class PlmTraceTest {
    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> list(Object o) { return (List<Map<String, Object>>) o; }

    @Test void theMatrixShowsCoverageAndReadsEvidenceStatusLive() {
        ErpEnv e = ErpEnv.inMemory();
        String fg = e.material("Pump", "EA"), a = e.material("Housing", "EA");
        Doc bom = e.create("plm", PlmDocTypes.BOM, ErpEnv.m("material", fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01", "baseQty", 1L, "uom", "EA"), List.of(ErpEnv.m("component", a, "qty", 1L, "uom", "EA")));
        Doc rq1 = e.create("plm", PlmDocTypes.REQUIREMENT, ErpEnv.m("title", "Operating pressure 16 bar", "source", "CUSTOMER", "reference", "Spec 4.2", "text", "The pump shall withstand 16 bar.", "priority", "MUST", "material", fg), List.of());
        Doc rq2 = e.create("plm", PlmDocTypes.REQUIREMENT, ErpEnv.m("title", "CE marking file", "source", "REGULATORY", "text", "Technical file per directive.", "priority", "SHOULD", "material", fg), List.of());
        Doc rq3 = e.create("plm", PlmDocTypes.REQUIREMENT, ErpEnv.m("title", "Paint colour", "source", "CUSTOMER", "text", "Blue.", "priority", "COULD"), List.of());
        for (Doc r : List.of(rq1, rq2, rq3)) e.act("plm", PlmDocTypes.REQUIREMENT, r.number(), "approve", e.approver);
        Doc test = e.create("plm", PlmDocTypes.DOCUMENT, ErpEnv.m("title", "Pressure test report (test)", "docClass", "REPORT"), List.of());
        Map<String, Object> link = ErpEnv.m("requirement", rq1.number(), "role", "DESIGN", "module", "plm", "docKind", "BOM", "docNumber", bom.number());
        assertThrows(PlatformException.Invalid.class, () -> e.create("plm", PlmDocTypes.TRACELINK, ErpEnv.m("requirement", rq1.number(), "role", "DESIGN", "module", "plm", "docKind", "BOM", "docNumber", "BM-9999999"), List.of()), "target must exist");
        assertThrows(PlatformException.Invalid.class, () -> e.create("plm", PlmDocTypes.TRACELINK, ErpEnv.m("requirement", "RQ-9999999", "role", "DESIGN", "module", "plm", "docKind", "BOM", "docNumber", bom.number()), List.of()), "requirement must exist");
        Doc l1 = e.create("plm", PlmDocTypes.TRACELINK, link, List.of());
        assertThrows(PlatformException.Conflict.class, () -> e.create("plm", PlmDocTypes.TRACELINK, link, List.of()), "no duplicate links");
        e.create("plm", PlmDocTypes.TRACELINK, ErpEnv.m("requirement", rq1.number(), "role", "EVIDENCE", "module", "plm", "docKind", "DOCUMENT", "docNumber", test.number()), List.of());
        e.create("plm", PlmDocTypes.TRACELINK, ErpEnv.m("requirement", rq2.number(), "role", "DESIGN", "module", "plm", "docKind", "BOM", "docNumber", bom.number()), List.of());

        Map<String, Object> m = e.plmTrace.matrix(null, "APPROVED", null, e.user);
        Map<String, Map<String, Object>> by = new java.util.LinkedHashMap<>();
        for (Map<String, Object> r : list(m.get("rows"))) by.put((String) r.get("requirement"), r);
        assertEquals("IN_VERIFICATION", by.get(rq1.number()).get("state"), "the evidence document is still a draft");
        assertEquals("DESIGNED", by.get(rq2.number()).get("state"));
        assertEquals("UNCOVERED", by.get(rq3.number()).get("state"));
        assertTrue(by.get(rq3.number()).get("gaps").toString().contains("No design element"));
        assertEquals(66L, m.get("designCoveragePct"));
        assertEquals(0L, m.get("verifiedPct"));

        // evidence is read live: once the report is released (signed by someone else) the requirement is verified
        e.engine.transition("plm", PlmDocTypes.DOCUMENT, test.number(), "add_revision", ErpEnv.m("fileName", "r.txt", "encoding", "TEXT", "content", "pressure test 16 bar passed"), e.user);
        e.engine.transition("plm", PlmDocTypes.DOCUMENT, test.number(), "release", ErpEnv.m("signerName", "Approver"), e.approver);
        m = e.plmTrace.matrix(null, "APPROVED", null, e.user);
        assertEquals(33L, m.get("verifiedPct"));
        assertEquals("VERIFIED", list(m.get("rows")).stream().filter(r -> rq1.number().equals(r.get("requirement"))).findFirst().orElseThrow().get("state"));
        assertEquals(1, list(e.plmTrace.matrix("REGULATORY", null, null, e.user).get("rows")).size(), "filter by source");
        // an obsolete design element no longer counts; removing a link needs a reason
        e.act("plm", PlmDocTypes.BOM, bom.number(), "release", e.user);
        e.p.records().of("plm").update(e.engine.get("plm", PlmDocTypes.BOM, bom.number(), e.user).withStatus("OBSOLETE"));
        assertEquals("UNCOVERED", list(e.plmTrace.matrix(null, "APPROVED", null, e.user).get("rows")).stream().filter(r -> rq2.number().equals(r.get("requirement"))).findFirst().orElseThrow().get("state"));
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("plm", PlmDocTypes.TRACELINK, l1.number(), "remove", Map.of(), e.user));
        e.engine.transition("plm", PlmDocTypes.TRACELINK, l1.number(), "remove", Map.of("reason", "wrong BOM"), e.user);
        Doc w = e.engine.transition("plm", PlmDocTypes.REQUIREMENT, rq3.number(), "withdraw", Map.of("reason", "dropped by customer"), e.user);
        assertEquals("WITHDRAWN", w.status());
        assertThrows(PlatformException.Invalid.class, () -> e.create("plm", PlmDocTypes.TRACELINK, ErpEnv.m("requirement", rq3.number(), "role", "DESIGN", "module", "plm", "docKind", "BOM", "docNumber", bom.number()), List.of()));
    }

    @Test void asBuiltFromAProductionOrderRecordsDeviationsSealsAndFormsTheProductRecord() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        ErpEnv e = f.e;
        Doc o = e.create("pp", com.alphaxine.alphavyne.pp.api.PpDocTypes.PRODORDER, ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 10L, "docDate", "2026-11-20", "currency", "INR"), null);
        assertThrows(PlatformException.Conflict.class, () -> e.plmTrace.captureFromOrder(o.number(), null, "B-1", null, e.user), "production has not begun");
        f.act(o, "release"); f.act(o, "issue"); f.act(o, "issue", "component", f.b, "qty", 2L);
        Doc ab = e.plmTrace.captureFromOrder(o.number(), null, "LOT-77", null, e.user);
        assertEquals("DRAFT", ab.status());
        assertEquals(2, Data.lines(ab.data()).size());
        List<Map<String, Object>> devs = list(ab.data().get("deviations"));
        assertEquals(1, devs.size(), "two seals too many were issued");
        assertEquals("OVER", devs.get(0).get("type"));
        assertEquals(f.b, devs.get(0).get("component"));
        String n = ab.number();
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("plm", PlmDocTypes.ASBUILT, n, "seal", Map.of(), e.user), "deviation without disposition");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("plm", PlmDocTypes.ASBUILT, n, "attach", Map.of("module", "pp", "kind", "PRODORDER", "number", "PRD-0000000"), e.user), "attachment must exist");
        e.engine.transition("plm", PlmDocTypes.ASBUILT, n, "attach", Map.of("module", "pp", "kind", "PRODORDER", "number", o.number(), "note", "order"), e.user);
        e.engine.transition("plm", PlmDocTypes.ASBUILT, n, "dispose", Map.of("component", f.b, "disposition", "ACCEPT_AS_IS", "reason", "two seals damaged at fitting and replaced"), e.user);
        Doc re = e.engine.update("plm", PlmDocTypes.ASBUILT, n, ErpEnv.m("material", f.fg, "plant", "1010", "batch", "LOT-77", "qty", 10L, "productionOrder", o.number(), "bom", Data.str(o.data(), "bom"), "builtOn", "2026-11-20"),
                List.of(ErpEnv.m("component", f.a, "qty", 20L, "uom", "EA", "batch", "H-2026-11", "supplierLot", "SUP-5"), ErpEnv.m("component", f.b, "qty", 12L, "uom", "EA", "serial", "S-1")), e.engine.get("plm", PlmDocTypes.ASBUILT, n, e.user).version(), e.user);
        assertEquals("ACCEPT_AS_IS", list(re.data().get("deviations")).get(0).get("disposition"), "the disposition survives an edit");
        Doc sealed = e.engine.transition("plm", PlmDocTypes.ASBUILT, n, "seal", Map.of(), e.approver);
        assertEquals("SEALED", sealed.status());
        assertEquals(true, e.plmDepth.asBuilt.verify(sealed).get("valid"));
        assertThrows(PlatformException.Conflict.class, () -> e.engine.update("plm", PlmDocTypes.ASBUILT, n, ErpEnv.m("material", f.fg, "plant", "1010", "batch", "LOT-77", "qty", 10L), List.of(), sealed.version(), e.user), "sealed records cannot be edited");
        // tampering with the stored record is detected by the seal
        e.p.records().of("plm").update(sealed.put("lines", List.of(Map.of("lineNo", 1L, "component", f.a, "qty", 1L, "qtyMilli", 1000L))));
        assertEquals(false, e.plmDepth.asBuilt.verify(e.engine.get("plm", PlmDocTypes.ASBUILT, n, e.user)).get("valid"));

        Map<String, Object> rec = e.plmTrace.productRecord(f.fg, null, "LOT-77", e.user);
        assertEquals(1L, rec.get("found"));
        Map<String, Object> r0 = list(rec.get("records")).get(0);
        assertEquals("SEALED", r0.get("status"));
        assertEquals(false, r0.get("sealValid"), "the tampered record shows an invalid seal");
        assertEquals(o.number(), ((Map<?, ?>) r0.get("productionOrder")).get("number"));
        assertEquals("IN_PROGRESS", ((Map<?, ?>) r0.get("productionOrder")).get("status"));
        assertEquals(1, ((List<?>) r0.get("attachments")).size());
        assertThrows(PlatformException.Invalid.class, () -> e.plmTrace.productRecord(f.fg, null, null, e.user), "serial or batch needed");
        assertEquals(0L, e.plmTrace.productRecord(f.fg, "NOPE", null, e.user).get("found"));
        // a serial record covers one unit; a replacement supersedes a sealed one
        assertThrows(PlatformException.Invalid.class, () -> e.create("plm", PlmDocTypes.ASBUILT, ErpEnv.m("material", f.fg, "plant", "1010", "serial", "SN-1", "qty", 2L), List.of(ErpEnv.m("component", f.a, "qty", 1L, "uom", "EA"))));
        assertThrows(PlatformException.Invalid.class, () -> e.create("plm", PlmDocTypes.ASBUILT, ErpEnv.m("material", f.fg, "plant", "1010", "qty", 1L), List.of()), "serial or batch");
        Doc sn = e.create("plm", PlmDocTypes.ASBUILT, ErpEnv.m("material", f.fg, "plant", "1010", "serial", "SN-1", "qty", 1L, "bom", Data.str(o.data(), "bom")), List.of(ErpEnv.m("component", f.a, "qty", 2L, "uom", "EA")));
        assertEquals(List.of("MISSING"), list(sn.data().get("deviations")).stream().map(x -> x.get("type")).filter(t -> "MISSING".equals(t)).toList());
        assertFalse(list(sn.data().get("deviations")).isEmpty());
    }

    @Test void evidenceFromAQualityInspectionLotIsReadLiveFromTheQualityModule() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        ErpEnv e = f.e;
        e.act("qm", com.alphaxine.alphavyne.qm.api.QmDocTypes.PLAN, e.create("qm", com.alphaxine.alphavyne.qm.api.QmDocTypes.PLAN, ErpEnv.m("material", f.fg, "plant", "1010", "origin", "PRODUCTION", "sampleType", "ALL"),
                List.of(ErpEnv.m("characteristic", "Leak test", "type", "QUALITATIVE"))).number(), "activate", e.user);
        Doc o = e.create("pp", com.alphaxine.alphavyne.pp.api.PpDocTypes.PRODORDER, ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 10L, "docDate", "2026-11-20", "currency", "INR"), null);
        f.act(o, "release"); f.act(o, "issue");
        Doc received = f.act(o, "receive", "qty", 10L);
        String lot = String.valueOf(((List<?>) received.data().get("inspectionLots")).get(0));
        Doc rq = e.create("plm", PlmDocTypes.REQUIREMENT, ErpEnv.m("title", "No leaks", "source", "CUSTOMER", "text", "The pump shall not leak.", "priority", "MUST", "material", f.fg), List.of());
        e.act("plm", PlmDocTypes.REQUIREMENT, rq.number(), "approve", e.approver);
        Doc bom = e.engine.get("plm", PlmDocTypes.BOM, Data.str(o.data(), "bom"), e.user);
        e.create("plm", PlmDocTypes.TRACELINK, ErpEnv.m("requirement", rq.number(), "role", "DESIGN", "module", "plm", "docKind", "BOM", "docNumber", bom.number()), List.of());
        e.create("plm", PlmDocTypes.TRACELINK, ErpEnv.m("requirement", rq.number(), "role", "EVIDENCE", "module", "qm", "docKind", "INSPLOT", "docNumber", lot), List.of());
        Map<String, Object> row = list(e.plmTrace.matrix(null, "APPROVED", null, e.user).get("rows")).get(0);
        assertEquals("IN_VERIFICATION", row.get("state"), "the lot is still open");
        e.engine.transition("qm", com.alphaxine.alphavyne.qm.api.QmDocTypes.LOT, lot, "record", ErpEnv.m("line", 1L, "verdict", "PASS"), e.user);
        e.act("qm", com.alphaxine.alphavyne.qm.api.QmDocTypes.LOT, lot, "accept", e.user);
        row = list(e.plmTrace.matrix(null, "APPROVED", null, e.user).get("rows")).get(0);
        assertEquals("VERIFIED", row.get("state"), "an accepted inspection lot counts as passing evidence");
        // a user who cannot read quality documents sees the evidence as unavailable instead of a silent pass
        com.alphaxine.alphavyne.platform.security.Principal noQm = new com.alphaxine.alphavyne.platform.security.Principal("u-nq", "noqm", "No QM", e.user.permissions().stream().filter(x -> !x.startsWith("qm.")).collect(java.util.stream.Collectors.toSet()), e.user.scopes());
        row = list(e.plmTrace.matrix(null, "APPROVED", null, noQm).get("rows")).get(0);
        assertEquals("IN_VERIFICATION", row.get("state"));
        assertEquals("UNAVAILABLE", list(row.get("evidence")).get(0).get("status"));
    }
}
