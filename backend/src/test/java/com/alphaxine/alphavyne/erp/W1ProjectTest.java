package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsA1Types;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW1;
import com.alphaxine.alphavyne.ps.internal.config.PsA1Config;
import com.alphaxine.alphavyne.ps.internal.migration.PsImporters;
import com.alphaxine.alphavyne.ps.internal.service.PsW1Service;
import com.alphaxine.alphavyne.ps.internal.service.WipService;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Gap wave 1 Project System over the real services (in-memory stores): PS-013 budget by fiscal year, PS-056 Microsoft Project export, PS-053 WIP report and project access, PS-052 importers. */
class W1ProjectTest {
    static final class Fix {
        final W1Env e = W1Env.inMemory();
        final PsW1Service w1;

        Fix() {
            e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-PRJ", true, Map.of("name", "Projects", "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
            w1 = new PsW1Service(e.p.records(), e.p.config());
        }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        Doc project() {
            Map<String, Object> h = m("name", "Rollout (demo)", "companyCode", "1000", "startDate", "2026-11-02", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ", "manager", "pm.one");
            Doc p = e.create("ps", PsDocTypes.PROJECT, h, List.of(m("wbs", "1", "name", "Phase"), m("wbs", "1.1", "name", "Build", "parent", "1", "budget", 100_000L, "start", "2026-11-02", "finish", "2026-11-13"), m("wbs", "1.2", "name", "Test", "parent", "1", "budget", 50_000L)));
            return e.engine.transition("ps", PsDocTypes.PROJECT, p.number(), "release", Map.of(), e.user);
        }

        void book(Doc p, String w, String date, long amt) {
            e.engine.create("ps", PsDocTypes.COST, m("project", p.number(), "wbs", w, "companyCode", "1000", "postingDate", date, "amount", amt, "currency", "INR", "costElement", "Subcontract"), List.of(), e.user);
        }

        int n; void year(Doc p, String w, long fy, long amt) { e.refs.create("ps", PsW1.BUDGET_YEAR, new Change("BY" + (++n), true, m("project", p.number(), "wbs", w, "fiscalYear", fy, "amount", amt)), e.user); }
    }

    static ImportContext cx(W1Env e, Map<String, String> legacy) {
        return new ImportContext() {
            public Principal user() { return e.user; }
            public long batchId() { return 3; }
            public boolean dryRun() { return false; }
            public Optional<String> resolve(String importer, String key) { return Optional.ofNullable(legacy.get(importer + ":" + key)); }
        };
    }

    static Map<String, String> s(String... kv) { Map<String, String> m = new LinkedHashMap<>(); for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]); return m; }

    @Test void budgetByFiscalYearSplitsTheBudgetAndTheCostAndRefusesMoreThanTheElementBudget() {
        Fix f = new Fix();
        Doc p = f.project();
        assertThrows(PlatformException.Invalid.class, () -> f.w1.budgetByYear(p.number()), "off by default");
        f.cfg(PsW1.CFG_BUDGET_YEARS, true);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.w1.budgetByYear(p.number())).getMessage().contains("starts"), "the start month has to be set first");
        f.cfg(PsW1.CFG_FY_START_MONTH, 4L);
        f.year(p, "1.1", 2026, 60_000L);
        f.year(p, "1.1", 2027, 30_000L);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.year(p, "1.1", 2028, 20_000L)).getMessage().contains("above its budget"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.year(p, "1.1", 2026, 1_000L)).getMessage().contains("already has a budget"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.year(p, "1", 2026, 1_000L)).getMessage().contains("not a leaf"));
        f.book(p, "1.1", "2026-11-20", 65_000L);   // FY 2026-27 (April start): over its 60,000
        f.book(p, "1.1", "2027-05-10", 10_000L);   // FY 2027-28
        @SuppressWarnings("unchecked") Map<String, Object> r = f.w1.budgetByYear(p.number());
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
        @SuppressWarnings("unchecked") List<Map<String, Object>> years = (List<Map<String, Object>>) rows.get(0).get("years");
        assertEquals("1.1", rows.get(0).get("wbs")); assertEquals(90_000L, rows.get(0).get("assignedToYears")); assertEquals(10_000L, rows.get(0).get("notAssignedToAYear"));
        assertEquals("2026-27", years.get(0).get("label")); assertEquals(-5_000L, years.get(0).get("available")); assertEquals(true, years.get(0).get("overBudget"));
        assertEquals(20_000L, years.get(1).get("available")); assertEquals(1L, r.get("yearsOverBudget"));
        assertEquals(150_000L, r.get("totalBudget"));
    }

    @Test void theProjectStructureExportsAsMicrosoftProjectXmlWithWorkingDaysAndTheWbsElement() {
        Fix f = new Fix();
        Doc p = f.project();
        Map<String, Object> x = f.w1.mspExport(p.number());
        String xml = (String) x.get("content");
        assertEquals(2L, x.get("tasks"));
        assertTrue(xml.contains("<Text1>1.1</Text1>") && xml.contains("<Name>Build</Name>"), xml);
        assertTrue(xml.contains("PT80H0M0S"), "2026-11-02 to 2026-11-13 is ten working days of eight hours: " + xml);
        assertEquals(p.number() + ".xml", x.get("filename"));
        // the exported file reads back through the existing schedule import
        var back = com.alphaxine.alphavyne.ps.internal.service.ScheduleExchange.parse("MSPXML", xml, 8);
        assertEquals(2, back.lines().size());
        assertEquals("1.1", Data.str(back.lines().get(0), "wbs"));
    }

    @Test void theWipReportOmitsProjectsThePersonMayNotSeeOnlyWhenAccessByProjectIsOn() {
        Fix f = new Fix();
        Doc p = f.project();
        WipService wip = new WipService(f.e.p.records(), (prefix, from, to) -> List.of(), null, null, f.e.p.config());
        wip.restrictBy(f.e.psAccess);
        Set<String> perms = new HashSet<>(f.e.user.permissions()); perms.remove(PsA1Types.P_ACCESS_ALL);
        Principal outsider = new Principal("u-x", "outsider", "Outsider", perms, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
        // the report needs labour and billing collaborators of the real environment; use the one the environment built
        f.e.wip.restrictBy(f.e.psAccess);
        assertEquals(1, ((List<?>) f.e.wip.report("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null, outsider).get("projects")).size(), "off: every project is in the report");
        f.cfg(PsA1Config.ACCESS_BY_PROJECT, true);
        assertEquals(0, ((List<?>) f.e.wip.report("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null, outsider).get("projects")).size(), "on: the outsider's report has no project");
        assertThrows(PlatformException.NotFound.class, () -> f.e.wip.report("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), p.number(), outsider), "asking for it by number fails closed");
        assertEquals(1, ((List<?>) f.e.wip.report("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null, f.e.user).get("projects")).size(), "access_all sees it");
    }

    @Test void projectAndBudgetImportersCreateThroughTheDocumentEngine() {
        Fix f = new Fix();
        var md = f.e.p.md();
        var pi = new PsImporters.ProjectImporter(f.e.engine, f.e.p.org(), md);
        var bi = new PsImporters.BudgetImporter(f.e.engine, f.e.p.records(), md);
        var cx = cx(f.e, Map.of());
        var r1 = new ImportRow(1, s("projectKey", "LEG-1", "name", "Legacy rollout", "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "costCentre", "CC-PRJ", "wbs", "1", "wbsName", "Phase"));
        var r2 = new ImportRow(2, s("projectKey", "LEG-1", "wbs", "1.1", "wbsName", "Build", "parent", "1", "budget", "1000.00"));
        var dup = new ImportRow(3, s("projectKey", "LEG-1", "wbs", "1.1", "wbsName", "Build again", "parent", "1", "budget", "1.00"));
        pi.validate(cx, List.of(r1, r2, dup));
        assertTrue(!dup.ok() && dup.errors().get(0).contains("twice"), dup.errors().toString());
        var okRows = List.of(r1, r2);
        var fresh1 = new ImportRow(1, r1.values()); var fresh2 = new ImportRow(2, r2.values());
        pi.validate(cx, List.of(fresh1, fresh2));
        assertTrue(fresh1.ok() && fresh2.ok(), fresh1.errors().toString() + fresh2.errors());
        pi.commit(cx, List.of(fresh1, fresh2));
        String number = fresh1.ref();
        Doc prj = f.e.engine.get("ps", PsDocTypes.PROJECT, number, f.e.user);
        assertEquals("PLANNED", prj.status()); assertEquals(100_000L, Data.lng(Data.lines(prj.data()).get(1), "budget"));
        // a supplement through the budget importer is applied; an unknown element is refused with the reason
        var cx2 = cx(f.e, Map.of("PS_PROJECT:LEG-1", number));
        var sup = new ImportRow(1, s("project", "LEG-1", "wbs", "1.1", "amount", "250.00", "kind", "SUPPLEMENT", "reason", "scope"));
        var bad = new ImportRow(2, s("project", "LEG-1", "wbs", "9.9", "amount", "1.00", "kind", "SUPPLEMENT"));
        bi.validate(cx2, List.of(sup));
        assertTrue(sup.ok(), sup.errors().toString());
        bi.validate(cx2, List.of(bad));
        assertFalse(bad.ok());
        bi.commit(cx2, List.of(sup));
        assertEquals(125_000L, Data.lng(Data.lines(f.e.engine.get("ps", PsDocTypes.PROJECT, number, f.e.user).data()).get(1), "budget"));
        assertEquals("ps.project.import", pi.permission()); assertEquals("ps.budget.import", bi.permission());
    }

    @SuppressWarnings("unchecked")
    @Test void aContractIsCheckedAgainstTheProjectCannotOverlapAndNeedsARateCardOnlyWhenSwitchedOn() {
        Fix f = new Fix();
        Doc p = f.project();
        Map<String, Object> base = m("companyCode", "1000", "project", p.number(), "customer", f.e.fiEnv.partner("CUSTOMER"), "validFrom", "2026-11-01", "validTo", "2027-03-31", "currency", "INR", "contractValue", 500_000L, "serviceLevel", "P1 in 4 hours");
        Doc c1 = f.e.create("ps", PsW1.CONTRACT, base, null);
        assertEquals("DRAFT", c1.status());
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("ps", PsW1.CONTRACT, m("companyCode", "1000", "project", p.number(), "customer", f.e.fiEnv.partner("CUSTOMER"), "validFrom", "2026-11-01", "validTo", "2026-10-01", "currency", "INR", "contractValue", 1L), null));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("ps", PsW1.CONTRACT, m("companyCode", "1000", "project", "PRJ-NOPE", "customer", "x", "validFrom", "2026-11-01", "currency", "INR", "contractValue", 1L), null));
        f.cfg(PsW1.CFG_CONTRACT_RATE_CARD, true);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.act("ps", PsW1.CONTRACT, c1.number(), "activate", f.e.user)).getMessage().contains("rate card"));
        f.cfg(PsW1.CFG_CONTRACT_RATE_CARD, false);
        assertEquals("ACTIVE", f.e.act("ps", PsW1.CONTRACT, c1.number(), "activate", f.e.user).status());
        Doc c2 = f.e.create("ps", PsW1.CONTRACT, m("companyCode", "1000", "project", p.number(), "customer", Data.str(base, "customer"), "validFrom", "2027-01-01", "currency", "INR", "contractValue", 100_000L), null);
        assertThrows(PlatformException.Conflict.class, () -> f.e.act("ps", PsW1.CONTRACT, c2.number(), "activate", f.e.user));
        f.e.act("ps", PsW1.CONTRACT, c1.number(), "close", f.e.user);
        assertEquals("ACTIVE", f.e.act("ps", PsW1.CONTRACT, c2.number(), "activate", f.e.user).status());
        // backlog: the contract value less what is billed (nothing yet)
        var rep = new com.alphaxine.alphavyne.ps.internal.service.PsW1Reports(f.e.p.records(), f.e.projectBilling);
        Map<String, Object> bl = rep.backlog("1000", x -> true);
        Map<String, Object> row = ((List<Map<String, Object>>) bl.get("rows")).get(0);
        assertEquals("CONTRACT", row.get("basis"));
        assertEquals(600_000L, row.get("contractValue"), "the closed and the active contract both count");
        assertEquals(600_000L, row.get("backlog"));
        assertTrue(((List<?>) rep.backlog("1000", x -> false).get("rows")).isEmpty(), "a project the caller may not see is left out");
    }

    @SuppressWarnings("unchecked")
    @Test void aResourceNamesItsEmployeeOnceAndTheFinderMatchesSkills() {
        Fix f = new Fix();
        f.e.employees.put("E100", true); f.e.employees.put("E200", false);
        f.e.refs.create("ps", PsDocTypes.RESOURCE, new Change("R-A", true, m("name", "Asha", "capacityPerDay", 1L, "employee", "E100", "skills", "SAP FI, ABAP")), f.e.user);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.refs.create("ps", PsDocTypes.RESOURCE, new Change("R-B", true, m("name", "B", "capacityPerDay", 1L, "employee", "E100")), f.e.user)).getMessage().contains("already resource R-A"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.refs.create("ps", PsDocTypes.RESOURCE, new Change("R-C", true, m("name", "C", "capacityPerDay", 1L, "employee", "E200")), f.e.user)).getMessage().contains("not active"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.refs.create("ps", PsDocTypes.RESOURCE, new Change("R-D", true, m("name", "D", "capacityPerDay", 1L, "employee", "E999")), f.e.user));
        f.e.refs.create("ps", PsDocTypes.RESOURCE, new Change("R-E", true, m("name", "No employee", "capacityPerDay", 1L)), f.e.user);
        var rep = new com.alphaxine.alphavyne.ps.internal.service.PsW1Reports(f.e.p.records(), f.e.projectBilling);
        assertEquals(1L, rep.resources("sap fi").get("count"));
        assertEquals(1L, rep.resources("sap fi, abap").get("count"));
        assertEquals(0L, rep.resources("sap fi, basis").get("count"));
        assertEquals(2L, rep.resources("").get("count"));
    }
}
