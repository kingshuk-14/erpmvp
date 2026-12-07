package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.service.NetworkScheduler;
import com.alphaxine.alphavyne.ps.internal.service.NetworkScheduler.Act;
import com.alphaxine.alphavyne.ps.internal.service.NetworkScheduler.Link;
import com.alphaxine.alphavyne.ps.internal.service.NetworkScheduler.Schedule;
import com.alphaxine.alphavyne.ps.internal.service.ScheduleExchange;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Activity network, critical path, schedule risk, resource loading and levelling, schedule exchange (PS-001, PS-005, PS-008, PS-009) over the real services with in-memory stores. 2026-11-23 is a Monday. */
class PsNetworkTest {
    static Act act(String id, int d, Link... preds) { return new Act(id, d, d, d, null, null, List.of(preds)); }

    static Act act(String id, int o, int d, int p, Link... preds) { return new Act(id, d, o, p, null, null, List.of(preds)); }

    static Link fs(String p) { return new Link(p, "FS", 0); }

    static int idx(Schedule s, String id) { for (int i = 0; i < s.acts.size(); i++) if (s.acts.get(i).id().equals(id)) return i; throw new IllegalArgumentException(id); }

    // ---- the arithmetic ---------------------------------------------------------------------------------------------------------------------

    @Test void forwardAndBackwardPassGiveFloatAndCriticalPath() {
        Schedule s = NetworkScheduler.schedule(List.of(act("A", 3), act("B", 2, fs("A")), act("C", 4, fs("A")), act("D", 2, fs("B"), fs("C"))), null, null);
        assertEquals(9, s.finish);
        assertEquals(3, s.es[idx(s, "B")]); assertEquals(7, s.es[idx(s, "D")]);
        assertEquals(2, s.tf[idx(s, "B")]); assertEquals(2, s.ff[idx(s, "B")]);
        assertEquals(0, s.tf[idx(s, "C")]);
        assertTrue(s.critical(idx(s, "A")) && s.critical(idx(s, "C")) && s.critical(idx(s, "D")) && !s.critical(idx(s, "B")));
        assertEquals(List.of("A", "C", "D"), NetworkScheduler.criticalChain(s));
    }

    @Test void allFourRelationshipTypesWithLagsAndLeads() {
        Schedule s = NetworkScheduler.schedule(List.of(act("A", 5), act("B", 3, new Link("A", "SS", 2)), act("C", 2, new Link("A", "FF", 1)), act("D", 4, new Link("A", "SF", 3)), act("E", 1, new Link("A", "FS", -1)), act("F", 2, new Link("A", "FS", 3))), null, null);
        assertEquals(2, s.es[idx(s, "B")]); assertEquals(5, s.ef[idx(s, "B")]);          // SS+2
        assertEquals(4, s.es[idx(s, "C")]); assertEquals(6, s.ef[idx(s, "C")]);          // FF+1: finish at least one day after A finishes
        assertEquals(0, s.es[idx(s, "D")]); assertEquals(4, s.ef[idx(s, "D")]);          // SF+3: finish at least 3 after A starts (4 >= 3, start clamped at 0)
        assertEquals(4, s.es[idx(s, "E")]);                                              // FS-1: a lead of one day
        assertEquals(8, s.es[idx(s, "F")]);                                              // FS+3
        assertEquals(10, s.finish);
    }

    @Test void aLoopIsRefusedAndNamed() {
        NetworkScheduler.Cyclic c = assertThrows(NetworkScheduler.Cyclic.class, () -> NetworkScheduler.schedule(List.of(act("A", 1, fs("C")), act("B", 1, fs("A")), act("C", 1, fs("B")), act("D", 1)), null, null));
        assertEquals(3, c.members.size()); assertTrue(c.members.containsAll(List.of("A", "B", "C")));
    }

    @Test void targetEarlierThanThePlanGivesNegativeFloat() {
        Schedule s = NetworkScheduler.schedule(List.of(act("A", 3), act("B", 4, fs("A"))), null, 5);
        assertEquals(-2, s.tf[idx(s, "A")]); assertEquals(-2, s.tf[idx(s, "B")]);
        assertTrue(s.critical(0));
    }

    @Test void calendarSkipsWeekendsAndHolidays() {
        LocalDate mon = LocalDate.parse("2026-11-23");
        NetworkScheduler.Cal std = NetworkScheduler.Cal.standard(mon);
        assertEquals(LocalDate.parse("2026-11-27"), std.finishDate(0, 5));
        assertEquals(LocalDate.parse("2026-11-30"), std.finishDate(0, 6));
        NetworkScheduler.Cal hol = new NetworkScheduler.Cal(mon, java.util.EnumSet.range(java.time.DayOfWeek.MONDAY, java.time.DayOfWeek.FRIDAY), java.util.Set.of(LocalDate.parse("2026-11-26")));
        assertEquals(LocalDate.parse("2026-11-30"), hol.finishDate(0, 5));
        NetworkScheduler.Cal six = new NetworkScheduler.Cal(mon, java.util.EnumSet.range(java.time.DayOfWeek.MONDAY, java.time.DayOfWeek.SATURDAY), java.util.Set.of());
        assertEquals(LocalDate.parse("2026-11-28"), six.finishDate(0, 6));
        assertEquals(0, new NetworkScheduler.Cal(LocalDate.parse("2026-11-21"), java.util.EnumSet.range(java.time.DayOfWeek.MONDAY, java.time.DayOfWeek.FRIDAY), java.util.Set.of()).countBefore(LocalDate.parse("2026-11-23")), "a start on a Saturday begins on Monday");
        assertEquals(3, std.countBefore(LocalDate.parse("2026-11-26")));
    }

    // ---- document level ------------------------------------------------------------------------------------------------------------------------

    static final class Fix {
        final PsProjectToProfitTest.Fix f = new PsProjectToProfitTest.Fix();
        final ErpEnv e = f.e;

        Fix() {
            e.refs.create("ps", PsDocTypes.RESOURCE, new ReferenceService.Change("WELDER", true, Map.of("name", "Welding crew (demo)", "capacityPerDay", 2L)), e.user);
        }

        Doc project(String site) {
            Map<String, Object> h = ErpEnv.m("name", "Plant extension " + site + " (demo)", "companyCode", "1000", "startDate", "2026-11-23", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ", "site", site, "customer", f.customer);
            Doc p = e.create("ps", PsDocTypes.PROJECT, h, List.of(PsProjectToProfitTest.Fix.w("1", "Works", null, null, null, null), PsProjectToProfitTest.Fix.w("1.1", "Fabrication", "1", 100_000L, null, null)));
            return e.act("ps", PsDocTypes.PROJECT, p.number(), "release", e.user);
        }

        static Map<String, Object> a(String id, int days, String preds) {
            Map<String, Object> m = ErpEnv.m("id", id, "name", "Activity " + id + " (demo)", "duration", (long) days);
            if (preds != null) m.put("preds", preds);
            return m;
        }

        Doc network(Doc project, List<Map<String, Object>> lines, Object... header) {
            Map<String, Object> h = ErpEnv.m("project", project.number(), "name", "Network of " + project.number(), "companyCode", "1000");
            for (int i = 0; i + 1 < header.length; i += 2) h.put((String) header[i], header[i + 1]);
            return e.create("ps", PsDocTypes.NETWORK, h, lines);
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> row(Map<String, Object> r, String id) { return ((List<Map<String, Object>>) r.get("rows")).stream().filter(x -> id.equals(x.get("id"))).findFirst().orElseThrow(); }

    @Test void scheduleOfAStoredNetworkWithDatesFloatAndCriticalPath() {
        Fix x = new Fix();
        Doc p = x.project("Kolkata");
        Doc n = x.network(p, List.of(Fix.a("A10", 5, null), Fix.a("A20", 10, "A10"), Fix.a("A30", 8, "A10 SS+2"), Fix.a("A40", 6, "A20, A30"), Fix.a("A50", 3, "A40 FS+1"), Fix.a("A60", 0, "A50")));
        Map<String, Object> r = x.e.networks.schedule(n.number());
        assertEquals("2026-11-23", r.get("start")); assertEquals("2026-12-25", r.get("finish")); assertEquals(25L, r.get("durationDays"));
        assertEquals(List.of("A10", "A20", "A40", "A50", "A60"), r.get("criticalPath"));
        Map<String, Object> a30 = row(r, "A30");
        assertEquals("2026-11-25", a30.get("earlyStart")); assertEquals(5L, a30.get("totalFloat")); assertEquals(5L, a30.get("freeFloat")); assertEquals(false, a30.get("critical"));
        assertEquals("2026-12-04", row(r, "A30").get("earlyFinish"), "8 working days from Wed 25 Nov");
        assertEquals("2026-12-25", row(r, "A60").get("earlyFinish"), "the closing milestone is dated the day its predecessor finishes");
        assertEquals(5L, r.get("criticalActivities"));
        assertEquals(false, r.get("negativeFloat"));
    }

    @Test void holidayCalendarAndTargetDateAndConstraints() {
        Fix x = new Fix();
        x.e.refs.create("ps", PsDocTypes.CALENDAR, new ReferenceService.Change("KOL", true, Map.of("name", "Kolkata site (demo)", "workdays", "MON,TUE,WED,THU,FRI", "holidays", "2026-11-26, 2026-12-25")), x.e.user);
        Doc p = x.project("Kolkata");
        Map<String, Object> late = Fix.a("B", 2, "A");
        late.put("notBefore", "2026-12-07");
        Doc n = x.network(p, List.of(Fix.a("A", 5, null), late), "calendar", "KOL", "targetDate", "2026-11-30");
        Map<String, Object> r = x.e.networks.schedule(n.number());
        assertEquals("2026-11-30", row(r, "A").get("earlyFinish"), "26 Nov is a holiday");
        assertEquals("2026-12-07", row(r, "B").get("earlyStart"), "start no earlier than");
        assertEquals("2026-12-08", r.get("finish"));
        assertEquals(true, r.get("negativeFloat"), "the target of 30 Nov is missed");
        assertTrue(((Number) row(r, "A").get("totalFloat")).longValue() < 0);
    }

    @Test void saveRefusesBadLogic() {
        Fix x = new Fix();
        Doc p = x.project("Kolkata");
        List<Map<String, Object>> two = List.of(Fix.a("A", 2, "B"), Fix.a("B", 2, "A"));
        assertThrows(PlatformException.Invalid.class, () -> x.network(p, two), "loop");
        assertThrows(PlatformException.Invalid.class, () -> x.network(p, List.of(Fix.a("A", 2, "Z"))), "unknown predecessor");
        assertThrows(PlatformException.Invalid.class, () -> x.network(p, List.of(Fix.a("A", 2, "A"))), "self predecessor");
        assertThrows(PlatformException.Invalid.class, () -> x.network(p, List.of(Fix.a("A", 2, null), Fix.a("B", 2, "A XX"))), "bad type");
        assertThrows(PlatformException.Invalid.class, () -> x.network(p, List.of(Fix.a("A", 2, null), Fix.a("A", 3, null))), "duplicate id");
        assertThrows(PlatformException.Invalid.class, () -> x.network(p, List.of(Fix.a("A", -1, null))), "negative duration");
        Map<String, Object> w = Fix.a("A", 2, null); w.put("wbs", "1");
        assertThrows(PlatformException.Invalid.class, () -> x.network(p, List.of(w)), "WBS must be a leaf");
        Map<String, Object> r = Fix.a("A", 2, null); r.put("resource", "NOBODY"); r.put("units", 1L);
        assertThrows(PlatformException.Invalid.class, () -> x.network(p, List.of(r)), "unknown resource");
        Map<String, Object> big = Fix.a("A", 2, null); big.put("resource", "WELDER"); big.put("units", 3L);
        assertThrows(PlatformException.Invalid.class, () -> x.network(p, List.of(big)), "needs more than the resource has");
        Map<String, Object> o = Fix.a("A", 2, null); o.put("optimistic", 3L);
        assertThrows(PlatformException.Invalid.class, () -> x.network(p, List.of(o)), "optimistic above the duration");
        assertThrows(PlatformException.Invalid.class, () -> x.network(p, List.of(Fix.a("A", 2, null)), "calendar", "NOPE"), "unknown calendar");
        Map<String, Object> ok = Fix.a("A", 2, null); ok.put("wbs", "1.1");
        assertEquals("ACTIVE", x.network(p, List.of(ok)).status());
    }

    // ---- schedule risk ------------------------------------------------------------------------------------------------------------------------------

    @Test void simulationIsSeededAndCertainWhenThereIsNoUncertainty() {
        List<Act> certain = List.of(act("A", 3), act("B", 4, fs("A")));
        NetworkScheduler.Simulation s = NetworkScheduler.simulate(certain, 200, 7L);
        assertEquals(7, s.percentile(10)); assertEquals(7, s.percentile(90)); assertEquals(1.0, s.confidence(7)); assertEquals(0.0, s.confidence(6));
        List<Act> risky = List.of(act("A", 2, 3, 6), act("B", 3, 4, 9, fs("A")), act("C", 2, 4, 5, fs("A")), act("D", 1, 2, 3, fs("B"), fs("C")));
        NetworkScheduler.Simulation r1 = NetworkScheduler.simulate(risky, 2000, 42L), r2 = NetworkScheduler.simulate(risky, 2000, 42L), r3 = NetworkScheduler.simulate(risky, 2000, 43L);
        assertTrue(java.util.Arrays.equals(r1.finishes(), r2.finishes()), "same seed, same runs");
        assertFalse(java.util.Arrays.equals(r1.finishes(), r3.finishes()), "another seed, other runs");
        assertTrue(r1.percentile(10) <= r1.percentile(50) && r1.percentile(50) <= r1.percentile(80) && r1.percentile(80) <= r1.percentile(90));
        assertTrue(r1.percentile(10) >= 2 + 3 + 1 - 1 && r1.percentile(90) <= 6 + 9 + 3, "inside the best and worst case");
        assertTrue(r1.confidence(10) <= r1.confidence(12) && r1.confidence(12) <= r1.confidence(18));
        assertEquals(1.0, r1.confidence(18), "the worst case path is 6 + 9 + 3 = 18");
        assertTrue(r1.criticalityShare()[0] > 0.999999 && r1.criticalityShare()[3] > 0.999999);
        assertTrue(r1.criticalityShare()[1] > 0.0 && r1.criticalityShare()[1] < 1.0);
        assertEquals(r1.criticalityShare()[1] + r1.criticalityShare()[2] >= 1.0 - 1e-9, true, "at least one of the parallel branches is critical in every run");
    }

    @Test void riskReportGivesPercentilesConfidenceAndCriticality() {
        Fix x = new Fix();
        Doc p = x.project("Kolkata");
        Map<String, Object> b = Fix.a("B", 4, "A"); b.put("optimistic", 3L); b.put("pessimistic", 9L);
        Doc n = x.network(p, List.of(Fix.a("A", 3, null), b, Fix.a("C", 5, "A")), "targetDate", "2026-12-04");
        Map<String, Object> r = x.e.networks.risk(n.number(), 1000, 11L, null);
        assertEquals(1000L, r.get("iterations")); assertEquals(11L, r.get("seed"));
        assertEquals("2026-12-02", r.get("deterministicFinish"), "3 + 5 = 8 working days from Mon 23 Nov");
        @SuppressWarnings("unchecked") List<Map<String, Object>> pc = (List<Map<String, Object>>) r.get("percentiles");
        assertEquals(5, pc.size());
        long c = ((Number) r.get("confidenceBp")).longValue();
        assertTrue(c > 0 && c <= 10000);
        Map<String, Object> again = x.e.networks.risk(n.number(), 1000, 11L, "2026-12-04");
        assertEquals(r.get("percentiles"), again.get("percentiles"));
        assertEquals(r.get("histogram"), again.get("histogram"));
        assertThrows(PlatformException.Invalid.class, () -> x.e.networks.risk(n.number(), 5, null, null));
        assertThrows(PlatformException.Invalid.class, () -> x.e.networks.risk(n.number(), 1_000_000, null, null));
    }

    // ---- resources ---------------------------------------------------------------------------------------------------------------------------------------

    static Map<String, Object> welding(String id, int days, String preds, long units) {
        Map<String, Object> m = Fix.a(id, days, preds);
        m.put("resource", "WELDER"); m.put("units", units);
        return m;
    }

    @Test void loadingAcrossProjectsAndSitesAndLevelling() {
        Fix x = new Fix();
        Doc kol = x.project("Kolkata"), pune = x.project("Pune");
        Doc n1 = x.network(kol, List.of(welding("K1", 5, null, 2), Fix.a("K2", 3, "K1")));
        Doc n2 = x.network(pune, List.of(welding("P1", 5, null, 2), welding("P2", 2, "P1", 1)));
        var models = List.of(x.e.networks.load(n1), x.e.networks.load(n2));
        @SuppressWarnings("unchecked") Map<String, Object> w = (Map<String, Object>) ((List<?>) x.e.resources.loading(models, null, null, null).get("resources")).get(0);
        assertEquals("WELDER", w.get("resource")); assertEquals(2L, w.get("capacityPerDay")); assertEquals(4L, w.get("peakUnits")); assertEquals(5L, w.get("overloadedDays"), "both crews weld Mon 23 to Fri 27 Nov");
        @SuppressWarnings("unchecked") Map<String, Long> bySite = (Map<String, Long>) w.get("unitDaysBySite");
        assertEquals(10L + 0L, bySite.get("Kolkata")); assertEquals(12L, bySite.get("Pune"));
        // levelling
        var fresh = List.of(x.e.networks.load(n1, false), x.e.networks.load(n2, false));
        Map<String, Object> plan = x.e.resources.level(fresh, null);
        @SuppressWarnings("unchecked") Map<String, Object> after = (Map<String, Object>) ((List<?>) ((Map<String, Object>) plan.get("after")).get("resources")).get(0);
        assertEquals(0L, after.get("overloadedDays")); assertTrue(((Number) after.get("peakUnits")).longValue() <= 2);
        @SuppressWarnings("unchecked") List<Map<String, Object>> nets = (List<Map<String, Object>>) plan.get("networks");
        Map<String, Object> pn = nets.stream().filter(n -> n2.number().equals(n.get("network"))).findFirst().orElseThrow(), kn = nets.stream().filter(n -> n1.number().equals(n.get("network"))).findFirst().orElseThrow();
        assertEquals(0L, kn.get("extendsByDays"), "equal priority: the first network keeps its dates");
        assertEquals(5L, pn.get("extendsByDays"), "the second crew waits five working days");
        // priority: the Kolkata K2 is after K1; P1 is delayed behind K1 and P2 follows
        @SuppressWarnings("unchecked") List<Map<String, Object>> acts = (List<Map<String, Object>>) plan.get("activities");
        Map<String, Object> p1 = acts.stream().filter(a -> "P1".equals(a.get("id"))).findFirst().orElseThrow();
        assertEquals("2026-11-23", p1.get("plannedStart")); assertEquals("2026-11-30", p1.get("levelledStart")); assertEquals(5L, p1.get("delayDays"));
        // apply through the document API, then the loading report shows no overload and the schedule follows
        List<Map<String, Object>> lines = x.e.resources.appliedLines(plan, n2.number(), Data.lines(n2.data()));
        Map<String, Object> header = new java.util.LinkedHashMap<>(n2.data()); header.remove("lines");
        Doc updated = x.e.engine.update("ps", PsDocTypes.NETWORK, n2.number(), header, lines, n2.version(), x.e.user);
        assertEquals("2026-11-30", Data.lines(updated.data()).get(0).get("levelledStart"));
        var live = List.of(x.e.networks.load(n1), x.e.networks.load(updated));
        @SuppressWarnings("unchecked") Map<String, Object> w2 = (Map<String, Object>) ((List<?>) x.e.resources.loading(live, null, null, null).get("resources")).get(0);
        assertEquals(0L, w2.get("overloadedDays")); assertEquals(2L, w2.get("peakUnits"));
        assertEquals("2026-12-08", x.e.networks.schedule(n2.number()).get("finish"), "P1 30 Nov to 4 Dec, then P2 on 7 and 8 Dec");
    }

    // ---- exchange ------------------------------------------------------------------------------------------------------------------------------------------

    static String sample(String name) throws Exception { return Files.readString(Path.of("src/test/resources/ps/" + name)); }

    static void checkSample(ScheduleExchange.Imported i) {
        assertEquals(6, i.lines().size());
        Map<String, Object> a30 = i.lines().get(2), a50 = i.lines().get(4), a60 = i.lines().get(5);
        assertEquals("A30", a30.get("id")); assertEquals(8L, a30.get("duration")); assertEquals("A10 SS+2", a30.get("preds"));
        assertEquals("A40 FS+1", a50.get("preds")); assertEquals(0L, a60.get("duration"));
        assertEquals("A20 FS, A30 FS", i.lines().get(3).get("preds"));
        assertEquals(10L, i.lines().get(1).get("duration"));
    }

    @Test void sampleFilesImportToTheSameNetworkAndScheduleAlike() throws Exception {
        ScheduleExchange.Imported msp = ScheduleExchange.parse("MSPXML", sample("sample-msp.xml"), 8), xer = ScheduleExchange.parse("P6XER", sample("sample-p6.xer"), 8), pm = ScheduleExchange.parse("P6XML", sample("sample-p6.xml"), 8);
        checkSample(msp); checkSample(xer); checkSample(pm);
        assertEquals("Plant fit-out (demo)", msp.name());
        for (ScheduleExchange.Imported i : List.of(msp, xer, pm)) {
            List<Act> acts = new ArrayList<>();
            for (Map<String, Object> l : i.lines()) {
                List<Link> links = new ArrayList<>();
                for (var p : com.alphaxine.alphavyne.ps.internal.service.NetworkService.parsePreds(Data.str(l, "preds"), null)) links.add(new Link(p.id(), p.type(), p.lag()));
                acts.add(act(Data.str(l, "id"), (int) Data.lng(l, "duration"), links.toArray(new Link[0])));
            }
            Schedule s = NetworkScheduler.schedule(acts, null, null);
            assertEquals(25, s.finish);
            assertEquals(List.of("A10", "A20", "A40", "A50", "A60"), NetworkScheduler.criticalChain(s));
        }
    }

    @Test void exportThenImportRoundTripsInEveryFormat() {
        List<Map<String, Object>> lines = new ArrayList<>(List.of(Fix.a("A10", 5, null), Fix.a("A20", 10, "A10 FS+2"), Fix.a("A30", 8, "A10 SS+2, A20 FF-1"), Fix.a("A40", 0, "A30 SF")));
        lines.get(1).put("notBefore", "2026-12-01"); lines.get(1).put("deadline", "2027-01-15");
        for (String f : ScheduleExchange.FORMATS) {
            String file = ScheduleExchange.export(f, "Round trip (demo)", lines, 8);
            ScheduleExchange.Imported back = ScheduleExchange.parse(f, file, 8);
            assertEquals(4, back.lines().size(), f);
            for (int i = 0; i < 4; i++) {
                assertEquals(lines.get(i).get("id"), back.lines().get(i).get("id"), f);
                assertEquals(Data.lng(lines.get(i), "duration"), Data.lng(back.lines().get(i), "duration"), f);
                assertEquals(norm(Data.str(lines.get(i), "preds")), norm(Data.str(back.lines().get(i), "preds")), f + " " + i);
                assertEquals(Data.str(lines.get(i), "notBefore"), Data.str(back.lines().get(i), "notBefore"), f);
                assertEquals(Data.str(lines.get(i), "deadline"), Data.str(back.lines().get(i), "deadline"), f);
            }
        }
    }

    static String norm(String preds) {
        if (preds == null) return "";
        List<String> out = new ArrayList<>();
        for (var p : com.alphaxine.alphavyne.ps.internal.service.NetworkService.parsePreds(preds, null)) out.add(p.id() + " " + p.type() + p.lag());
        return String.join(",", out);
    }

    @Test void hostileOrBrokenFilesAreRefused() {
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE p [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><Project><Name>&x;</Name><Tasks/></Project>";
        assertThrows(PlatformException.Invalid.class, () -> ScheduleExchange.parse("MSPXML", xxe, 8));
        assertThrows(PlatformException.Invalid.class, () -> ScheduleExchange.parse("MSPXML", "<Project><Tasks><Task><UID>1</UID><Duration>5 days</Duration></Task></Tasks></Project>", 8));
        assertThrows(PlatformException.Invalid.class, () -> ScheduleExchange.parse("MSPXML", "<Other/>", 8));
        assertThrows(PlatformException.Invalid.class, () -> ScheduleExchange.parse("P6XER", "not an xer file", 8));
        assertThrows(PlatformException.Invalid.class, () -> ScheduleExchange.parse("DOCX", "x", 8));
        assertThrows(PlatformException.Invalid.class, () -> ScheduleExchange.parse("MSPXML", "  ", 8));
    }

    @Test void importCreatesANetworkAndDropsLinksToUnknownWbs() throws Exception {
        Fix x = new Fix();
        Doc p = x.project("Kolkata");
        String msp = sample("sample-msp.xml").replace("<Summary>0</Summary><Milestone>0</Milestone><Duration>PT40H0M0S</Duration>", "<Summary>0</Summary><Milestone>0</Milestone><Text1>9.9</Text1><Duration>PT40H0M0S</Duration>");
        Map<String, Object> parsed = x.e.networks.importFile(p, "MSPXML", msp);
        @SuppressWarnings("unchecked") List<String> warn = (List<String>) parsed.get("warnings");
        assertTrue(warn.stream().anyMatch(w -> w.contains("9.9")), "unknown WBS is reported");
        @SuppressWarnings("unchecked") Doc d = x.e.create("ps", PsDocTypes.NETWORK, (Map<String, Object>) parsed.get("header"), (List<Map<String, Object>>) parsed.get("lines"));
        assertEquals("2026-12-25", x.e.networks.schedule(d.number()).get("finish"));
        Map<String, Object> out = x.e.networks.exportFile(d.number(), "P6XER");
        assertTrue(out.get("content").toString().startsWith("ERMHDR")); assertEquals(d.number() + ".xer", out.get("filename"));
    }

}
