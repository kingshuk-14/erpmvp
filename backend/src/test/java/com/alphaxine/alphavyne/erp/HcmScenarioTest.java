package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** HCM core over the real services (in-memory stores): employees and reporting line, leave with balance/overlap/self-approval rules, timesheets, org chart. Demo data only; no payroll or statutory rules. */
class HcmScenarioTest {
    static final class Fix {
        final ErpEnv e = ErpEnv.inMemory();
        final Doc boss, anna, ben;
        final Principal annaUser;

        Fix() {
            e.refs.create("hcm", HcmDocTypes.LEAVE_TYPE, new ReferenceService.Change("ANNUAL", true, Map.of("name", "Annual leave (test)", "annualDays", 18L)), e.user);
            boss = emp("Dev Boss (demo)", "CC-1", null, "dev.boss");
            anna = emp("Anna (demo)", "CC-1", boss.number(), "anna");
            ben = emp("Ben (demo)", "CC-2", boss.number(), "ben");
            Set<String> perms = new HashSet<>(e.user.permissions());
            annaUser = new Principal("u-anna", "anna", "Anna", perms, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
        }

        Doc emp(String name, String cc, String mgr, String login) {
            Map<String, Object> h = ErpEnv.m("name", name, "companyCode", "1000", "costCentre", cc, "position", "Staff", "employmentType", "PERMANENT", "joiningDate", "2025-04-01", "userName", login);
            if (mgr != null) h.put("manager", mgr);
            return e.create("hcm", HcmDocTypes.EMPLOYEE, h, null);
        }

        Doc leave(Doc who, String type, String from, String to) {
            return e.create("hcm", HcmDocTypes.LEAVE, ErpEnv.m("employee", who.number(), "leaveType", type, "fromDate", from, "toDate", to), null);
        }
    }

    @Test void reportingLineIsValidated() {
        Fix f = new Fix();
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.update("hcm", HcmDocTypes.EMPLOYEE, f.boss.number(), ErpEnv.m("name", "Dev Boss (demo)", "companyCode", "1000", "costCentre", "CC-1", "position", "Staff", "employmentType", "PERMANENT", "joiningDate", "2025-04-01", "manager", f.anna.number()), List.of(), f.boss.version(), f.e.user), "the boss cannot report to a subordinate");
        assertThrows(PlatformException.Conflict.class, () -> f.e.engine.transition("hcm", HcmDocTypes.EMPLOYEE, f.boss.number(), "terminate", ErpEnv.m("lastDay", "2026-12-31"), f.e.user), "active reports remain");
        assertEquals("TERMINATED", f.e.engine.transition("hcm", HcmDocTypes.EMPLOYEE, f.ben.number(), "terminate", ErpEnv.m("lastDay", "2026-12-31"), f.e.user).status());
        assertThrows(PlatformException.Invalid.class, () -> f.emp("New", "CC-1", f.ben.number(), "new"), "manager has left");
    }

    @Test void leaveRulesBalanceOverlapAndSelfApproval() {
        Fix f = new Fix();
        Doc l = f.leave(f.anna, "ANNUAL", "2026-12-07", "2026-12-11");
        assertEquals(5L, Data.lng(l.data(), "days"), "Monday to Friday");
        assertEquals(2L, Data.lng(f.leave(f.anna, "ANNUAL", "2026-12-05", "2026-12-08").data(), "days"), "weekend days do not count: Sat, Sun, Mon, Tue = 2");
        assertThrows(PlatformException.Invalid.class, () -> f.leave(f.anna, "ANNUAL", "2026-12-12", "2026-12-13"), "no working days");
        assertThrows(PlatformException.Invalid.class, () -> f.leave(f.anna, "ANNUAL", "2026-12-30", "2027-01-05"), "year end");
        f.e.act("hcm", HcmDocTypes.LEAVE, l.number(), "submit", f.annaUser);
        Doc o = f.leave(f.anna, "ANNUAL", "2026-12-10", "2026-12-14");
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("hcm", HcmDocTypes.LEAVE, o.number(), "submit", f.annaUser), "overlap");
        assertThrows(PlatformException.Forbidden.class, () -> f.e.act("hcm", HcmDocTypes.LEAVE, l.number(), "approve", f.annaUser), "own request");
        assertEquals("APPROVED", f.e.act("hcm", HcmDocTypes.LEAVE, l.number(), "approve", f.e.user).status());
        Doc big = f.leave(f.anna, "ANNUAL", "2026-01-05", "2026-02-27");
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("hcm", HcmDocTypes.LEAVE, big.number(), "submit", f.annaUser), "more than the 13 days left of 18");
        @SuppressWarnings("unchecked") Map<String, Object> row = ((List<Map<String, Object>>) f.e.people.leaveBalance(f.anna.number(), 2026).get("rows")).stream().filter(r -> "ANNUAL".equals(r.get("leaveType"))).findFirst().orElseThrow();
        assertEquals("13", row.get("available"));
        assertEquals(5L, ((Number) row.get("taken")).longValue());
    }

    @Test void timesheetsAndOrgChart() {
        Fix f = new Fix();
        Map<String, Object> h = ErpEnv.m("employee", f.anna.number(), "weekStart", "2026-11-16");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("hcm", HcmDocTypes.TIMESHEET, ErpEnv.m("employee", f.anna.number(), "weekStart", "2026-11-17"), List.of(ErpEnv.m("date", "2026-11-17", "hours", 8L, "activity", "A"))), "not a Monday");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("hcm", HcmDocTypes.TIMESHEET, h, List.of(ErpEnv.m("date", "2026-11-25", "hours", 8L, "activity", "A"))), "outside the week");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("hcm", HcmDocTypes.TIMESHEET, h, List.of(ErpEnv.m("date", "2026-11-17", "hours", 10L, "activity", "A"), ErpEnv.m("date", "2026-11-17", "hours", 9L, "activity", "B"))), "19 hours in a day");
        Doc t = f.e.create("hcm", HcmDocTypes.TIMESHEET, h, List.of(ErpEnv.m("date", "2026-11-17", "hours", 8L, "activity", "A"), ErpEnv.m("date", "2026-11-18", "hours", 7L, "activity", "B")));
        assertEquals(15_000L, Data.lng(t.data(), "totalHoursMilli"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("hcm", HcmDocTypes.TIMESHEET, h, List.of(ErpEnv.m("date", "2026-11-17", "hours", 1L, "activity", "A"))), "one per week");
        f.e.act("hcm", HcmDocTypes.TIMESHEET, t.number(), "submit", f.annaUser);
        assertThrows(PlatformException.Forbidden.class, () -> f.e.act("hcm", HcmDocTypes.TIMESHEET, t.number(), "approve", f.annaUser));
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("hcm", HcmDocTypes.TIMESHEET, t.number(), "approve", f.e.user), "WP-04: no grade on the employee, no approval while the margin basis is HOURS");
        f.e.engine.update("hcm", HcmDocTypes.EMPLOYEE, f.anna.number(), ErpEnv.m("name", "Anna (demo)", "companyCode", "1000", "costCentre", "CC-1", "position", "Staff", "grade", "G2", "employmentType", "PERMANENT", "joiningDate", "2025-04-01", "userName", "anna", "manager", f.boss.number()), List.of(), f.anna.version(), f.e.user);
        assertEquals("APPROVED", f.e.act("hcm", HcmDocTypes.TIMESHEET, t.number(), "approve", f.e.user).status());
        Map<String, Object> chart = f.e.people.orgChart("1000");
        assertEquals(3L, ((Number) chart.get("total")).longValue());
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) chart.get("rows");
        assertEquals(f.boss.number(), rows.get(0).get("employee"));
        assertEquals(0L, ((Number) rows.get(0).get("depth")).longValue());
        assertEquals(1L, ((Number) rows.get(1).get("depth")).longValue());
        assertTrue(rows.get(0).get("reports").equals(2L));
    }
}
