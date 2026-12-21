package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import com.alphaxine.alphavyne.plm.api.PlmW4;
import com.alphaxine.alphavyne.plm.internal.migration.PlmW4Importers;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Wave W4 Product Lifecycle over the real hooks and services (in-memory stores): every switch off changes nothing, then each rule with its switch on. */
class PlmW4Test {
    static final class Fix {
        final PlmW4Env e = PlmW4Env.inMemory();
        final String fg = e.material("Server rack", "EA"), asm = e.material("Chassis kit", "EA"), a = e.material("Rail", "EA"), b = e.material("Screw", "EA"), c = e.material("Label", "EA");

        Fix() {
            e.refs.create("plm", PlmDocTypes.WORK_CENTRE, new ReferenceService.Change("WC1", true, Map.of("name", "Assembly (test)", "plant", "1010", "costCentre", "CC-ASM")), e.user);
        }

        Doc bom(String material, String version, String from, Map<String, Object> extra, List<Map<String, Object>> lines) {
            Map<String, Object> h = m("material", material, "plant", "1010", "version", version, "validFrom", from, "baseQty", 1L, "uom", "EA");
            h.putAll(extra);
            return e.create("plm", PlmDocTypes.BOM, h, lines);
        }

        static Map<String, Object> line(String comp, long qty, Object... more) {
            Map<String, Object> l = m("component", comp, "qty", qty, "uom", "EA");
            for (int i = 0; i < more.length; i += 2) l.put((String) more[i], more[i + 1]);
            return l;
        }

        Doc release(Doc d) { return e.act("plm", PlmDocTypes.BOM, d.number(), "release", e.user); }
    }

    static final LocalDate DAY = LocalDate.parse("2026-06-01");

    @Test void withEverySwitchOffNothingNewIsAccepted() {
        Fix f = new Fix();
        assertThrows(PlatformException.Invalid.class, () -> f.bom(f.fg, "1", "2026-01-01", m("usage", "SALES"), List.of(Fix.line(f.a, 1L))));
        assertThrows(PlatformException.Invalid.class, () -> f.bom(f.fg, "1", "2026-01-01", m("alternative", "02"), List.of(Fix.line(f.a, 1L))));
        assertThrows(PlatformException.Invalid.class, () -> f.bom(f.fg, "1", "2026-01-01", m(), List.of(Fix.line(f.a, 1L, "phantom", true))));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("plm", PlmDocTypes.ROUTING, m("material", f.fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01"), List.of(m("operation", 10L, "workCentre", "WC1", "description", "x", "runMinutes", 1L, "queueMinutes", 5L))));
        Doc doc = f.e.create("plm", PlmDocTypes.DOCUMENT, m("title", "Spec", "docClass", "SPECIFICATION"), List.of());
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("plm", PlmW4.DOCLINK, m("document", doc.number(), "objectType", "MATERIAL", "objectKey", f.fg), List.of()));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("plm", PlmDocTypes.DOCUMENT, m("title", "x", "docClass", "REPORT", "classCode", "C"), List.of()));
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("plm", PlmDocTypes.DOCUMENT, doc.number(), "checkout", f.e.user));
        // the plain flow is as before: release supersedes, planning reads the BOM, a plain BOM still has the one alternative
        Doc v1 = f.release(f.bom(f.fg, "1", "2026-01-01", m(), List.of(Fix.line(f.a, 2L))));
        Doc v2 = f.release(f.bom(f.fg, "2", "2026-05-01", m(), List.of(Fix.line(f.a, 3L))));
        assertEquals("OBSOLETE", f.e.engine.get("plm", PlmDocTypes.BOM, v1.number(), f.e.user).status());
        assertEquals(v2.number(), f.e.plm.releasedBom(f.fg, "1010", DAY).orElseThrow().number());
        assertThrows(PlatformException.Invalid.class, () -> f.e.w4flows.copy(v2.number(), m("version", "3"), f.e.user));
    }

    @Test void usageItemCategoriesPhantomsValidityAndOperationAssignment() {
        Fix f = new Fix();
        f.e.on(PlmW4.CFG_BOM_EXT, true);
        Doc prod = f.release(f.bom(f.fg, "1", "2026-01-01", m(), List.of(Fix.line(f.a, 1L))));
        Doc sales = f.release(f.bom(f.fg, "S1", "2026-03-01", m("usage", "SALES"), List.of(Fix.line(f.a, 1L), Fix.line(f.b, 4L))));
        assertEquals("RELEASED", f.e.engine.get("plm", PlmDocTypes.BOM, prod.number(), f.e.user).status(), "a SALES BOM does not supersede the production BOM");
        assertEquals(prod.number(), f.e.plm.releasedBom(f.fg, "1010", DAY).orElseThrow().number(), "planning ignores it");
        assertThrows(PlatformException.Invalid.class, () -> f.bom(f.fg, "x", "2026-01-01", m("usage", "SALES", "bomType", "EBOM"), List.of(Fix.line(f.a, 1L))));
        assertThrows(PlatformException.Invalid.class, () -> f.bom(f.fg, "x", "2026-01-01", m(), List.of(Fix.line(f.a, 1L, "itemCategory", "DOCUMENT"))), "needs the document");
        assertThrows(PlatformException.Invalid.class, () -> f.bom(f.fg, "x", "2026-01-01", m(), List.of(Fix.line(f.a, 1L, "itemCategory", "NON_STOCK", "phantom", true))));
        assertThrows(PlatformException.Invalid.class, () -> f.bom(f.fg, "x", "2026-01-01", m(), List.of(Fix.line(f.a, 1L, "itemValidFrom", "2026-05-01", "itemValidTo", "2026-04-01"))));
        assertThrows(PlatformException.Invalid.class, () -> f.bom(f.fg, "x", "2026-01-01", m(), List.of(Fix.line(f.a, 1L, "itemNo", 10L), Fix.line(f.b, 1L, "itemNo", 10L))));
        // phantom chassis kit: a sub-assembly exploded in the parent order; a seasonal label outside its validity is left out
        f.release(f.bom(f.asm, "1", "2026-01-01", m(), List.of(Fix.line(f.a, 4L), Fix.line(f.b, 8L, "scrapBp", 1000L))));
        Doc top = f.release(f.bom(f.e.material("Rack top", "EA"), "1", "2026-01-01", m(),
                List.of(Fix.line(f.asm, 2L, "phantom", true, "itemNo", 10L), Fix.line(f.c, 1L, "itemValidFrom", "2026-09-01", "itemNo", 20L), Fix.line(f.b, 1L, "itemCategory", "NON_STOCK", "itemNo", 30L, "backflush", true))));
        String product = Data.str(top.data(), "material");
        Map<String, Object> ex = f.e.reports.explode(product, "1010", DAY, 3000L, true);
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) ex.get("rows");
        assertEquals(List.of(f.asm, f.a, f.b, f.b), rows.stream().map(r -> (String) r.get("component")).toList(), "phantom row, its components at the same level, the non-stock item; the seasonal label is out");
        assertEquals(6000L * 4, Data.lng(rows.get(1), "qtyMilli"), "3 racks x 2 kits x 4 rails");
        assertEquals(6000L * 8 * 11 / 10, Data.lng(rows.get(2), "qtyMilli"), "scrap of 10 % is added");
        assertEquals(true, rows.get(0).get("phantom")); assertEquals(1L, Data.lng(rows.get(1), "level"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> totals = (List<Map<String, Object>>) ex.get("totals");
        assertEquals(Set.of(f.a, f.b), totals.stream().map(r -> (String) r.get("component")).collect(java.util.stream.Collectors.toSet()));
        // item validity is date driven
        Map<String, Object> later = f.e.reports.explode(product, "1010", LocalDate.parse("2026-10-01"), 1000L, true);
        assertEquals(5, ((List<?>) later.get("rows")).size());
        // a phantom without a BOM fails closed
        String lone = f.e.material("Lonely", "EA");
        Doc bad = f.release(f.bom(f.e.material("Odd top", "EA"), "1", "2026-01-01", m(), List.of(Fix.line(lone, 1L, "phantom", true))));
        assertThrows(PlatformException.Invalid.class, () -> f.e.reports.explode(Data.str(bad.data(), "material"), "1010", DAY, 1000L, true));
        // multi-level where-used
        List<Map<String, Object>> wu = f.e.reports.whereUsedMulti(f.a);
        assertTrue(wu.stream().anyMatch(r -> Data.lng(r, "level") == 2 && product.equals(r.get("product"))), "rail -> chassis kit -> rack top");
        assertFalse(wu.stream().anyMatch(r -> Data.str(r, "bom").equals(sales.number())), "a sales BOM is not planning where-used");
        // operation assignment is checked against the released routing
        f.e.create("plm", PlmDocTypes.ROUTING, m("material", f.fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01"), List.of(m("operation", 10L, "workCentre", "WC1", "description", "Assemble", "runMinutes", 5L)));
        Doc rt = f.e.engine.list("plm", PlmDocTypes.ROUTING, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PlmDocTypes.ROUTING), f.e.user).get(0);
        f.e.act("plm", PlmDocTypes.ROUTING, rt.number(), "release", f.e.user);
        Doc wrong = f.bom(f.fg, "2", "2026-07-01", m(), List.of(Fix.line(f.a, 1L, "operation", 99L)));
        assertThrows(PlatformException.Invalid.class, () -> f.release(wrong), "routing has no operation 99");
        Doc right = f.bom(f.fg, "3", "2026-08-01", m(), List.of(Fix.line(f.a, 1L, "operation", 10L, "backflush", true)));
        assertEquals("RELEASED", f.release(right).status());
    }

    @Test void alternativesSupersedeOnlyTheirOwnAndAreChosenByLotSize() {
        Fix f = new Fix();
        f.e.on(PlmW4.CFG_ALTERNATIVES, true);
        Doc a1 = f.release(f.bom(f.fg, "1", "2026-01-01", m("alternative", "01", "lotToQty", 99L), List.of(Fix.line(f.a, 2L))));
        Doc a2 = f.release(f.bom(f.fg, "1", "2026-01-01", m("alternative", "02", "lotFromQty", 100L), List.of(Fix.line(f.a, 1L))));
        Doc a0 = f.release(f.bom(f.fg, "1", "2026-01-01", m("alternative", "03"), List.of(Fix.line(f.a, 5L))));
        assertEquals("RELEASED", f.e.engine.get("plm", PlmDocTypes.BOM, a1.number(), f.e.user).status(), "both alternatives stay released");
        assertEquals(a2.number(), f.e.w4.selectBom(f.fg, "1010", DAY, 150_000L).orElseThrow().number());
        assertEquals(a1.number(), f.e.w4.selectBom(f.fg, "1010", DAY, 10_000L).orElseThrow().number());
        assertEquals(a0.number(), f.e.w4.selectBom(f.fg, "1010", DAY, 99_500L).orElseThrow().number(), "between the ranges the alternative without a range is used");
        assertEquals(a0.number(), f.e.plm.releasedBom(f.fg, "1010", DAY).orElseThrow().number(), "planning reads the lowest alternative without a lot-size range");
        assertThrows(PlatformException.Invalid.class, () -> f.bom(f.fg, "x", "2026-01-01", m("alternative", "02", "lotFromQty", 100L, "lotToQty", 50L), List.of(Fix.line(f.a, 1L))));
        assertThrows(PlatformException.Invalid.class, () -> f.bom(f.fg, "x", "2026-01-01", m("alternative", "bad alt!"), List.of(Fix.line(f.a, 1L))));
        // a new version of alternative 02 supersedes only alternative 02
        Doc n2 = f.release(f.bom(f.fg, "2", "2026-05-01", m("alternative", "02", "lotFromQty", 100L), List.of(Fix.line(f.a, 7L))));
        assertEquals("OBSOLETE", f.e.engine.get("plm", PlmDocTypes.BOM, a2.number(), f.e.user).status());
        assertEquals("RELEASED", f.e.engine.get("plm", PlmDocTypes.BOM, a0.number(), f.e.user).status());
        assertEquals(n2.number(), f.e.w4.selectBom(f.fg, "1010", DAY, 150_000L).orElseThrow().number());
        Map<String, Object> ex = f.e.reports.explode(f.fg, "1010", DAY, 150_000L, false);
        assertEquals("02", ex.get("alternative"));
    }

    @Test void copyMassReplaceAndCompareCreateDraftsOnly() {
        Fix f = new Fix();
        f.e.on(PlmW4.CFG_BOM_TOOLS, true);
        Doc v1 = f.release(f.bom(f.fg, "1", "2026-01-01", m(), List.of(Fix.line(f.a, 2L, "scrapBp", 100L), Fix.line(f.b, 4L))));
        Doc other = f.release(f.bom(f.asm, "1", "2026-01-01", m(), List.of(Fix.line(f.b, 1L))));
        Doc unrelated = f.release(f.bom(f.e.material("Cable", "EA"), "1", "2026-01-01", m(), List.of(Fix.line(f.c, 1L))));
        assertThrows(PlatformException.Invalid.class, () -> f.e.w4flows.copy(v1.number(), m("validFrom", "2026-09-01"), f.e.user), "copy must differ");
        Doc cp = f.e.w4flows.copy(v1.number(), m("version", "2", "validFrom", "2026-09-01"), f.e.user);
        assertEquals("DRAFT", cp.status()); assertEquals(2, Data.lines(cp.data()).size()); assertEquals(100L, Data.lng(Data.lines(cp.data()).get(0), "scrapBp"));
        String screw2 = f.e.material("Screw M6", "EA");
        Map<String, Object> run = f.e.w4flows.massReplace(List.of(v1.number(), other.number(), unrelated.number()), f.b, screw2, "R1", "2026-10-01", f.e.user);
        @SuppressWarnings("unchecked") List<String> created = (List<String>) run.get("created");
        assertEquals(2, created.size());
        @SuppressWarnings("unchecked") Map<String, String> skipped = (Map<String, String>) run.get("skipped");
        assertTrue(skipped.get(unrelated.number()).contains("does not use"));
        for (String n : created) assertEquals("DRAFT", f.e.engine.get("plm", PlmDocTypes.BOM, n, f.e.user).status());
        assertEquals("RELEASED", f.e.engine.get("plm", PlmDocTypes.BOM, v1.number(), f.e.user).status(), "the original is untouched");
        assertThrows(PlatformException.Invalid.class, () -> f.e.w4flows.massReplace(List.of(v1.number()), f.b, f.b, "R", "2026-10-01", f.e.user));
        Map<String, Object> cmp = f.e.reports.compare(v1.number(), created.get(0));
        assertEquals(1L, Data.lng(cmp, "added")); assertEquals(1L, Data.lng(cmp, "removed")); assertEquals(1L, Data.lng(cmp, "changed") + 1, "the replaced line is added and removed; the rail is the same");
        assertEquals(0L, Data.lng(cmp, "changed"));
    }

    @Test void routingTimesLeadTimeAndInspectionLink() {
        Fix f = new Fix();
        f.e.on(PlmW4.CFG_ROUTING_EXT, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("plm", PlmDocTypes.ROUTING, m("material", f.fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01"), List.of(m("operation", 10L, "workCentre", "WC1", "description", "Gate", "runMinutes", 1L, "controlKey", "MILESTONE"))), "milestone has no time");
        Doc rt = f.e.create("plm", PlmDocTypes.ROUTING, m("material", f.fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01"), List.of(
                m("operation", 10L, "workCentre", "WC1", "description", "Assemble", "setupMinutes", 30L, "runMinutes", 5L, "queueMinutes", 60L, "waitMinutes", 10L, "moveMinutes", 5L, "inspectionPlan", "IP-1"),
                m("operation", 20L, "workCentre", "WC1", "description", "Test", "runMinutes", 2L, "controlKey", "INTERNAL")));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("plm", PlmDocTypes.ROUTING, m("material", f.fg, "plant", "1010", "version", "2", "validFrom", "2026-01-01"), List.of(m("operation", 10L, "workCentre", "WC1", "description", "x", "runMinutes", 1L, "queueMinutes", -1L))));
        Map<String, Object> lt = f.e.reports.leadTime(rt.number(), 10_000L);
        assertEquals(30_000L + 50_000L + 20_000L, Data.lng(lt, "workMilli"), "setup once, run for 10 units");
        assertEquals(75_000L, Data.lng(lt, "betweenMilli")); assertEquals(175_000L, Data.lng(lt, "totalMilli"));
        assertEquals("IP-1", ((Map<?, ?>) ((List<?>) lt.get("rows")).get(0)).get("inspectionPlan"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.reports.leadTime(rt.number(), 0));
    }

    @Test void documentLinksClassificationCheckoutAndAuthorisationByClass() {
        Fix f = new Fix();
        f.e.on(PlmW4.CFG_DOCLINKS, true); f.e.on(PlmW4.CFG_DOC_CLASSES, true); f.e.on(PlmW4.CFG_CHECKOUT, true);
        f.e.refs.create("plm", PlmW4.DOC_CLASS, new ReferenceService.Change("RUNBOOK", true, Map.of("name", "Runbook", "characteristics", "SYSTEM:TEXT\nCRITICALITY:LIST(LOW|HIGH)\nPAGES:NUMBER")), f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("plm", PlmDocTypes.DOCUMENT, m("title", "x", "docClass", "PROCEDURE", "classCode", "NOPE"), List.of()));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("plm", PlmDocTypes.DOCUMENT, m("title", "x", "docClass", "PROCEDURE", "classCode", "RUNBOOK", "characteristics", "CRITICALITY=MEDIUM"), List.of()));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("plm", PlmDocTypes.DOCUMENT, m("title", "x", "docClass", "PROCEDURE", "classCode", "RUNBOOK", "characteristics", "PAGES=many"), List.of()));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("plm", PlmDocTypes.DOCUMENT, m("title", "x", "docClass", "PROCEDURE", "characteristics", "SYSTEM=erp"), List.of()), "needs a class");
        Doc d1 = f.e.create("plm", PlmDocTypes.DOCUMENT, m("title", "ERP restore runbook", "docClass", "PROCEDURE", "classCode", "RUNBOOK", "characteristics", "SYSTEM=erp\nCRITICALITY=HIGH\nPAGES=12"), List.of());
        Doc d2 = f.e.create("plm", PlmDocTypes.DOCUMENT, m("title", "Mail runbook", "docClass", "PROCEDURE", "classCode", "RUNBOOK", "characteristics", "SYSTEM=mail\nCRITICALITY=LOW"), List.of());
        assertEquals(1, f.e.reports.searchDocuments("RUNBOOK", "CRITICALITY", "high", d -> true).size());
        assertEquals(2, f.e.reports.searchDocuments("RUNBOOK", "SYSTEM", null, d -> true).size());
        // links
        Doc lk = f.e.create("plm", PlmW4.DOCLINK, m("document", d1.number(), "objectType", "MATERIAL", "objectKey", f.fg), List.of());
        assertThrows(PlatformException.Conflict.class, () -> f.e.create("plm", PlmW4.DOCLINK, m("document", d1.number(), "objectType", "MATERIAL", "objectKey", f.fg), List.of()), "once per object");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("plm", PlmW4.DOCLINK, m("document", d1.number(), "objectType", "BOM", "objectKey", "BM-NOPE"), List.of()));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("plm", PlmW4.DOCLINK, m("document", "DOC-NOPE", "objectType", "OTHER", "objectKey", "x"), List.of()));
        assertEquals(1, f.e.reports.links("MATERIAL", f.fg, null).size());
        assertEquals(1, f.e.reports.links(null, null, d1.number()).size());
        f.e.engine.transition("plm", PlmW4.DOCLINK, lk.number(), "remove", m("reason", "wrong part"), f.e.user);
        assertEquals(0, f.e.reports.links("MATERIAL", f.fg, null).size());
        // check-out: a second person cannot change it; only the holder or an override checks it in
        Principal other = new Principal("u2", "other", "Other", f.e.user.permissions(), Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
        f.e.engine.transition("plm", PlmDocTypes.DOCUMENT, d2.number(), "checkout", Map.of(), f.e.user);
        assertThrows(PlatformException.Conflict.class, () -> f.e.engine.transition("plm", PlmDocTypes.DOCUMENT, d2.number(), "checkout", Map.of(), other));
        assertThrows(PlatformException.Conflict.class, () -> f.e.engine.transition("plm", PlmDocTypes.DOCUMENT, d2.number(), "add_revision", m("fileName", "a.txt", "encoding", "TEXT", "content", "hello"), other));
        assertThrows(PlatformException.Conflict.class, () -> f.e.engine.transition("plm", PlmDocTypes.DOCUMENT, d2.number(), "checkin", Map.of(), other));
        assertNotNull(f.e.engine.transition("plm", PlmDocTypes.DOCUMENT, d2.number(), "add_revision", m("fileName", "a.txt", "encoding", "TEXT", "content", "hello"), f.e.user));
        Doc in = f.e.engine.transition("plm", PlmDocTypes.DOCUMENT, d2.number(), "checkin", m("override", true), other);
        assertEquals(null, in.data().get("checkedOutBy")); assertEquals(true, ((Map<?, ?>) in.data().get("lastCheckIn")).get("overridden"));
        assertThrows(PlatformException.Conflict.class, () -> f.e.engine.transition("plm", PlmDocTypes.DOCUMENT, d2.number(), "checkin", Map.of(), f.e.user), "not checked out");
        // authorisation by document class fails closed
        int before = f.e.engine.list("plm", PlmDocTypes.DOCUMENT, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PlmDocTypes.DOCUMENT), other).size();
        assertEquals(2, before);
        f.e.on(PlmW4.CFG_DOC_SCOPE, true);
        assertEquals(0, f.e.engine.list("plm", PlmDocTypes.DOCUMENT, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PlmDocTypes.DOCUMENT), other).size());
        Principal scoped = new Principal("u3", "scoped", "Scoped", f.e.user.permissions(), Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*"), PlmW4.SCOPE_DOC_CLASS, Set.of("PROCEDURE")));
        assertEquals(2, f.e.engine.list("plm", PlmDocTypes.DOCUMENT, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PlmDocTypes.DOCUMENT), scoped).size());
    }

    @Test void printoutsAreNonEmptyPdfs() {
        Fix f = new Fix();
        Doc v1 = f.release(f.bom(f.fg, "1", "2026-01-01", m(), List.of(Fix.line(f.a, 2L), Fix.line(f.b, 1L))));
        Doc rt = f.e.create("plm", PlmDocTypes.ROUTING, m("material", f.fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01"), List.of(m("operation", 10L, "workCentre", "WC1", "description", "Assemble", "runMinutes", 5L)));
        Doc ch = f.e.create("plm", PlmDocTypes.CHANGE, m("title", "Swap screw", "material", f.fg, "plant", "1010", "reason", "Supplier change", "targetBom", f.bom(f.fg, "2", "2026-09-01", m(), List.of(Fix.line(f.b, 1L))).number()), List.of());
        Doc doc = f.e.create("plm", PlmDocTypes.DOCUMENT, m("title", "Spec", "docClass", "SPECIFICATION"), List.of());
        f.e.engine.transition("plm", PlmDocTypes.DOCUMENT, doc.number(), "add_revision", m("fileName", "a.txt", "encoding", "TEXT", "content", "hello"), f.e.user);
        for (String[] p : new String[][] {{"BOM", v1.number()}, {"ROUTING", rt.number()}, {"CHANGE", ch.number()}, {"DOCUMENT", doc.number()}}) {
            byte[] pdf = f.e.reports.print(p[0], p[1]);
            assertTrue(pdf.length > 500, p[0]);
            assertEquals("%PDF", new String(pdf, 0, 4, java.nio.charset.StandardCharsets.ISO_8859_1));
        }
        assertThrows(PlatformException.Invalid.class, () -> f.e.reports.print("NOPE", "1"));
        assertThrows(PlatformException.NotFound.class, () -> f.e.reports.print("BOM", "BM-NOPE"));
    }

    static Map<String, String> row(String... kv) {
        Map<String, String> r = new java.util.HashMap<>();
        for (int i = 0; i < kv.length; i += 2) r.put(kv[i], kv[i + 1]);
        return r;
    }

    @Test void bomImporterValidatesGroupsAndTheHeaderMustAgree() {
        PlmW4Importers.Boms imp = new PlmW4Importers.Boms(null);
        List<ImportRow> rows = new ArrayList<>();
        rows.add(new ImportRow(1, row("key", "B1", "material", "FG", "plant", "1010", "version", "1", "validFrom", "2026-01-01", "baseQty", "1", "uom", "EA", "component", "R1", "qty", "2", "componentUom", "EA")));
        rows.add(new ImportRow(2, row("key", "B1", "material", "FG", "plant", "1010", "version", "2", "validFrom", "2026-01-01", "baseQty", "1", "uom", "EA", "component", "R2", "qty", "0", "componentUom", "EA", "scrapBp", "20000")));
        rows.add(new ImportRow(3, row("key", "B1", "material", "FG", "plant", "1010", "version", "1", "validFrom", "2026-01-01", "baseQty", "1", "uom", "EA", "component", "R1", "qty", "1", "componentUom", "EA")));
        imp.validate(null, rows);
        assertTrue(rows.get(0).ok());
        assertEquals(3, rows.get(1).errors().size(), "version differs, quantity not positive, scrap out of range");
        assertFalse(rows.get(2).ok(), "the same component twice");
    }
}
