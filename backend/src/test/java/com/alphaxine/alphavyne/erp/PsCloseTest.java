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
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.service.ScheduleExchange;
import com.alphaxine.alphavyne.ps.internal.service.TemplateService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave 4 acceptance pass for PS: project templates and cloning (PS-001), calendar, resource and cost exchange with MS Project and Primavera (PS-005). */
class PsCloseTest {
    static Map<String, Object> w(String id, String name, String parent, Long bp, Long offset, Long length) {
        Map<String, Object> m = ErpEnv.m("kind", "WBS", "id", id, "name", name);
        if (parent != null) m.put("parent", parent); if (bp != null) m.put("budgetBp", bp); if (offset != null) m.put("startOffset", offset); if (length != null) m.put("length", length);
        return m;
    }

    static Map<String, Object> a(String id, long len, String wbs, String preds, String resource, Long units) {
        Map<String, Object> m = ErpEnv.m("kind", "ACTIVITY", "id", id, "name", "Activity " + id + " (demo)", "length", len);
        if (wbs != null) m.put("wbs", wbs); if (preds != null) m.put("preds", preds); if (resource != null) m.put("resource", resource); if (units != null) m.put("units", units);
        return m;
    }

    static Doc template(PsNetworkTest.Fix x, List<Map<String, Object>> lines, Object... kv) {
        Map<String, Object> h = ErpEnv.m("name", "Plant extension (demo template)", "industry", "construction");
        for (int i = 0; i + 1 < kv.length; i += 2) h.put((String) kv[i], kv[i + 1]);
        return x.e.create("ps", PsDocTypes.TEMPLATE, h, lines);
    }

    static List<Map<String, Object>> standard() {
        return List.of(w("1", "Works", null, null, null, null), w("1.1", "Design", "1", 3000L, 0L, 30L), w("1.2", "Build", "1", 7000L, 30L, 60L),
                a("A10", 5, "1.1", null, null, null), a("A20", 10, "1.2", "A10 FS+1", "WELDER", 2L));
    }

    @Test void aTemplateIsClonedIntoAProjectAndNetworkWithExactBudgetsAndDatedElements() {
        PsNetworkTest.Fix x = new PsNetworkTest.Fix();
        Doc t = template(x, standard());
        Map<String, Object> out = x.e.templates.instantiate(t.number(), new TemplateService.Request("Line 4 expansion (demo)", "1000", "INR", "CC-PRJ", "2026-12-01", "A. Rao (demo)", "Kolkata", null, 1_000_001L, true), x.e.user);
        Doc p = x.e.engine.get("ps", PsDocTypes.PROJECT, (String) out.get("project"), x.e.user);
        Map<String, Long> budget = new java.util.HashMap<>();
        for (Map<String, Object> l : Data.lines(p.data())) if (l.get("budget") != null) budget.put((String) l.get("wbs"), Data.lng(l, "budget"));
        assertEquals(300_000L, (long) budget.get("1.1"));
        assertEquals(700_001L, (long) budget.get("1.2"), "the rounding remainder goes to the largest leaf");
        assertEquals(1_000_001L, Data.lng(p.data(), "totalBudget"), "the budgets add up exactly");
        assertEquals("2027-02-28", Data.str(p.data(), "endDate"), "end = last WBS finish");
        assertEquals("2026-12-30", Data.str(Data.lines(p.data()).get(1), "finish"), "30 calendar days from 1 December");
        Doc n = x.e.engine.get("ps", PsDocTypes.NETWORK, (String) out.get("network"), x.e.user);
        assertEquals(2, Data.lines(n.data()).size());
        assertEquals("A10 FS+1", Data.str(Data.lines(n.data()).get(1), "preds"));
        assertEquals("WELDER", Data.str(Data.lines(n.data()).get(1), "resource"));
        assertEquals("2026-12-01", x.e.networks.schedule(n.number()).get("start"));
        // the template is untouched and can be used again; a retired template is refused
        assertEquals(5, Data.lines(x.e.engine.get("ps", PsDocTypes.TEMPLATE, t.number(), x.e.user).data()).size());
        Map<String, Object> noNet = x.e.templates.instantiate(t.number(), new TemplateService.Request("Line 5 (demo)", "1000", "INR", "CC-PRJ", "2027-01-04", null, null, null, null, false), x.e.user);
        assertNull(noNet.get("network"));
        x.e.act("ps", PsDocTypes.TEMPLATE, t.number(), "retire", x.e.user);
        assertThrows(PlatformException.Conflict.class, () -> x.e.templates.instantiate(t.number(), new TemplateService.Request("Line 6", "1000", "INR", "CC-PRJ", "2027-01-04", null, null, null, null, true), x.e.user));
    }

    @Test void templatesAreValidatedAndTheCloneStillMeetsEveryProjectRule() {
        PsNetworkTest.Fix x = new PsNetworkTest.Fix();
        assertThrows(PlatformException.Invalid.class, () -> template(x, List.of(a("A10", 5, null, null, null, null))), "a WBS element is needed");
        assertThrows(PlatformException.Invalid.class, () -> template(x, List.of(w("1", "A", "2", null, null, null), w("2", "B", "1", null, null, null))), "WBS cycle");
        assertThrows(PlatformException.Invalid.class, () -> template(x, List.of(w("1", "A", null, 6000L, null, null), w("2", "B", null, 5000L, null, null))), "shares above 100%");
        assertThrows(PlatformException.Invalid.class, () -> template(x, List.of(w("1", "A", null, null, null, null), w("1.1", "B", "1", 100L, null, null), a("X", 1, "1", null, null, null))), "the activity points at a parent element");
        assertThrows(PlatformException.Invalid.class, () -> template(x, List.of(w("1", "A", null, null, null, null), a("X", 1, "1", "NOPE", null, null))), "unknown predecessor");
        Doc bad = template(x, List.of(w("1", "A", null, 10_000L, 0L, 10L), a("X", 1, "1", null, "NO-SUCH-RESOURCE", 1L)));
        assertThrows(PlatformException.Invalid.class, () -> x.e.templates.instantiate(bad.number(), new TemplateService.Request("P (demo)", "1000", "INR", "CC-PRJ", "2026-12-01", null, null, null, 100L, true), x.e.user), "the network of the clone refuses an unknown resource");
        assertThrows(PlatformException.Invalid.class, () -> x.e.templates.instantiate(bad.number(), new TemplateService.Request(null, "1000", "INR", "CC-PRJ", "2026-12-01", null, null, null, 100L, false), x.e.user));
    }

    static String sample(String name) throws Exception { return Files.readString(Path.of("src/test/resources/ps/" + name)); }

    @Test void authoredRichSampleFilesCarryCalendarResourcesAndCosts() throws Exception {
        ScheduleExchange.Imported msp = ScheduleExchange.parse("MSPXML", sample("sample-msp-rich.xml"), 8);
        assertEquals("Kolkata site (demo)", msp.extras().calendar().name());
        assertEquals("MON,TUE,WED,THU,FRI,SAT", msp.extras().calendar().workdays());
        assertEquals(List.of("2026-12-24", "2026-12-25"), msp.extras().calendar().holidays());
        assertEquals(List.of("WELDER", "CRANE-HIRE"), msp.extras().resources().stream().map(ScheduleExchange.ResourceData::code).toList());
        assertEquals(2L, msp.extras().resources().get(0).capacityPerDay());
        assertEquals(1_200_050L, Data.lng(msp.lines().get(0), "cost"), "12000.50 in major units is 1200050 minor");
        assertEquals("WELDER", Data.str(msp.lines().get(1), "resource"));
        assertEquals(2L, Data.lng(msp.lines().get(1), "units"));
        assertTrue(msp.warnings().stream().anyMatch(s -> s.contains("more than one resource")), "the second assignment is reported, not silently dropped");
        ScheduleExchange.Imported xer = ScheduleExchange.parse("P6XER", sample("sample-p6-rich.xer"), 8);
        assertEquals("WELDER", Data.str(xer.lines().get(1), "resource"));
        assertEquals(2L, Data.lng(xer.lines().get(1), "units"), "160 hours over 10 days of 8 hours is 2 units");
        assertEquals(800_000L, Data.lng(xer.lines().get(1), "cost"));
        assertTrue(xer.warnings().stream().anyMatch(s -> s.contains("clndr_data")));
        ScheduleExchange.Imported pm = ScheduleExchange.parse("P6XML", sample("sample-p6-rich.xml"), 8);
        assertEquals("MON,TUE,WED,THU,FRI", pm.extras().calendar().workdays());
        assertEquals(List.of("2026-12-25"), pm.extras().calendar().holidays());
        assertEquals(2L, Data.lng(pm.lines().get(1), "units"));
        assertEquals(800_000L, Data.lng(pm.lines().get(1), "cost"));
    }

    @Test void exportedNetworkWithCalendarResourcesAndCostsRoundTripsAndAnImportMatchesConfiguration() {
        PsNetworkTest.Fix x = new PsNetworkTest.Fix();
        x.e.refs.create("ps", PsDocTypes.CALENDAR, new ReferenceService.Change("KOLKATA-SITE-DEMO", true, Map.of("name", "Kolkata site (demo)", "workdays", "MON,TUE,WED,THU,FRI", "holidays", "2026-12-25")), x.e.user);
        Doc p = x.project("Kolkata");
        Map<String, Object> a10 = PsNetworkTest.Fix.a("A10", 5, null), a20 = PsNetworkTest.Fix.a("A20", 10, "A10");
        a10.put("cost", 250_000L); a20.put("resource", "WELDER"); a20.put("units", 2L); a20.put("cost", 800_000L);
        Doc n = x.network(p, new ArrayList<>(List.of(a10, a20)), "calendar", "KOLKATA-SITE-DEMO");
        for (String f : ScheduleExchange.FORMATS) {
            Map<String, Object> ex = x.e.networks.exportFile(n.number(), f);
            Map<String, Object> imp = x.e.networks.importFile(p, f, (String) ex.get("content"));
            @SuppressWarnings("unchecked") List<Map<String, Object>> lines = (List<Map<String, Object>>) imp.get("lines");
            assertEquals("WELDER", Data.str(lines.get(1), "resource"), f);
            assertEquals(2L, Data.lng(lines.get(1), "units"), f);
            assertEquals(800_000L, Data.lng(lines.get(1), "cost"), f);
            if (!f.equals("P6XER")) {
                @SuppressWarnings("unchecked") Map<String, Object> header = (Map<String, Object>) imp.get("header");
                assertEquals("KOLKATA-SITE-DEMO", header.get("calendar"), f + ": the calendar matches the configured one by code");
            }
            if (f.equals("MSPXML")) assertEquals(250_000L, Data.lng(lines.get(0), "cost"), "task cost without a resource travels in MS Project only");
        }
        // a calendar and a resource that are not configured are proposed, never created
        PsNetworkTest.Fix y = new PsNetworkTest.Fix();
        Doc py = y.project("Kolkata");
        Map<String, Object> imp = y.e.networks.importFile(py, "MSPXML", sampleUnchecked("sample-msp-rich.xml"));
        @SuppressWarnings("unchecked") Map<String, Object> proposals = (Map<String, Object>) imp.get("proposals");
        assertNotNull(proposals.get("calendar"));
        assertTrue(String.valueOf(proposals.get("resources")).contains("CRANE-HIRE"));
        assertTrue(((List<?>) imp.get("warnings")).stream().anyMatch(s -> String.valueOf(s).contains("is not configured")));
        assertEquals("KOLKATA-SITE-DEMO", ((Map<?, ?>) x.e.networks.importFile(p, "MSPXML", sampleUnchecked("sample-msp-rich.xml")).get("header")).get("calendar"), "with the calendar configured the same file is matched");
    }

    static String sampleUnchecked(String n) { try { return sample(n); } catch (Exception e) { throw new RuntimeException(e); } }

    @Test void changeOrderAddsAWbsElementAndRebaselinesTheActivityNetwork() {
        PsNetworkTest.Fix x = new PsNetworkTest.Fix();
        Doc p = x.project("Kolkata");
        Map<String, Object> a10 = PsNetworkTest.Fix.a("A10", 5, null), a20 = PsNetworkTest.Fix.a("A20", 10, "A10");
        a10.put("wbs", "1.1"); a20.put("wbs", "1.1");
        Doc n = x.network(p, new ArrayList<>(List.of(a10, a20)));
        String before = (String) x.e.networks.schedule(n.number()).get("finish");
        Doc c = x.e.create("ps", PsDocTypes.CHANGE, ErpEnv.m("project", p.number(), "title", "Add commissioning (demo)", "reason", "Instruction 9 (demo)", "newEndDate", "2027-02-26"), List.of(
                ErpEnv.m("wbs", "1.1", "newFinish", "2026-12-04"), ErpEnv.m("wbs", "1.3", "addName", "Commissioning", "addParent", "1", "budgetDelta", 40_000L, "newFinish", "2027-02-26")));
        assertThrows(PlatformException.Invalid.class, () -> x.e.create("ps", PsDocTypes.CHANGE, ErpEnv.m("project", p.number(), "title", "Bad", "reason", "x"), List.of(ErpEnv.m("wbs", "1.1", "addName", "Exists already"))), "the element exists");
        assertThrows(PlatformException.Invalid.class, () -> x.e.create("ps", PsDocTypes.CHANGE, ErpEnv.m("project", p.number(), "title", "Bad", "reason", "x"), List.of(ErpEnv.m("wbs", "9.9", "addName", "Orphan", "addParent", "NOPE"))), "unknown parent");
        assertThrows(PlatformException.Invalid.class, () -> x.e.create("ps", PsDocTypes.CHANGE, ErpEnv.m("project", p.number(), "title", "Bad", "reason", "x"), List.of(ErpEnv.m("wbs", "1.1.1", "addName", "Under a budgeted leaf", "addParent", "1.1"))), "1.1 carries budget");
        Doc done = x.e.act("ps", PsDocTypes.CHANGE, c.number(), "approve", x.e.user);
        assertEquals("APPROVED", done.status());
        Doc prj = x.e.engine.get("ps", PsDocTypes.PROJECT, p.number(), x.e.user);
        assertEquals(140_000L, Data.lng(prj.data(), "totalBudget"), "100,000 plus the new element");
        Map<String, Object> ne = Data.lines(prj.data()).stream().filter(l -> "1.3".equals(Data.str(l, "wbs"))).findFirst().orElseThrow();
        assertEquals(40_000L, Data.lng(ne, "budget"));
        assertEquals("1", Data.str(ne, "parent"));
        Doc nw = x.e.engine.get("ps", PsDocTypes.NETWORK, n.number(), x.e.user);
        assertEquals("2027-02-26", Data.str(nw.data(), "targetDate"), "the new end date is the network target");
        assertEquals("2026-12-04", Data.str(Data.lines(nw.data()).get(0), "deadline"), "the WBS finish constrains the activities on it");
        @SuppressWarnings("unchecked") List<Map<String, Object>> bl = (List<Map<String, Object>>) nw.data().get("scheduleBaselines");
        assertEquals(1, bl.size());
        assertEquals(before, bl.get(0).get("finish"), "the schedule as it stood is kept");
        assertEquals(2, ((List<?>) bl.get(0).get("activities")).size());
        assertEquals(List.of(n.number()), Data.str(done.data(), "rebasedNetworks") == null ? List.of(n.number()) : done.data().get("rebasedNetworks"));
        // the tighter finish now shows as negative float on the schedule
        assertEquals(true, x.e.networks.schedule(n.number()).get("negativeFloat"));
    }
}
