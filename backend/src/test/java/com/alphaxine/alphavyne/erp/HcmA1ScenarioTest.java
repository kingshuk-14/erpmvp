package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave A1 HCM: leave adjustments and half days, resignation with notice and clearance, probation, skills, billable hours and utilisation, ad hoc report. Demo data only. Same scenario on PostgreSQL (PostgresGapA1Test). */
public class HcmA1ScenarioTest {
    static double available(HcmFix f, String emp) { return Double.parseDouble(String.valueOf(HcmFix.row(f.e.people.leaveBalance(emp, 2026), "ANNUAL").get("available"))); }

    @SuppressWarnings("unchecked")
    public static void scenario(ErpEnv env) {
        var cfg = env.p.config();
        for (var k : new HcmModuleConfig.Keys().keys()) cfg.values.put(k.key(), k.defaultValue());
        HcmFix f = new HcmFix(env);
        f.ref(HcmDocTypes.LEAVE_TYPE, "ANNUAL", HcmFix.m("name", "Annual leave (test)", "annualDays", 18L));
        Doc boss = f.emp("Dev Boss", "CC-1", null, "dev.boss", Map.of());
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", Map.of("joiningDate", "2026-06-01", "grade", "G2"));
        Principal annaU = f.user("anna"), bossU = f.user("dev.boss");

        // 1. leave adjustments: grant, reverse, self-adjustment refused, opening balance once, half-day steps only
        double before = available(f, anna.number());
        Doc g = f.doc(HcmDocTypes.LEAVE_ADJUSTMENT, HcmFix.m("employee", anna.number(), "leaveType", "ANNUAL", "year", 2026L, "adjustmentType", "GRANT", "days", "2.5", "reason", "test grant"));
        assertEquals(before, available(f, anna.number()), "a draft changes nothing");
        assertThrows(PlatformException.Forbidden.class, () -> f.act(HcmDocTypes.LEAVE_ADJUSTMENT, g, "apply", annaU), "not one's own balance");
        f.act(HcmDocTypes.LEAVE_ADJUSTMENT, g, "apply", f.e.user);
        assertEquals(before + 2.5, available(f, anna.number()), 0.0001);
        f.act(HcmDocTypes.LEAVE_ADJUSTMENT, f.get(HcmDocTypes.LEAVE_ADJUSTMENT, g.number()), "reverse", HcmFix.m("reason", "wrong"), f.e.user);
        assertEquals(before, available(f, anna.number()), 0.0001);
        assertThrows(PlatformException.Invalid.class, () -> f.doc(HcmDocTypes.LEAVE_ADJUSTMENT, HcmFix.m("employee", anna.number(), "leaveType", "ANNUAL", "year", 2026L, "adjustmentType", "GRANT", "days", "0.3", "reason", "x")));
        Doc open1 = f.doc(HcmDocTypes.LEAVE_ADJUSTMENT, HcmFix.m("employee", anna.number(), "leaveType", "ANNUAL", "year", 2026L, "adjustmentType", "OPENING_BALANCE", "days", "4", "reason", "cut-over"));
        f.act(HcmDocTypes.LEAVE_ADJUSTMENT, open1, "apply", f.e.user);
        Doc open2 = f.doc(HcmDocTypes.LEAVE_ADJUSTMENT, HcmFix.m("employee", anna.number(), "leaveType", "ANNUAL", "year", 2026L, "adjustmentType", "OPENING_BALANCE", "days", "1", "reason", "again"));
        assertThrows(PlatformException.Conflict.class, () -> f.act(HcmDocTypes.LEAVE_ADJUSTMENT, open2, "apply", f.e.user), "one opening balance per employee, type and year");
        Doc tb = f.doc(HcmDocTypes.LEAVE_ADJUSTMENT, HcmFix.m("employee", anna.number(), "leaveType", "ANNUAL", "year", 2026L, "adjustmentType", "TAKEN_BEFORE", "days", "1.5", "reason", "legacy"));
        f.act(HcmDocTypes.LEAVE_ADJUSTMENT, tb, "apply", f.e.user);
        assertEquals(before + 4 - 1.5, available(f, anna.number()), 0.0001);

        // 2. half-day leave: refused while the flag is off (identical behaviour), allowed when on and counts 0.5
        String day = "2026-12-14";   // a Monday
        assertThrows(PlatformException.Invalid.class, () -> f.doc(HcmDocTypes.LEAVE, HcmFix.m("employee", anna.number(), "leaveType", "ANNUAL", "fromDate", day, "toDate", day, "dayPart", "FIRST_HALF")));
        cfg.values.put(HcmModuleConfig.Keys.HALF_DAY, true);
        double beforeHalf = available(f, anna.number());
        Doc half = f.doc(HcmDocTypes.LEAVE, HcmFix.m("employee", anna.number(), "leaveType", "ANNUAL", "fromDate", day, "toDate", day, "dayPart", "FIRST_HALF"));
        f.act(HcmDocTypes.LEAVE, half, "submit", annaU);
        assertEquals(beforeHalf - 0.5, available(f, anna.number()), 0.0001, "a pending half day reserves half a day");
        cfg.values.put(HcmModuleConfig.Keys.HALF_DAY, false);

        // 2b. hourly leave (HCM-037): refused while off; on: minutes reserve half days rounded up once per status
        String day2 = "2026-12-15";
        var hourly = HcmFix.m("employee", anna.number(), "leaveType", "ANNUAL", "fromDate", day2, "toDate", day2, "dayPart", "HOURS", "minutes", 90L);
        assertThrows(PlatformException.Invalid.class, () -> f.doc(HcmDocTypes.LEAVE, hourly), "hourly leave is off by default");
        cfg.values.put(HcmModuleConfig.Keys.HOURLY, true);
        assertThrows(PlatformException.Invalid.class, () -> f.doc(HcmDocTypes.LEAVE, HcmFix.m("employee", anna.number(), "leaveType", "ANNUAL", "fromDate", day2, "toDate", day2, "dayPart", "HOURS", "minutes", 5L)), "too short");
        assertThrows(PlatformException.Invalid.class, () -> f.doc(HcmDocTypes.LEAVE, HcmFix.m("employee", anna.number(), "leaveType", "ANNUAL", "fromDate", day2, "toDate", day2, "dayPart", "HOURS", "minutes", 480L)), "a full day is not hourly");
        double beforeHour = available(f, anna.number());
        Doc h1 = f.doc(HcmDocTypes.LEAVE, hourly);
        f.act(HcmDocTypes.LEAVE, h1, "submit", annaU);
        assertEquals(beforeHour - 0.5, available(f, anna.number()), 0.0001, "90 minutes reserve half a day");
        cfg.values.put(HcmModuleConfig.Keys.HOURLY, false);

        // 3. probation: confirm and extend, the due list, the reminder event
        cfg.values.put(HcmModuleConfig.Keys.PROBATION_MONTHS, 6L);
        Doc newbie = f.emp("Newbie", "CC-1", boss.number(), "newbie", Map.of("joiningDate", LocalDate.now(env.p.clock()).minusMonths(5).minusDays(20).toString()));
        assertEquals(LocalDate.parse(Data.str(newbie.data(), "joiningDate")).plusMonths(6).toString(), Data.str(newbie.data(), "probationEnd"), "default probation comes from configuration only");
        assertTrue(env.a1Reports.probationDue(f.e.user).stream().anyMatch(r -> newbie.number().equals(r.get("employee"))));
        assertTrue(((Number) env.a1Reports.probationSweep("system").get("events")).longValue() >= 1, "a reminder event for the person whose probation ends soon");
        String newEnd = LocalDate.parse(Data.str(newbie.data(), "probationEnd")).plusMonths(1).toString();
        f.act(HcmDocTypes.EMPLOYEE, newbie, "extendprobation", HcmFix.m("newEnd", newEnd, "reason", "needs more time"), f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.act(HcmDocTypes.EMPLOYEE, f.get(HcmDocTypes.EMPLOYEE, newbie.number()), "extendprobation", HcmFix.m("newEnd", newEnd, "reason", "same"), f.e.user), "must be later");
        f.act(HcmDocTypes.EMPLOYEE, f.get(HcmDocTypes.EMPLOYEE, newbie.number()), "confirm", HcmFix.m("effectiveDate", LocalDate.now(env.p.clock()).toString()), f.e.user);
        assertThrows(PlatformException.Conflict.class, () -> f.act(HcmDocTypes.EMPLOYEE, f.get(HcmDocTypes.EMPLOYEE, newbie.number()), "confirm", HcmFix.m("effectiveDate", LocalDate.now(env.p.clock()).toString()), f.e.user));
        assertTrue(env.a1Reports.probationDue(f.e.user).stream().noneMatch(r -> newbie.number().equals(r.get("employee"))), "confirmed people leave the list");

        // 4. skills register
        f.ref("SKILL", "JAVA", HcmFix.m("name", "Java (test)"));
        f.doc(HcmDocTypes.EMPSKILL, HcmFix.m("employee", anna.number(), "skill", "JAVA", "level", 4L, "source", "SELF"));
        assertEquals(1, env.a1.skillSearch("JAVA", 3, false, f.e.user, new com.alphaxine.alphavyne.hcm.internal.service.ScopeService(env.hcmCore)).size());
        assertEquals(0, env.a1.skillSearch("JAVA", 5, false, f.e.user, new com.alphaxine.alphavyne.hcm.internal.service.ScopeService(env.hcmCore)).size(), "minimum level filters");

        // 5. billable hours by activity type and utilisation
        f.ref("ACTIVITY_TYPE", "BILL", HcmFix.m("name", "Billable (test)", "billable", true));
        f.ref("ACTIVITY_TYPE", "INT", HcmFix.m("name", "Internal (test)", "billable", false));
        Doc ts = f.doc(HcmDocTypes.TIMESHEET, HcmFix.m("employee", anna.number(), "weekStart", "2026-11-30"),
                List.of(HcmFix.m("date", "2026-11-30", "hours", 6L, "activity", "A", "activityType", "BILL"), HcmFix.m("date", "2026-12-01", "hours", 2L, "activity", "B", "activityType", "INT")));
        List<Map<String, Object>> lines = Data.lines(f.get(HcmDocTypes.TIMESHEET, ts.number()).data());
        assertTrue(Data.bool(lines.get(0), "billable"));
        assertFalse(Data.bool(lines.get(1), "billable"));
        assertEquals("DRAFT", env.a1Reports.missingTimesheets(LocalDate.parse("2026-11-30"), f.e.user).stream().filter(r -> anna.number().equals(r.get("employee"))).findFirst().orElseThrow().get("state"), "a draft is still missing");
        f.act(HcmDocTypes.TIMESHEET, ts, "submit", annaU);
        assertTrue(env.a1Reports.missingTimesheets(LocalDate.parse("2026-11-30"), f.e.user).stream().noneMatch(r -> anna.number().equals(r.get("employee"))), "submitted: not missing");
        f.act(HcmDocTypes.TIMESHEET, f.get(HcmDocTypes.TIMESHEET, ts.number()), "approve", bossU);
        Map<String, Object> util = env.a1Reports.utilisation(LocalDate.parse("2026-11-30"), LocalDate.parse("2026-12-04"), null, f.e.user);
        Map<String, Object> row = ((List<Map<String, Object>>) util.get("rows")).stream().filter(r -> anna.number().equals(r.get("employee"))).findFirst().orElseThrow();
        assertEquals(6_000L, ((Number) row.get("billableMilli")).longValue(), "6 billable hours in milli-hours");

        // 6. resignation: notice shortfall, manager then HR, clearance tasks, completion ends employment
        f.ref("CLEARANCE_TASK", "IT", HcmFix.m("name", "Return laptop (test)", "area", "IT", "assignee", "it.desk", "offsetDays", 0L, "mandatory", true));
        cfg.values.put(HcmModuleConfig.Keys.NOTICE_DAYS_DEFAULT, 30L);
        Doc rs = f.doc(HcmDocTypes.RESIGNATION, HcmFix.m("employee", anna.number(), "submittedOn", "2026-12-09", "reason", "test"));
        assertEquals("2027-01-08", Data.str(f.get(HcmDocTypes.RESIGNATION, rs.number()).data(), "earliestLastDay"), "notice comes from configuration");
        f.act(HcmDocTypes.RESIGNATION, rs, "submit", annaU);
        assertThrows(PlatformException.Forbidden.class, () -> f.act(HcmDocTypes.RESIGNATION, f.get(HcmDocTypes.RESIGNATION, rs.number()), "approve", HcmFix.m("lastDay", "2027-01-08"), annaU), "not your own");
        f.act(HcmDocTypes.RESIGNATION, f.get(HcmDocTypes.RESIGNATION, rs.number()), "approve", HcmFix.m("lastDay", "2027-01-08"), bossU);
        f.act(HcmDocTypes.RESIGNATION, f.get(HcmDocTypes.RESIGNATION, rs.number()), "hrapprove", HcmFix.m("lastDay", "2027-01-08"), f.e.user);
        assertEquals("APPROVED", f.get(HcmDocTypes.RESIGNATION, rs.number()).status());
        assertTrue(f.e.hcmCore.all(HcmDocTypes.TASK).stream().anyMatch(t -> "OFFBOARDING".equals(Data.str(t.data(), "category"))), "clearance tasks are generated from the templates");
        assertThrows(PlatformException.Conflict.class, () -> f.act(HcmDocTypes.RESIGNATION, f.get(HcmDocTypes.RESIGNATION, rs.number()), "complete", Map.of(), f.e.user), "not before the last working day");
    }

    /** HCM-113: a substitute manager sees and can decide for the team of the manager who named them, only while the delegation lookup reports it. */
    public static void delegation(ErpEnv env) {
        HcmFix f = new HcmFix(env);
        if (f.e.hcmCore.byField(HcmDocTypes.EMPLOYEE, "userName", "boss2").isEmpty()) {
            Doc boss2 = f.emp("Boss Two", "CC-9", null, "boss2", Map.of());
            f.emp("Report Two", "CC-9", boss2.number(), "report2", Map.of());
            f.emp("Stand In", "CC-8", null, "standin", Map.of());
        }
        String report = f.e.hcmCore.byField(HcmDocTypes.EMPLOYEE, "userName", "report2").get(0).number();
        Principal standin = f.user("standin");
        var scope = new com.alphaxine.alphavyne.hcm.internal.service.ScopeService(env.hcmCore);
        assertFalse(scope.canSeeEmployee(standin, report), "not their team");
        env.hcmCore.setDelegations((sub, type) -> "standin".equals(sub) && "hcm.LEAVE".equals(type) ? List.of("boss2") : List.of());
        try {
            assertTrue(scope.canSeeEmployee(standin, report), "the delegator's team is theirs while the delegation holds");
            assertTrue(env.hcmCore.teamFor(standin, "hcm.TIMESHEET").isEmpty(), "a delegation for leave does not extend timesheets");
            assertFalse(env.hcmCore.teamFor(standin, "hcm.LEAVE").contains(f.e.hcmCore.employeeOf("standin").orElseThrow().number()), "never oneself");
        } finally { env.hcmCore.setDelegations((sub, type) -> List.of()); }
        assertFalse(scope.canSeeEmployee(standin, report), "delegation over");
    }

    @Test void a1HcmInMemory() { var e = ErpEnv.inMemory(new com.alphaxine.alphavyne.platform.testsupport.TestEnv.MutableClock(java.time.Instant.parse("2026-12-09T05:00:00Z"))); scenario(e); delegation(e); }
}
