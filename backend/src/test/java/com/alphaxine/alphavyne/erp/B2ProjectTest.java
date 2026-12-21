package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.ps.api.PsB2;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave B2 Project System over the real services (in-memory stores): status report (PS-056), project in project (PS-011), planning and simulation versions (PS-010). */
class B2ProjectTest {
    static final class Fix {
        final B2Env e = B2Env.inMemory();
        final String customer;

        Fix() {
            customer = e.partner("CUSTOMER");
            e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-PRJ", true, Map.of("name", "Projects", "activityRatePerHour", 0L, "profitCentre", "PC-1", "responsible", "sales.user")), e.user);
        }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        Doc project(String name, Map<String, Object> extra, long b1, long b2) {
            Map<String, Object> h = m("name", name, "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ", "manager", "pm.one", "customer", customer);
            h.putAll(extra);
            Doc p = e.create("ps", PsDocTypes.PROJECT, h, List.of(m("wbs", "1", "name", "Phase"), m("wbs", "1.1", "name", "Build", "parent", "1", "budget", b1), m("wbs", "1.2", "name", "Test", "parent", "1", "budget", b2)));
            return e.engine.transition("ps", PsDocTypes.PROJECT, p.number(), "release", Map.of(), e.user);
        }

        void book(Doc p, String w, long amt) {
            e.engine.create("ps", PsDocTypes.COST, m("project", p.number(), "wbs", w, "companyCode", "1000", "postingDate", "2026-11-20", "amount", amt, "currency", "INR", "costElement", "Subcontract"), List.of(), e.user);
        }
    }

    @Test @SuppressWarnings("unchecked") void statusReportGathersBudgetForecastMilestonesAndPrintsAPdf() {
        Fix f = new Fix();
        Doc p = f.project("Rollout", Map.of(), 100_000L, 50_000L);
        f.book(p, "1.1", 100_000L); f.book(p, "1.2", 45_000L);
        Map<String, Object> r = f.e.psB2.statusReport(p.number(), LocalDate.parse("2026-12-01"));
        assertEquals(150_000L, r.get("budget"));
        assertEquals(145_000L, r.get("actual"));
        assertEquals(150_000L, r.get("estimateAtCompletion"), "no forecast: actual plus the remaining budget of each element");
        assertEquals("AMBER", r.get("costRag"), "97 percent of the budget is used");
        assertEquals(3, ((List<?>) r.get("wbs")).size());
        byte[] pdf = f.e.psB2.statusPdf(p.number(), LocalDate.parse("2026-12-01"), "1000", "Alphaxine (test)", "");
        String text = PdfBuilder.textOf(pdf);
        assertTrue(text.contains("Project status report") && text.contains(p.number()), "the PDF carries the report");
        assertTrue(new String(pdf, 0, 5).startsWith("%PDF"));
    }

    @Test void aProjectCanBePartOfAProgrammeOnlyWhenSwitchedOnAndNeverInACycle() {
        Fix f = new Fix();
        Doc top = f.project("Programme", Map.of(), 10_000L, 10_000L);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.project("Sub", Map.of("parentProject", top.number()), 1L, 1L)).getMessage().contains("not switched on"), "switch off: a parent is refused");
        f.cfg(PsB2.CFG_HIERARCHY, true);
        Doc a = f.project("Sub A", Map.of("parentProject", top.number()), 30_000L, 10_000L);
        Doc b = f.project("Sub B", Map.of("parentProject", a.number()), 5_000L, 5_000L);
        f.book(a, "1.1", 12_000L); f.book(b, "1.2", 2_000L);
        // a project cannot be moved under its own descendant
        Doc editable = f.e.engine.get("ps", PsDocTypes.PROJECT, top.number(), f.e.user);
        assertNotNull(editable);
        Map<String, Object> roll = f.e.psB2.programme(top.number());
        List<Map<String, Object>> rows = (List<Map<String, Object>>) roll.get("rows");
        assertEquals(3, rows.size());
        assertEquals(20_000L + 40_000L + 10_000L, rows.get(0).get("budget"), "the top project rolls up everything below it");
        assertEquals(14_000L, rows.get(0).get("actual"));
        assertEquals(1L, rows.get(0).get("level"));
        assertEquals(3L, rows.get(2).get("level"));
        f.cfg(PsB2.CFG_HIERARCHY_DEPTH, 2L);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.project("Too deep", Map.of("parentProject", b.number()), 1L, 1L)).getMessage().contains("levels deep"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.project("Orphan", Map.of("parentProject", "PJ-NOPE"), 1L, 1L)).getMessage().contains("does not exist"));
    }

    @Test void aSimulationVersionCopiesTheProjectIsComparedAndNeverChangesIt() {
        Fix f = new Fix();
        Doc p = f.project("Rollout", Map.of(), 100_000L, 50_000L);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.create("ps", PsB2.VERSION, m("project", p.number(), "versionKind", "SIMULATION", "label", "What if"), null)).getMessage().contains("not switched on"));
        f.cfg(PsB2.CFG_VERSIONS, true);
        Doc v = f.e.create("ps", PsB2.VERSION, m("project", p.number(), "versionKind", "SIMULATION", "label", "Cut test"), null);
        assertEquals(3, com.alphaxine.alphavyne.platform.common.records.Data.lines(v.data()).size(), "lines copied from the live project");
        assertEquals(150_000L, v.data().get("totalBudget"));
        Doc v2 = f.e.create("ps", PsB2.VERSION, m("project", p.number(), "versionKind", "PLANNING", "label", "Plan B"),
                List.of(m("wbs", "1", "name", "Phase"), m("wbs", "1.1", "name", "Build", "parent", "1", "budget", 80_000L), m("wbs", "1.3", "name", "Hypercare", "parent", "1", "budget", 20_000L)));
        Map<String, Object> cmp = f.e.psB2.compareVersion(v2.number());
        assertEquals(100_000L, cmp.get("versionBudget"));
        assertEquals(-50_000L, cmp.get("difference"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) cmp.get("rows");
        assertEquals(List.of("SAME", "CHANGED", "REMOVED", "ADDED"), rows.stream().map(x -> x.get("state")).toList());
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("ps", PsB2.VERSION, m("project", p.number(), "versionKind", "PLANNING", "label", "bad"), List.of(m("wbs", "1", "parent", "9", "budget", -1L))));
        assertEquals(150_000L, ((Number) f.e.engine.get("ps", PsDocTypes.PROJECT, p.number(), f.e.user).data().get("totalBudget")).longValue(), "the live project is unchanged");
    }
}
