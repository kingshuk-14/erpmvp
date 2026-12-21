package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.hcm.api.HcmB1Kinds;
import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.hcm.internal.config.HcmB1Config;
import com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Gap waves B1/B2 (HCM): scenarios by cluster over the real services with in-memory stores; the same scenarios run against PostgreSQL in PostgresHcmB1Test. Demo-labelled data only.
 * Every switch is off by default: each scenario first shows the feature refuses while off (fail closed), then turns it on.
 */
public class HcmB1Test {
    static void on(ErpEnv env, String... keys) { for (String k : keys) env.p.config().values.put(k, true); }

    static void advanceTo(ErpEnv env, String date) {
        var clock = (TestEnv.MutableClock) env.p.clock();
        long days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(clock), LocalDate.parse(date));
        clock.advance(Duration.ofDays(days));
    }

    static Doc person(HcmFix f, String name, String cc, Doc mgr, String login) { return f.emp(name, cc, mgr == null ? null : mgr.number(), login, Map.of()); }

    // ---- organisation and employee master -----------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    public static void org(ErpEnv env) {
        HcmFix f = new HcmFix(env);
        Doc boss = person(f, "Dev Boss", "CC-1", null, "dev.boss");
        Doc anna = person(f, "Anna", "CC-1", boss, "anna");
        Doc raj = person(f, "Raj", "CC-2", boss, "raj");
        Principal bossU = f.user("dev.boss"), annaU = f.user("anna");

        // switches are off: every new kind refuses
        assertThrows(PlatformException.Conflict.class, () -> f.doc(HcmB1Kinds.ORGUNIT, HcmFix.m("name", "Delivery (demo)", "companyCode", "1000", "unitType", "DIVISION")), "organisation units are off by default");
        assertThrows(PlatformException.Conflict.class, () -> f.doc(HcmB1Kinds.REPORTLINE, HcmFix.m("employee", anna.number(), "manager", raj.number(), "relation", "DOTTED", "fromDate", "2026-12-01")));
        on(env, "hcm.orgunit.enabled", HcmB1Config.ORG_HISTORY, HcmB1Config.EFFECTIVE, HcmB1Config.MATRIX, "hcm.concurrent.enabled", HcmB1Config.REHIRE, HcmB1Config.MASS_CHANGE, HcmB1Config.PARTNER_SCOPE,
                HcmB1Config.CUSTOM_FIELDS, "hcm.contacts.enabled", "hcm.dependants.enabled");

        // HCM-026, 030: organisation units as a tree with history
        Doc div = f.doc(HcmB1Kinds.ORGUNIT, HcmFix.m("name", "Delivery (demo)", "companyCode", "1000", "unitType", "DIVISION", "head", boss.number()));
        Doc dep = f.doc(HcmB1Kinds.ORGUNIT, HcmFix.m("name", "SAP practice (demo)", "companyCode", "1000", "unitType", "PRACTICE", "parent", div.number()));
        assertThrows(PlatformException.Invalid.class, () -> f.edit(f.get(HcmB1Kinds.ORGUNIT, div.number()), Map.of("parent", dep.number()), f.e.user), "a unit cannot sit below its own sub-unit");
        assertThrows(PlatformException.Invalid.class, () -> f.doc(HcmB1Kinds.ORGUNIT, HcmFix.m("name", "Ghost", "companyCode", "1000", "unitType", "TEAM", "parent", "OU-9999999")));
        String before = LocalDate.now(env.p.clock()).toString();
        f.edit(f.get(HcmDocTypes.EMPLOYEE, anna.number()), Map.of("orgUnit", dep.number()), f.e.user);
        assertEquals(dep.number(), Data.str(f.get(HcmDocTypes.EMPLOYEE, anna.number()).data(), "orgUnit"));
        assertThrows(PlatformException.Conflict.class, () -> f.act(HcmB1Kinds.ORGUNIT, f.get(HcmB1Kinds.ORGUNIT, dep.number()), "deactivate", f.e.user), "people still in the unit");
        assertTrue(((List<Object>) env.b1Org.orgAsOf(LocalDate.now(env.p.clock())).get("units")).size() >= 2, "history gives the structure as of today");
        assertEquals(0, ((List<Object>) env.b1Org.orgAsOf(LocalDate.parse(before).minusDays(30)).get("units")).size(), "nothing existed a month ago");
    }


    @SuppressWarnings("unchecked")
    public static void orgPeople(ErpEnv env) {
        HcmFix f = new HcmFix(env);
        var cfg = env.p.config();
        Doc boss = person(f, "Dev Boss", "CC-1", null, "dev.boss");
        Doc anna = person(f, "Anna", "CC-1", boss, "anna");
        Doc raj = person(f, "Raj", "CC-2", boss, "raj");
        Doc mia = person(f, "Mia", "CC-2", raj, "mia");
        Principal bossU = f.user("dev.boss"), annaU = f.user("anna"), rajU = f.user("raj");

        // HCM-006: job catalogue (empty until entered; checked when used, required only with the switch)
        assertThrows(PlatformException.Invalid.class, () -> f.edit(f.get(HcmDocTypes.EMPLOYEE, anna.number()), Map.of("jobCode", "NOPE"), f.e.user), "job code must be in the catalogue");
        f.ref("JOB", "CONS", HcmFix.m("name", "Consultant (demo)", "jobFamily", "Delivery", "level", 2L, "band", "B2"));
        f.edit(f.get(HcmDocTypes.EMPLOYEE, anna.number()), Map.of("jobCode", "CONS"), f.e.user);
        on(env, HcmB1Config.JOB_REQUIRED);
        assertThrows(PlatformException.Invalid.class, () -> person(f, "NoJob", "CC-1", boss, "nojob"), "a job code is required for a new employee when the switch is on");
        cfg.values.put(HcmB1Config.JOB_REQUIRED, false);

        // HCM-002: a change with a future date is scheduled, applied by the job on the day, and the data can be shown as of a date
        on(env, "hcm.orgunit.enabled", HcmB1Config.EFFECTIVE, HcmB1Config.MATRIX, "hcm.concurrent.enabled", HcmB1Config.REHIRE, HcmB1Config.MASS_CHANGE, HcmB1Config.PARTNER_SCOPE, HcmB1Config.CUSTOM_FIELDS, "hcm.contacts.enabled", "hcm.dependants.enabled", HcmB1Config.ORG_HISTORY);
        f.act(HcmDocTypes.EMPLOYEE, f.get(HcmDocTypes.EMPLOYEE, anna.number()), "changejob", HcmFix.m("effectiveDate", "2026-12-20", "changeType", "TRANSFER", "costCentre", "CC-2", "reason", "move to project team"), f.e.user);
        assertEquals("CC-1", Data.str(f.get(HcmDocTypes.EMPLOYEE, anna.number()).data(), "costCentre"), "not before the effective date");
        Doc sch = f.all(HcmB1Kinds.EMPCHANGE).get(0);
        assertEquals("SCHEDULED", sch.status());
        assertThrows(PlatformException.Conflict.class, () -> f.act(HcmB1Kinds.EMPCHANGE, sch, "apply", f.e.user), "not applied before its date");
        assertEquals(0L, ((Number) env.b1Org.applyDue("system").get("applied")).longValue());
        advanceTo(env, "2026-12-21");
        assertEquals(1L, ((Number) env.b1Org.applyDue("system").get("applied")).longValue());
        assertEquals("CC-2", Data.str(f.get(HcmDocTypes.EMPLOYEE, anna.number()).data(), "costCentre"));
        assertEquals("APPLIED", f.get(HcmB1Kinds.EMPCHANGE, sch.number()).status());
        assertEquals("CC-1", Data.str(env.b1Org.employeeAsOf(anna.number(), LocalDate.parse("2026-12-10")), "costCentre"), "as of a date before the change");
        assertEquals("CC-2", Data.str(env.b1Org.employeeAsOf(anna.number(), LocalDate.parse("2026-12-21")), "costCentre"));
        assertTrue(env.b1Org.headcountAsOf(LocalDate.parse("2026-12-10"), "costCentre").get("CC-1") >= 2, "headcount by cost centre as it was");
        // a change that no longer fits is marked FAILED, not lost
        f.act(HcmDocTypes.EMPLOYEE, f.get(HcmDocTypes.EMPLOYEE, anna.number()), "changejob", HcmFix.m("effectiveDate", "2026-12-25", "changeType", "MANAGER_CHANGE", "manager", mia.number()), f.e.user);
        f.edit(f.get(HcmDocTypes.EMPLOYEE, mia.number()), Map.of("manager", anna.number()), f.e.user);   // now mia reports to anna: the scheduled move would make a cycle
        advanceTo(env, "2026-12-26");
        assertEquals(1L, ((Number) env.b1Org.applyDue("system").get("failed")).longValue());
        f.edit(f.get(HcmDocTypes.EMPLOYEE, mia.number()), Map.of("manager", raj.number()), f.e.user);

        // HCM-028: matrix line gives visibility, and the right to decide where it says so
        assertFalse(env.scope.canSeeEmployee(rajU, anna.number()), "raj is nobody's manager of anna");
        Doc line = f.doc(HcmB1Kinds.REPORTLINE, HcmFix.m("employee", anna.number(), "manager", raj.number(), "relation", "PROJECT", "project", "PJ-0000001", "fromDate", "2026-12-01", "approvesTimesheet", true));
        assertTrue(env.scope.canSeeEmployee(rajU, anna.number()), "the project manager sees the person");
        assertTrue(env.hcmCore.teamFor(rajU, "hcm.TIMESHEET").contains(anna.number()));
        assertFalse(env.hcmCore.teamFor(rajU, "hcm.LEAVE").contains(anna.number()), "leave was not given to the project manager");
        assertThrows(PlatformException.Invalid.class, () -> f.doc(HcmB1Kinds.REPORTLINE, HcmFix.m("employee", anna.number(), "manager", raj.number(), "relation", "PROJECT", "project", "PJ-0000001", "fromDate", "2026-12-01")), "the same line twice");
        f.act(HcmB1Kinds.REPORTLINE, line, "end", HcmFix.m("endDate", "2026-12-26"), f.e.user);
        advanceTo(env, "2026-12-27");
        assertFalse(env.scope.canSeeEmployee(rajU, anna.number()), "an ended line gives nothing");

        // HCM-024: an HR partner sees a cost centre, with skip level the downline of people in it
        Principal hrp = f.user("hr.partner");
        assertFalse(env.scope.canSeeEmployee(hrp, mia.number()));
        f.ref("HR_PARTNER", "P1", HcmFix.m("login", "hr.partner", "scopeType", "COSTCENTRE", "scopeValue", "CC-2"));
        assertTrue(env.scope.canSeeEmployee(hrp, mia.number()), "cost centre CC-2");
        assertFalse(env.scope.canSeeEmployee(hrp, boss.number()), "outside the partner's scope");
        cfg.values.put(HcmB1Config.PARTNER_SCOPE, false);
        assertFalse(env.scope.canSeeEmployee(hrp, mia.number()), "switch off: back to own line only");
        cfg.values.put(HcmB1Config.PARTNER_SCOPE, true);

        // HCM-009: second assignments cannot take more than the person has
        Doc a1 = f.doc(HcmB1Kinds.ASSIGNMENT, HcmFix.m("employee", mia.number(), "assignmentType", "CONCURRENT", "companyCode", "1000", "costCentre", "CC-1", "position", "Advisor (demo)", "fractionPct", 30L, "fromDate", "2026-12-01"));
        assertThrows(PlatformException.Invalid.class, () -> f.doc(HcmB1Kinds.ASSIGNMENT, HcmFix.m("employee", mia.number(), "assignmentType", "SECONDMENT", "companyCode", "1000", "costCentre", "CC-1", "position", "Other (demo)", "fractionPct", 80L, "fromDate", "2026-12-15")));
        assertEquals(70L, ((Number) env.b1Org.allocation(mia.number()).get("mainEmploymentPct")).longValue());

        // HCM-019: rehire links the new employment to the old; tenure across stints
        f.edit(f.get(HcmDocTypes.EMPLOYEE, mia.number()), Map.of("manager", boss.number()), f.e.user);
        f.act(HcmDocTypes.EMPLOYEE, f.get(HcmDocTypes.EMPLOYEE, raj.number()), "terminate", HcmFix.m("lastDay", "2026-12-30"), f.e.user);
        assertThrows(PlatformException.class, () -> f.act(HcmDocTypes.EMPLOYEE, f.get(HcmDocTypes.EMPLOYEE, raj.number()), "terminate", HcmFix.m("lastDay", "2026-12-30"), f.e.user), "already left");
        cfg.values.put(HcmB1Config.REHIRE, false);
        assertThrows(PlatformException.Conflict.class, () -> f.act(HcmDocTypes.EMPLOYEE, f.get(HcmDocTypes.EMPLOYEE, raj.number()), "rehire", HcmFix.m("joiningDate", "2027-02-01", "costCentre", "CC-2", "position", "Lead (demo)", "employmentType", "PERMANENT"), f.e.user), "switch off");
        cfg.values.put(HcmB1Config.REHIRE, true);
        assertThrows(PlatformException.Invalid.class, () -> f.act(HcmDocTypes.EMPLOYEE, f.get(HcmDocTypes.EMPLOYEE, raj.number()), "rehire", HcmFix.m("joiningDate", "2026-12-01", "costCentre", "CC-2", "position", "Lead (demo)", "employmentType", "PERMANENT"), f.e.user), "not before the last day");
        f.act(HcmDocTypes.EMPLOYEE, f.get(HcmDocTypes.EMPLOYEE, raj.number()), "rehire", HcmFix.m("joiningDate", "2027-02-01", "costCentre", "CC-2", "position", "Lead (demo)", "employmentType", "PERMANENT"), f.e.user);
        String again = Data.str(f.get(HcmDocTypes.EMPLOYEE, raj.number()).data(), "rehiredAs");
        assertNotNull(again);
        assertEquals(raj.number(), Data.str(f.get(HcmDocTypes.EMPLOYEE, again).data(), "previousEmployee"));
        Map<String, Object> hist = env.b1Org.employmentHistory(again);
        assertEquals(2, ((List<Object>) hist.get("stints")).size());
        assertThrows(PlatformException.Conflict.class, () -> f.act(HcmDocTypes.EMPLOYEE, f.get(HcmDocTypes.EMPLOYEE, raj.number()), "rehire", HcmFix.m("joiningDate", "2027-03-01", "costCentre", "CC-2", "position", "Lead (demo)", "employmentType", "PERMANENT"), f.e.user), "once");

        // HCM-020: mass change: dry run writes nothing, a bad row refuses the whole run, a good run changes and records history
        List<Map<String, Object>> rows = List.of(HcmFix.m("employee", anna.number(), "grade", "G3"), HcmFix.m("employee", mia.number(), "grade", "G3"));
        Map<String, Object> dry = env.b1Org.massChange(rows, null, true, f.e.user);
        assertEquals("DRY_RUN", dry.get("status"));
        assertFalse("G3".equals(Data.str(f.get(HcmDocTypes.EMPLOYEE, anna.number()).data(), "grade")));
        Map<String, Object> refused = env.b1Org.massChange(List.of(HcmFix.m("employee", anna.number(), "grade", "G3"), HcmFix.m("employee", mia.number(), "salary", "1")), null, false, f.e.user);
        assertEquals("REFUSED", refused.get("status"));
        assertFalse("G3".equals(Data.str(f.get(HcmDocTypes.EMPLOYEE, anna.number()).data(), "grade")), "a bad row refuses the whole run");
        assertEquals("APPLIED", env.b1Org.massChange(rows, null, false, f.e.user).get("status"));
        assertEquals("G3", Data.str(f.get(HcmDocTypes.EMPLOYEE, mia.number()).data(), "grade"));
        assertTrue(f.all(HcmB1Kinds.EMPCHANGE).stream().noneMatch(c -> "SCHEDULED".equals(c.status())), "no scheduled change yet from this run");
        assertEquals("APPLIED", env.b1Org.massChange(List.of(HcmFix.m("employee", anna.number(), "grade", "G4")), "2027-03-01", false, f.e.user).get("status"));
        assertEquals("G3", Data.str(f.get(HcmDocTypes.EMPLOYEE, anna.number()).data(), "grade"), "a future date schedules instead of changing");
        cfg.values.put(HcmB1Config.MASS_CHANGE, false);
        assertThrows(PlatformException.Conflict.class, () -> env.b1Org.massChange(rows, null, true, f.e.user), "switch off");
        cfg.values.put(HcmB1Config.MASS_CHANGE, true);

        // HCM-023: custom fields are typed, declared, and shown by read level
        assertThrows(PlatformException.Invalid.class, () -> f.edit(f.get(HcmDocTypes.EMPLOYEE, mia.number()), Map.of("customData", "LAPTOP=ABC"), f.e.user), "undefined key");
        f.ref("CUSTOM_FIELD", "LAPTOP", HcmFix.m("key", "LAPTOP", "label", "Laptop serial (demo)", "fieldType", "TEXT", "pattern", "[A-Z]{3}[0-9]{3}", "readLevel", "HR_ONLY"));
        f.ref("CUSTOM_FIELD", "BILLCODE", HcmFix.m("key", "BILLCODE", "label", "Client billing code (demo)", "fieldType", "CHOICE", "options", "A,B", "readLevel", "MANAGER_AND_HR"));
        assertThrows(PlatformException.Invalid.class, () -> f.edit(f.get(HcmDocTypes.EMPLOYEE, mia.number()), Map.of("customData", "LAPTOP=bad"), f.e.user), "format");
        assertThrows(PlatformException.Invalid.class, () -> f.edit(f.get(HcmDocTypes.EMPLOYEE, mia.number()), Map.of("customData", "BILLCODE=Z"), f.e.user), "choice");
        f.edit(f.get(HcmDocTypes.EMPLOYEE, mia.number()), Map.of("customData", "LAPTOP=ABC123\nBILLCODE=A"), f.e.user);
        Doc miaDoc = f.get(HcmDocTypes.EMPLOYEE, mia.number());
        assertTrue(Data.str(env.scope.redact(f.e.user, miaDoc).data(), "customData").contains("LAPTOP"), "HR sees everything");
        Doc forColleague = env.scope.redact(f.user("someone"), miaDoc);
        assertNull(Data.str(forColleague.data(), "customData"), "a colleague sees neither");
        assertTrue(((Map<?, ?>) forColleague.data().get("customAttributes")).isEmpty());
        Doc forManager = env.scope.redact(bossU, miaDoc);
        assertTrue(Data.str(forManager.data(), "customData").contains("BILLCODE") && !Data.str(forManager.data(), "customData").contains("LAPTOP"), "the manager sees the manager-level field only");
        cfg.values.put(HcmB1Config.CUSTOM_FIELDS, false);
        assertThrows(PlatformException.Invalid.class, () -> f.edit(f.get(HcmDocTypes.EMPLOYEE, anna.number()), Map.of("customData", "LAPTOP=ABC123"), f.e.user), "switch off: nothing can be stored");
        cfg.values.put(HcmB1Config.CUSTOM_FIELDS, true);

        // date of birth: HR and the person only
        f.edit(f.get(HcmDocTypes.EMPLOYEE, anna.number()), Map.of("dateOfBirth", "1990-05-17"), f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.edit(f.get(HcmDocTypes.EMPLOYEE, anna.number()), Map.of("dateOfBirth", "2999-01-01"), f.e.user));
        assertNull(env.scope.redact(f.user("someone"), f.get(HcmDocTypes.EMPLOYEE, anna.number())).data().get("dateOfBirth"), "a colleague does not see it");
        assertEquals("1990-05-17", Data.str(env.scope.redact(annaU, f.get(HcmDocTypes.EMPLOYEE, anna.number())).data(), "dateOfBirth"), "the person does");

        // HCM-014, 015: contacts and dependants are the person's own and HR's
        Doc c = f.doc(HcmB1Kinds.EMPCONTACT, HcmFix.m("employee", anna.number(), "contactType", "EMERGENCY_CONTACT", "contactName", "Kin (demo)", "relationship", "Sibling", "phone", "+91 98300 00000", "primary", true));
        assertThrows(PlatformException.Invalid.class, () -> f.doc(HcmB1Kinds.EMPCONTACT, HcmFix.m("employee", anna.number(), "contactType", "EMERGENCY_CONTACT", "contactName", "NoPhone")));
        assertThrows(PlatformException.Invalid.class, () -> f.doc(HcmB1Kinds.EMPCONTACT, HcmFix.m("employee", anna.number(), "contactType", "PERMANENT_ADDRESS")), "an address needs the address");
        f.doc(HcmB1Kinds.EMPCONTACT, HcmFix.m("employee", anna.number(), "contactType", "EMERGENCY_CONTACT", "contactName", "Kin Two (demo)", "phone", "+91 98300 11111", "primary", true));
        assertFalse(Data.bool(f.get(HcmB1Kinds.EMPCONTACT, c.number()).data(), "primary"), "one primary per type");
        assertFalse(env.scope.visible(f.user("someone"), c), "contacts: the person and HR only");
        assertTrue(env.scope.visible(annaU, c));
        assertThrows(PlatformException.Invalid.class, () -> f.doc(HcmB1Kinds.DEPENDANT, HcmFix.m("employee", anna.number(), "name", "Child (demo)", "relationship", "CHILD", "note", "id 123456789012")), "no identity numbers");
        f.doc(HcmB1Kinds.DEPENDANT, HcmFix.m("employee", anna.number(), "name", "Child (demo)", "relationship", "CHILD", "dateOfBirth", "2018-01-02"));
    }

    /** HCM-039 work schedules and HCM-033 accrual rules. */
    public static void schedule(ErpEnv env) {
        HcmFix f = new HcmFix(env);
        Doc anna = person(f, "Anna", "CC-1", null, "anna");
        f.ref(HcmDocTypes.LEAVE_TYPE, "ANNUAL", HcmFix.m("name", "Annual leave (test)", "annualDays", 18L));
        java.time.LocalDate mon = java.time.LocalDate.parse("2026-12-14"), sat = java.time.LocalDate.parse("2026-12-05"), sat2 = java.time.LocalDate.parse("2026-12-12");
        assertEquals(5, f.e.people.workingDays(mon, mon.plusDays(6), f.get(HcmDocTypes.EMPLOYEE, anna.number())), "Monday to Friday when nothing is configured");
        f.ref(HcmB1Kinds.R_WORK_SCHEDULE, "SAT13", HcmFix.m("name", "Alternate Saturdays (demo)", "weekdays", "MON,TUE,WED,THU,FRI", "saturdays", "1,3"));
        anna = f.edit(f.get(HcmDocTypes.EMPLOYEE, anna.number()), Map.of("workSchedule", "SAT13"), f.e.user);
        assertEquals(5, f.e.people.workingDays(mon, mon.plusDays(6), anna), "the schedule is ignored while the switch is off");
        on(env, HcmB1Config.SCHEDULES, HcmB1Config.ACCRUAL_RULES);
        assertTrue(f.e.people.isWorkingDay(sat, anna), "first Saturday works");
        assertFalse(f.e.people.isWorkingDay(sat2, anna), "second Saturday is off");
        assertTrue(f.e.people.isWorkingDay(java.time.LocalDate.parse("2026-12-19"), anna), "third Saturday works");
        assertEquals(6, f.e.people.workingDays(java.time.LocalDate.parse("2026-12-14"), java.time.LocalDate.parse("2026-12-20"), anna));
        // accrual: a waiting period then a tenure band
        f.ref(HcmB1Kinds.R_ACCRUAL_RULE, "AR1", HcmFix.m("leaveType", "ANNUAL", "minTenureMonths", 0L, "annualDays", 10L, "waitingMonths", 0L));
        f.ref(HcmB1Kinds.R_ACCRUAL_RULE, "AR2", HcmFix.m("leaveType", "ANNUAL", "minTenureMonths", 24L, "annualDays", 21L, "waitingMonths", 0L));
        Object ruled = HcmFix.row(f.e.people.leaveBalance(anna.number(), 2026), "ANNUAL").get("entitled");
        env.p.config().values.put(HcmB1Config.ACCRUAL_RULES, false);
        Object flat = HcmFix.row(f.e.people.leaveBalance(anna.number(), 2026), "ANNUAL").get("entitled");
        assertNotEquals(flat, ruled, "the rule replaces the flat entitlement only while the switch is on");
        env.p.config().values.put(HcmB1Config.ACCRUAL_RULES, true);
        assertEquals(ruled, HcmFix.row(f.e.people.leaveBalance(anna.number(), 2026), "ANNUAL").get("entitled"));
    }

    /** HCM-050 attendance, regularisation and HCM-040 compensatory time. */
    public static void time(ErpEnv env) {
        HcmFix f = new HcmFix(env);
        Doc boss = person(f, "Dev Boss", "CC-1", null, "dev.boss");
        Doc anna = person(f, "Anna", "CC-1", boss, "anna");
        Doc zed = person(f, "Zed", "CC-9", null, "zed");
        Principal bossU = f.user("dev.boss"), annaU = f.user("anna"), zedU = f.user("zed");
        f.ref(HcmDocTypes.LEAVE_TYPE, "ANNUAL", HcmFix.m("name", "Annual leave (test)", "annualDays", 18L));
        assertThrows(PlatformException.Conflict.class, () -> f.doc(HcmB1Kinds.ATTENDANCE, HcmFix.m("employee", anna.number(), "date", "2026-12-07", "mode", "OFFICE", "clockIn", "09:00")), "attendance is off by default");
        on(env, "hcm.attendance.enabled", "hcm.compoff.enabled");
        env.p.config().values.put(HcmB1Config.LATE_AFTER, "09:30");
        Doc a1 = f.doc(HcmB1Kinds.ATTENDANCE, HcmFix.m("employee", anna.number(), "date", "2026-12-08", "mode", "OFFICE", "clockIn", "09:00", "clockOut", "17:30"));
        assertEquals(510L, Data.lng(a1.data(), "minutes"));
        assertFalse(Boolean.TRUE.equals(a1.data().get("lateMark")));
        assertThrows(PlatformException.Invalid.class, () -> f.doc(HcmB1Kinds.ATTENDANCE, HcmFix.m("employee", anna.number(), "date", "2026-12-08", "mode", "WFH")), "one record per person and day");
        assertThrows(PlatformException.Invalid.class, () -> f.doc(HcmB1Kinds.ATTENDANCE, HcmFix.m("employee", anna.number(), "date", "2026-12-20", "mode", "WFH")), "no future dates");
        assertThrows(PlatformException.Invalid.class, () -> f.doc(HcmB1Kinds.ATTENDANCE, HcmFix.m("employee", anna.number(), "date", "2026-12-07", "mode", "WFH", "clockIn", "10:00", "clockOut", "09:00")));
        // regularisation by request and decision
        Doc rq = env.engine.create("hcm", HcmB1Kinds.ATTREG, HcmFix.m("employee", anna.number(), "date", "2026-12-07", "requestType", "REGULARISE", "clockIn", "10:00", "clockOut", "18:00", "reason", "badge failed"), null, annaU);
        assertThrows(PlatformException.Forbidden.class, () -> f.act(HcmB1Kinds.ATTREG, rq, "approve", annaU), "not one's own request");
        assertThrows(PlatformException.Forbidden.class, () -> f.act(HcmB1Kinds.ATTREG, rq, "approve", zedU), "only the manager decides");
        assertThrows(PlatformException.Forbidden.class, () -> env.engine.create("hcm", HcmB1Kinds.ATTREG, HcmFix.m("employee", zed.number(), "date", "2026-12-07", "requestType", "WFH", "reason", "x"), null, annaU), "not for someone else's record");
        assertThrows(PlatformException.Invalid.class, () -> env.engine.create("hcm", HcmB1Kinds.ATTREG, HcmFix.m("employee", anna.number(), "date", "2026-12-07", "requestType", "WFH", "reason", "dup"), null, annaU), "one open request per day");
        f.act(HcmB1Kinds.ATTREG, rq, "approve", bossU);
        Doc reg = env.hcmCore.all(HcmB1Kinds.ATTENDANCE).stream().filter(x -> "2026-12-07".equals(Data.str(x.data(), "date"))).findFirst().orElseThrow();
        assertEquals("REGULARISED", Data.str(reg.data(), "source"));
        assertEquals(Boolean.TRUE, reg.data().get("lateMark"), "10:00 is after the configured 09:30");
        List<Map<String, Object>> rep = env.b1Time.monthlyReport(bossU, "2026-12");
        assertTrue(rep.stream().anyMatch(r -> anna.number().equals(r.get("employee")) && Data.lng(r, "regularised") == 1 && Data.lng(r, "lateMarks") == 1));
        assertTrue(rep.stream().noneMatch(r -> zed.number().equals(r.get("employee"))), "the report shows only the people the caller may see");
        // comp-off: policy values are not built in
        Doc claim = env.engine.create("hcm", HcmB1Kinds.COMPOFF, HcmFix.m("employee", anna.number(), "workDate", "2026-12-05", "hours", 8, "reason", "release weekend"), null, annaU);
        assertThrows(PlatformException.Invalid.class, () -> env.engine.create("hcm", HcmB1Kinds.COMPOFF, HcmFix.m("employee", anna.number(), "workDate", "2026-12-07", "hours", 8, "reason", "weekday"), null, annaU), "a working day earns nothing");
        assertThrows(PlatformException.Conflict.class, () -> f.act(HcmB1Kinds.COMPOFF, claim, "approve", bossU), "no threshold configured: nothing is earned");
        env.p.config().values.put(HcmB1Config.COMPOFF_FULL_HOURS, 8L);
        env.p.config().values.put(HcmB1Config.COMPOFF_HALF_HOURS, 4L);
        env.p.config().values.put(HcmB1Config.COMPOFF_LEAVE_TYPE, "ANNUAL");
        env.p.config().values.put(HcmB1Config.COMPOFF_EXPIRY_DAYS, 60L);
        Doc done = f.act(HcmB1Kinds.COMPOFF, claim, "approve", bossU);
        assertEquals("1", Data.str(done.data(), "days"));
        assertNotNull(Data.str(done.data(), "adjustment"));
        assertEquals("2027-02-07", Data.str(done.data(), "expiresOn"));
        assertEquals(1, f.e.people.leaveBalance(anna.number(), 2026).isEmpty() ? 0 : 1);
    }

    /** HCM-069, 125, 109, 110, 108, 122, 111: exit interview and attrition, assets blocking completion, policies, announcements, celebrations, helpdesk, headcount budget, directory. */
    public static void service(ErpEnv env) {
        HcmFix f = new HcmFix(env);
        Doc boss = person(f, "Dev Boss", "CC-1", null, "dev.boss");
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", Map.of("dateOfBirth", "1990-12-15", "birthdayVisible", true));
        Doc raj = f.emp("Raj", "CC-2", boss.number(), "raj", Map.of("dateOfBirth", "1991-12-12"));
        Principal bossU = f.user("dev.boss"), annaU = f.user("anna"), rajU = f.user("raj");
        f.ref(HcmB1Kinds.R_ASSET_TYPE, "LAPTOP", HcmFix.m("name", "Laptop (demo)"));
        assertThrows(PlatformException.Conflict.class, () -> f.doc(HcmB1Kinds.EMPASSET, HcmFix.m("employee", anna.number(), "assetType", "LAPTOP", "description", "x", "issuedOn", "2026-12-01")), "off by default");
        on(env, "hcm.assets.enabled", "hcm.exit_interview.enabled", "hcm.policy.enabled", "hcm.announcements.enabled", "hcm.helpdesk.enabled", HcmB1Config.BIRTHDAYS, HcmB1Config.HC_BUDGET, HcmB1Config.DIRECTORY, HcmB1Config.ASSET_BLOCK);
        f.ref(HcmB1Kinds.R_EXIT_REASON, "OFFER", HcmFix.m("name", "Better offer (demo)", "kind", "VOLUNTARY"));
        // assets block resignation completion; completion after the last working day; exit interview scheduled by HR approval
        Doc asset = f.doc(HcmB1Kinds.EMPASSET, HcmFix.m("employee", anna.number(), "assetType", "LAPTOP", "description", "Laptop (demo)", "serialNo", "SN-1", "issuedOn", "2026-12-01"));
        assertThrows(PlatformException.Invalid.class, () -> f.doc(HcmB1Kinds.EMPASSET, HcmFix.m("employee", anna.number(), "assetType", "NOPE", "description", "x", "issuedOn", "2026-12-01")));
        env.p.config().values.put(HcmModuleConfig.Keys.NOTICE_DAYS_DEFAULT, 30L);
        Doc rs = f.doc(HcmDocTypes.RESIGNATION, HcmFix.m("employee", anna.number(), "submittedOn", "2026-12-09", "reason", "test"));
        f.act(HcmDocTypes.RESIGNATION, rs, "submit", annaU);
        f.act(HcmDocTypes.RESIGNATION, f.get(HcmDocTypes.RESIGNATION, rs.number()), "approve", HcmFix.m("lastDay", "2027-01-08"), bossU);
        f.act(HcmDocTypes.RESIGNATION, f.get(HcmDocTypes.RESIGNATION, rs.number()), "hrapprove", HcmFix.m("lastDay", "2027-01-08"), f.e.user);
        Doc xi = f.e.hcmCore.byField(HcmB1Kinds.EXITINT, "employee", anna.number()).get(0);
        assertEquals("SCHEDULED", xi.status());
        assertThrows(PlatformException.Conflict.class, () -> f.act(HcmDocTypes.RESIGNATION, f.get(HcmDocTypes.RESIGNATION, rs.number()), "complete", Map.of(), f.e.user), "not before the last working day");
        advanceTo(env, "2027-01-09");
        assertThrows(PlatformException.Conflict.class, () -> f.act(HcmDocTypes.RESIGNATION, f.get(HcmDocTypes.RESIGNATION, rs.number()), "complete", Map.of(), f.e.user), "the laptop is still out");
        f.act(HcmB1Kinds.EMPASSET, asset, "return", HcmFix.m("returnedOn", "2027-01-08"), f.e.user);
        f.act(HcmDocTypes.RESIGNATION, f.get(HcmDocTypes.RESIGNATION, rs.number()), "complete", Map.of(), f.e.user);
        assertEquals("COMPLETED", f.get(HcmDocTypes.RESIGNATION, rs.number()).status());
        assertEquals("TERMINATED", f.get(HcmDocTypes.EMPLOYEE, anna.number()).status(), "completion after the last working day ends employment");
        assertThrows(PlatformException.Invalid.class, () -> f.act(HcmB1Kinds.EXITINT, xi, "complete", f.e.user), "date and reason first");
        Doc xi2 = f.edit(f.get(HcmB1Kinds.EXITINT, xi.number()), Map.of("interviewDate", "2027-01-07", "reasonCode", "OFFER", "feedback", "private words"), f.e.user);
        f.act(HcmB1Kinds.EXITINT, xi2, "complete", f.e.user);
        assertTrue(env.scope.visible(f.e.user, f.get(HcmB1Kinds.EXITINT, xi.number())));
        assertFalse(env.scope.visible(bossU, f.get(HcmB1Kinds.EXITINT, xi.number())), "exit feedback is HR only");
        Map<String, Object> att = env.b1Service.attritionReport(LocalDate.parse("2027-01-01"), LocalDate.parse("2027-01-31"));
        assertEquals(1L, att.get("leavers"));
        assertEquals(1L, ((Map<?, ?>) att.get("byKind")).get("VOLUNTARY"));
        // policies
        Doc pol = f.doc(HcmB1Kinds.POLICY, HcmFix.m("title", "Code of conduct (demo)", "version", "1", "body", "text", "effectiveDate", "2027-01-09", "requiresAck", true));
        f.act(HcmB1Kinds.POLICY, pol, "publish", f.e.user);
        Map<String, Object> pr = env.b1Service.policyReport(pol.number());
        assertEquals(2L, pr.get("outstanding"), "boss and raj are active; anna has left");
        Doc ack = f.e.hcmCore.byField(HcmB1Kinds.POLICYACK, "employee", raj.number()).get(0);
        assertThrows(PlatformException.Forbidden.class, () -> f.act(HcmB1Kinds.POLICYACK, ack, "acknowledge", bossU), "only the person acknowledges");
        assertThrows(PlatformException.Invalid.class, () -> f.doc(HcmB1Kinds.POLICYACK, HcmFix.m("employee", raj.number(), "policy", pol.number())), "created by the system only");
        f.act(HcmB1Kinds.POLICYACK, ack, "acknowledge", rajU);
        assertEquals(1L, env.b1Service.policyReport(pol.number()).get("acknowledged"));
        env.p.config().values.put(HcmB1Config.POLICY_REACK_DAYS, 30L);
        assertEquals(0, env.b1Service.reack("system"));
        advanceTo(env, "2027-02-15");
        assertEquals(1, env.b1Service.reack("system"), "asked again after the configured days");
        assertEquals(0, env.b1Service.reack("system"), "once while it is pending");
        // announcements and celebrations
        Doc an = f.doc(HcmB1Kinds.ANNOUNCEMENT, HcmFix.m("title", "Town hall (demo)", "body", "Friday"));
        assertTrue(env.b1Service.currentAnnouncements().isEmpty(), "drafts are not shown");
        f.act(HcmB1Kinds.ANNOUNCEMENT, an, "publish", f.e.user);
        assertEquals(1, env.b1Service.currentAnnouncements().size());
        assertFalse(env.scope.visible(f.only("raj", "hcm.announcement.read"), f.doc(HcmB1Kinds.ANNOUNCEMENT, HcmFix.m("title", "Draft (demo)", "body", "x"))), "draft hidden from staff without the publish permission");
        // helpdesk
        f.ref(HcmB1Kinds.R_CASE_CATEGORY, "GEN", HcmFix.m("name", "General (demo)", "slaHours", 48L));
        Doc hc = env.engine.create("hcm", HcmB1Kinds.HRCASE, HcmFix.m("employee", raj.number(), "category", "GEN", "subject", "Payslip question", "description", "?", "confidential", true), null, rajU);
        assertEquals("2027-02-17", Data.str(hc.data(), "dueDate"), "service level from the category");
        assertThrows(PlatformException.Forbidden.class, () -> env.engine.create("hcm", HcmB1Kinds.HRCASE, HcmFix.m("employee", boss.number(), "category", "GEN", "subject", "x", "description", "y"), null, rajU), "raise for yourself");
        assertFalse(env.scope.visible(f.only("hh", "hcm.hrcase.read", "hcm.hrcase.handle"), hc), "a confidential case is not for other handlers");
        assertTrue(env.scope.visible(f.only("raj", "hcm.hrcase.read"), hc), "the person sees their own case");
        Doc hc2 = f.act(HcmB1Kinds.HRCASE, hc, "resolve", HcmFix.m("resolution", "answered"), f.e.user);
        assertEquals("RESOLVED", hc2.status());
        assertEquals(1L, env.b1Service.helpdeskReport().get("resolved"));
        f.act(HcmB1Kinds.HRCASE, hc2, "close", rajU);
        // headcount budget and directory
        f.ref(HcmB1Kinds.R_HC_BUDGET, "HB1", HcmFix.m("scope", "CC-1", "year", 2027L, "approvedHeads", 3L));
        Map<String, Object> hb = env.b1Service.headcountBudget(2027).get(0);
        assertEquals(1L, hb.get("filled"));
        assertEquals(2L, hb.get("open"));
        assertTrue(env.b1Service.directory("raj").stream().allMatch(r -> !r.containsKey("dateOfBirth")), "no personal data in the directory");
        assertEquals(1, env.b1Service.directory("raj").size());
        advanceTo(env, "2027-03-25");
        List<Map<String, Object>> cel = env.b1Service.celebrations();
        assertTrue(cel.stream().anyMatch(r -> raj.number().equals(r.get("employee")) && "ANNIVERSARY".equals(r.get("type")) && Data.lng(r, "years") == 2L), "work anniversary inside the window");
        assertTrue(cel.stream().noneMatch(r -> "BIRTHDAY".equals(r.get("type"))), "birthdays only for people who opted in and inside the window");
    }

    /** HCM-083, 082, 092, 075, 078, 077, 060. */
    public static void talent(ErpEnv env) {
        HcmFix f = new HcmFix(env);
        Doc boss = person(f, "Dev Boss", "CC-1", null, "dev.boss");
        Doc anna = person(f, "Anna", "CC-1", boss, "anna");
        Doc raj = person(f, "Raj", "CC-1", boss, "raj");
        Doc mia = person(f, "Mia", "CC-2", null, "mia");
        Doc lee = person(f, "Lee", "CC-2", null, "lee");
        Principal bossU = f.user("dev.boss"), annaU = f.user("anna"), rajU = f.user("raj"), miaU = f.user("mia"), leeU = f.user("lee");
        f.ref(HcmB1Kinds.R_TRAINING_BUDGET, "TB1", HcmFix.m("name", "Delivery training (demo)", "year", 2026L, "amountMinor", 100_000L));
        assertThrows(PlatformException.Conflict.class, () -> f.doc(HcmB1Kinds.PIP, HcmFix.m("employee", anna.number(), "reason", "r", "startDate", "2026-12-09", "endDate", "2027-01-09", "goals", "g")), "off by default");
        on(env, "hcm.training_requests.enabled", "hcm.learning_plans.enabled", "hcm.mentoring.enabled", "hcm.feedback360.enabled", "hcm.pip.enabled", "hcm.project_feedback.enabled", "hcm.referrals.enabled", HcmB1Config.TRAIN_BUDGET_CHECK);
        // training and budget
        Doc t1 = env.engine.create("hcm", HcmB1Kinds.TRAINREQ, HcmFix.m("employee", anna.number(), "title", "Cloud course (demo)", "budget", "TB1", "costMinor", 70_000L, "justification", "project need"), null, annaU);
        Doc t2 = env.engine.create("hcm", HcmB1Kinds.TRAINREQ, HcmFix.m("employee", raj.number(), "title", "Another (demo)", "budget", "TB1", "costMinor", 40_000L, "justification", "project need"), null, rajU);
        assertThrows(PlatformException.Forbidden.class, () -> f.act(HcmB1Kinds.TRAINREQ, t1, "approve", annaU), "not your own");
        assertThrows(PlatformException.Forbidden.class, () -> f.act(HcmB1Kinds.TRAINREQ, t1, "approve", miaU), "not your team");
        f.act(HcmB1Kinds.TRAINREQ, t1, "approve", bossU);
        assertThrows(PlatformException.Conflict.class, () -> f.act(HcmB1Kinds.TRAINREQ, t2, "approve", bossU), "budget would be exceeded");
        assertEquals(30_000L, Data.lng(env.b1Talent.trainingReport().get(0), "remainingMinor"));
        f.act(HcmB1Kinds.TRAINREQ, f.get(HcmB1Kinds.TRAINREQ, t1.number()), "complete", HcmFix.m("completedOn", "2026-12-09"), f.e.user);
        // mentoring
        f.ref(HcmB1Kinds.R_MENTOR_PROFILE, mia.number(), HcmFix.m("areas", "Cloud, Agile", "maxMentees", 1L));
        assertEquals(1, env.b1Talent.mentorMatch("cloud", anna.number()).size());
        Doc mp = f.doc(HcmB1Kinds.MENTORSHIP, HcmFix.m("mentor", mia.number(), "mentee", anna.number(), "focus", "Cloud"));
        f.act(HcmB1Kinds.MENTORSHIP, mp, "activate", HcmFix.m("startDate", "2026-12-09"), f.e.user);
        Doc mp2 = f.doc(HcmB1Kinds.MENTORSHIP, HcmFix.m("mentor", mia.number(), "mentee", raj.number()));
        assertThrows(PlatformException.Conflict.class, () -> f.act(HcmB1Kinds.MENTORSHIP, mp2, "activate", HcmFix.m("startDate", "2026-12-09"), f.e.user), "mentor at capacity");
        assertTrue(env.b1Talent.mentorMatch("cloud", raj.number()).isEmpty(), "no room left");
        assertThrows(PlatformException.Invalid.class, () -> f.doc(HcmB1Kinds.MENTORSHIP, HcmFix.m("mentor", anna.number(), "mentee", anna.number())));
        // 360: anonymity
        env.p.config().values.put(HcmB1Config.FB360_MIN_RATERS, 2L);
        assertThrows(PlatformException.Invalid.class, () -> f.doc(HcmB1Kinds.FB360, HcmFix.m("employee", anna.number(), "cycle", "H2", "raters", raj.number())), "too few raters to stay anonymous");
        Doc round = f.doc(HcmB1Kinds.FB360, HcmFix.m("employee", anna.number(), "cycle", "H2 (demo)", "raters", raj.number() + "," + mia.number()));
        assertThrows(PlatformException.Forbidden.class, () -> env.engine.create("hcm", HcmB1Kinds.FB360RESP, HcmFix.m("feedback", round.number(), "score", 4), null, leeU), "not a rater");
        env.engine.create("hcm", HcmB1Kinds.FB360RESP, HcmFix.m("feedback", round.number(), "score", 4, "comment", "solid"), null, rajU);
        assertThrows(PlatformException.Conflict.class, () -> env.engine.create("hcm", HcmB1Kinds.FB360RESP, HcmFix.m("feedback", round.number(), "score", 5), null, rajU), "once");
        assertThrows(PlatformException.Conflict.class, () -> env.b1Talent.fbResults(round.number()), "one answer is not anonymous");
        env.engine.create("hcm", HcmB1Kinds.FB360RESP, HcmFix.m("feedback", round.number(), "score", 5, "comment", "great"), null, miaU);
        Map<String, Object> res = env.b1Talent.fbResults(round.number());
        assertEquals(4.5, (Double) res.get("averageScore"));
        assertFalse(String.valueOf(res).contains(raj.number()) || String.valueOf(res).contains(mia.number()), "no rater identity in the results");
        Doc resp = env.hcmCore.all(HcmB1Kinds.FB360RESP).get(0);
        assertFalse(env.scope.visible(bossU, resp), "raw answers are visible to the rater only");
        // PIP
        assertThrows(PlatformException.Forbidden.class, () -> env.engine.create("hcm", HcmB1Kinds.PIP, HcmFix.m("employee", anna.number(), "reason", "r", "startDate", "2026-12-09", "endDate", "2027-01-09", "goals", "g"), null, annaU), "not for yourself");
        Doc pip = env.engine.create("hcm", HcmB1Kinds.PIP, HcmFix.m("employee", anna.number(), "reason", "r", "startDate", "2026-12-09", "endDate", "2027-01-09", "goals", "g"), null, bossU);
        assertThrows(PlatformException.Conflict.class, () -> f.doc(HcmB1Kinds.PIP, HcmFix.m("employee", anna.number(), "reason", "r2", "startDate", "2026-12-09", "endDate", "2027-01-09", "goals", "g")), "one active plan");
        assertFalse(env.scope.visible(leeU, pip), "a plan is visible to the person, the manager line and HR only");
        assertThrows(PlatformException.Forbidden.class, () -> f.act(HcmB1Kinds.PIP, pip, "succeed", HcmFix.m("outcome", "ok"), annaU));
        // project feedback and inputs
        env.engine.create("hcm", HcmB1Kinds.PROJFEEDBACK, HcmFix.m("employee", anna.number(), "project", "PJ-0001", "periodEnd", "2026-11-30", "rating", 4), null, miaU);
        env.engine.create("hcm", HcmB1Kinds.PROJFEEDBACK, HcmFix.m("employee", anna.number(), "project", "PJ-0002", "periodEnd", "2026-12-01", "rating", 5), null, leeU);
        assertThrows(PlatformException.Invalid.class, () -> env.engine.create("hcm", HcmB1Kinds.PROJFEEDBACK, HcmFix.m("employee", anna.number(), "project", "PJ-0001", "periodEnd", "2026-11-30", "rating", 5), null, annaU), "no self rating");
        Map<String, Object> inp = env.b1Talent.performanceInputs(bossU).stream().filter(r -> anna.number().equals(r.get("employee"))).findFirst().orElseThrow();
        assertEquals(2L, inp.get("projectFeedbackCount"));
        assertEquals(4.5, inp.get("projectRatingAverage"));
        assertEquals(1L, inp.get("trainingsCompleted"));
        assertEquals(Boolean.TRUE, inp.get("improvementPlanOpen"));
        assertTrue(env.b1Talent.performanceInputs(bossU).stream().noneMatch(r -> mia.number().equals(r.get("employee"))), "only people the caller may see");
        // referrals
        env.p.config().values.put(HcmB1Config.REFERRAL_BONUS, 500_000L);
        env.p.config().values.put(HcmB1Config.REFERRAL_AFTER_DAYS, 90L);
        Doc rf = env.engine.create("hcm", HcmB1Kinds.REFERRAL, HcmFix.m("referrer", anna.number(), "candidateName", "Cand (demo)", "candidateEmail", "Cand@Example.org", "role", "Consultant"), null, annaU);
        assertThrows(PlatformException.Conflict.class, () -> env.engine.create("hcm", HcmB1Kinds.REFERRAL, HcmFix.m("referrer", raj.number(), "candidateName", "Cand", "candidateEmail", "cand@example.org", "role", "x"), null, rajU), "duplicate candidate");
        assertThrows(PlatformException.Invalid.class, () -> env.engine.create("hcm", HcmB1Kinds.REFERRAL, HcmFix.m("referrer", raj.number(), "candidateName", "C2", "candidateEmail", "nope", "role", "x"), null, rajU));
        Doc hired = f.act(HcmB1Kinds.REFERRAL, rf, "hire", HcmFix.m("hiredOn", "2026-12-09"), f.e.user);
        assertEquals("2027-03-09", Data.str(hired.data(), "bonusDueOn"));
        assertTrue(((List<?>) env.b1Talent.referralReport().get("bonusPayable")).isEmpty(), "not payable yet");
        advanceTo(env, "2027-03-10");
        assertEquals(1, ((List<?>) env.b1Talent.referralReport().get("bonusPayable")).size());
        // learning plan
        f.doc(HcmB1Kinds.LEARNPLAN, HcmFix.m("employee", raj.number(), "title", "Cloud path (demo)", "items", "A\nB"));
    }

    /** HCM-013, 115, 116, 118, 061, 063, 065, 101, 088, 098 (non-statutory parts, behind switches). */
    public static void privacy(ErpEnv env) {
        HcmFix f = new HcmFix(env);
        Doc boss = person(f, "Dev Boss", "CC-1", null, "dev.boss");
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", Map.of("grade", "G2"));
        Doc raj = person(f, "Raj", "CC-1", boss, "raj");
        Principal bossU = f.user("dev.boss"), annaU = f.user("anna"), rajU = f.user("raj");
        assertThrows(PlatformException.Conflict.class, () -> f.doc(HcmB1Kinds.EMPBANK, HcmFix.m("employee", anna.number(), "holderName", "Anna", "bankName", "B", "accountNumber", "12345678")), "off by default");
        on(env, "hcm.bank.enabled", "hcm.consent.enabled", "hcm.dsar.enabled", "hcm.grievance.enabled", "hcm.bgv.enabled", "hcm.forms.enabled", "hcm.travel.enabled", "hcm.incentives.enabled", "hcm.benefits.enabled", "hcm.dependants.enabled");
        // bank: own or HR, masked, one primary
        assertThrows(PlatformException.Forbidden.class, () -> env.engine.create("hcm", HcmB1Kinds.EMPBANK, HcmFix.m("employee", anna.number(), "holderName", "Anna", "bankName", "B", "accountNumber", "12345678"), null, rajU), "not for someone else");
        assertThrows(PlatformException.Invalid.class, () -> env.engine.create("hcm", HcmB1Kinds.EMPBANK, HcmFix.m("employee", anna.number(), "holderName", "Anna", "bankName", "B", "accountNumber", "12"), null, annaU));
        Doc bank = env.engine.create("hcm", HcmB1Kinds.EMPBANK, HcmFix.m("employee", anna.number(), "holderName", "Anna", "bankName", "B (demo)", "accountNumber", "1234 5678 9012", "primary", true), null, annaU);
        assertEquals("123456789012", Data.str(bank.data(), "accountNumber"));
        assertFalse(env.scope.visible(bossU, bank), "a manager does not see bank details");
        Principal noReveal = f.only("hr", "hcm.empbank.read");
        assertEquals("********9012", Data.str(env.scope.redact(noReveal, bank).data(), "accountNumber"));
        assertEquals("123456789012", Data.str(env.scope.redact(f.e.user, bank).data(), "accountNumber"), "revealed to holders of the permission");
        assertThrows(PlatformException.Conflict.class, () -> env.engine.create("hcm", HcmB1Kinds.EMPBANK, HcmFix.m("employee", anna.number(), "holderName", "Anna", "bankName", "B2", "accountNumber", "99999999", "primary", true), null, annaU));
        // consent, background check
        f.ref(HcmB1Kinds.R_CONSENT_PURPOSE, "BGV", HcmFix.m("name", "Background check (demo)", "description", "verify employment history"));
        f.ref(HcmB1Kinds.R_BGV_CHECK, "EMP", HcmFix.m("name", "Employment history (demo)"));
        assertThrows(PlatformException.Forbidden.class, () -> env.engine.create("hcm", HcmB1Kinds.CONSENT, HcmFix.m("employee", anna.number(), "purpose", "BGV", "givenOn", "2026-12-09"), null, rajU));
        Doc cn = env.engine.create("hcm", HcmB1Kinds.CONSENT, HcmFix.m("employee", anna.number(), "purpose", "BGV", "givenOn", "2026-12-09"), null, annaU);
        Doc bg = f.doc(HcmB1Kinds.BGV, HcmFix.m("employee", anna.number(), "checkType", "EMP", "consent", cn.number(), "requestedOn", "2026-12-09"));
        f.act(HcmB1Kinds.CONSENT, cn, "withdraw", annaU);
        assertThrows(PlatformException.Conflict.class, () -> f.doc(HcmB1Kinds.BGV, HcmFix.m("employee", anna.number(), "checkType", "EMP", "consent", cn.number(), "requestedOn", "2026-12-09")), "withdrawn consent stops a new check");
        f.act(HcmB1Kinds.BGV, bg, "clear", HcmFix.m("result", "clear"), f.e.user);
        // DSAR
        env.p.config().values.put(HcmB1Config.DSAR_DAYS, 30L);
        Doc ds = f.doc(HcmB1Kinds.DSAR, HcmFix.m("employee", anna.number(), "requestType", "ACCESS", "receivedOn", "2026-12-09"));
        assertEquals("2027-01-08", Data.str(ds.data(), "dueOn"));
        assertTrue(env.b1Privacy.dsarOverdue().isEmpty());
        advanceTo(env, "2027-01-20");
        assertEquals(1, env.b1Privacy.dsarOverdue().size());
        f.act(HcmB1Kinds.DSAR, ds, "fulfil", HcmFix.m("response", "export sent"), f.e.user);
        assertTrue(env.b1Privacy.dsarOverdue().isEmpty());
        // grievance: complainant and managers only
        Doc gv = env.engine.create("hcm", HcmB1Kinds.GRIEVANCE, HcmFix.m("employee", anna.number(), "category", "CONDUCT", "description", "details"), null, annaU);
        assertFalse(env.scope.visible(f.only("hrx", "hcm.grievance.read", "hcm.scope.all"), gv), "managers and HR without the grievance permission do not see it");
        assertTrue(env.scope.visible(annaU, gv));
        assertThrows(PlatformException.Invalid.class, () -> f.act(HcmB1Kinds.GRIEVANCE, gv, "investigate", HcmFix.m("investigator", anna.number()), f.e.user), "not the complainant");
        f.act(HcmB1Kinds.GRIEVANCE, gv, "investigate", HcmFix.m("investigator", boss.number()), f.e.user);
        // forms
        f.ref(HcmB1Kinds.R_FORM_DEF, "JOIN", HcmFix.m("name", "Joining form (demo)", "fields", "city|City|TEXT|Y\nchildren|Children|NUMBER|N\njoined|Joined|DATE|N", "signature", true));
        assertThrows(PlatformException.Invalid.class, () -> env.engine.create("hcm", HcmB1Kinds.FORMSUB, HcmFix.m("employee", anna.number(), "form", "JOIN", "answers", "children=x", "signedName", "Someone Else"), null, annaU), "required, typed and signed");
        Doc fs = env.engine.create("hcm", HcmB1Kinds.FORMSUB, HcmFix.m("employee", anna.number(), "form", "JOIN", "answers", "city=Pune\nchildren=2", "signedName", "Anna (demo)"), null, annaU);
        assertNotNull(Data.str(fs.data(), "signedOn"));
        assertThrows(PlatformException.Forbidden.class, () -> f.act(HcmB1Kinds.FORMSUB, fs, "accept", annaU), "not your own");
        // travel
        f.ref(HcmB1Kinds.R_TRAVEL_POLICY, "STD", HcmFix.m("name", "Standard (demo)", "maxPerDayMinor", 10_000L));
        assertThrows(PlatformException.Invalid.class, () -> env.engine.create("hcm", HcmB1Kinds.TRAVELREQ, HcmFix.m("employee", anna.number(), "purpose", "client", "fromCity", "A", "toCity", "B", "departDate", "2027-02-01", "returnDate", "2027-02-02", "policy", "STD", "estimateMinor", 30_000L, "currency", "XXX"), null, annaU), "above the limit without a reason");
        Doc tr = env.engine.create("hcm", HcmB1Kinds.TRAVELREQ, HcmFix.m("employee", anna.number(), "purpose", "client", "fromCity", "A", "toCity", "B", "departDate", "2027-02-01", "returnDate", "2027-02-02", "policy", "STD", "estimateMinor", 20_000L, "currency", "XXX"), null, annaU);
        assertThrows(PlatformException.Forbidden.class, () -> f.act(HcmB1Kinds.TRAVELREQ, tr, "approve", annaU));
        Doc tra = f.act(HcmB1Kinds.TRAVELREQ, tr, "approve", bossU);
        assertEquals("CLAIMED", f.act(HcmB1Kinds.TRAVELREQ, tra, "claimed", HcmFix.m("expenseClaim", "EC-1"), annaU).status());
        // incentive
        f.ref(HcmB1Kinds.R_INCENTIVE_PLAN, "IP", HcmFix.m("name", "Plan (demo)", "capPct", 150L));
        Doc inc = f.doc(HcmB1Kinds.INCENTIVE, HcmFix.m("employee", anna.number(), "plan", "IP", "period", "H2", "targetMinor", 100_000L, "achievementPct", 180L));
        assertEquals(150_000L, Data.lng(inc.data(), "payoutMinor"), "limited by the plan cap");
        assertFalse(env.scope.visible(rajU, inc));
        // benefits
        f.ref(HcmB1Kinds.R_BENEFIT_PLAN, "HLTH", HcmFix.m("name", "Health (demo)", "maxDependants", 1L, "eligibleGrades", "G2,G3", "windowTo", "2027-12-31"));
        Doc dep = env.engine.create("hcm", HcmB1Kinds.DEPENDANT, HcmFix.m("employee", anna.number(), "name", "Child", "relationship", "CHILD"), null, annaU);
        assertThrows(PlatformException.Conflict.class, () -> env.engine.create("hcm", HcmB1Kinds.BENEFITENROL, HcmFix.m("employee", raj.number(), "plan", "HLTH"), null, rajU), "grade not eligible");
        Doc be = env.engine.create("hcm", HcmB1Kinds.BENEFITENROL, HcmFix.m("employee", anna.number(), "plan", "HLTH", "dependants", dep.number()), null, annaU);
        assertThrows(PlatformException.Conflict.class, () -> env.engine.create("hcm", HcmB1Kinds.BENEFITENROL, HcmFix.m("employee", anna.number(), "plan", "HLTH"), null, annaU), "one enrolment per plan");
        assertEquals("ENROLLED", be.status());
    }

    /** HCM-022 rules engine SET and @field compare, HCM-126 lifecycle trail, HCM-096 workforce projection. */
    public static void rulesAndTrail(ErpEnv env) {
        HcmFix f = new HcmFix(env);
        Doc boss = person(f, "Dev Boss", "CC-1", null, "dev.boss");
        Doc anna = person(f, "Anna", "CC-1", boss, "anna");
        Principal bossU = f.user("dev.boss"), leeU = f.user("lee");
        // rules: SET is ignored while the switch is off
        f.ref(HcmDocTypes.R_HR_RULE, "RS1", HcmFix.m("name", "Default department (demo)", "docKind", "EMPLOYEE", "event", "SAVE", "field", "costCentre", "op", "EQ", "value", "CC-7", "outcome", "SET", "message", "default", "setField", "department", "setValue", "Delivery"));
        f.ref(HcmDocTypes.R_HR_RULE, "RS2", HcmFix.m("name", "Grade equals position title (demo)", "docKind", "EMPLOYEE", "event", "SAVE", "field", "grade", "op", "EQ", "value", "@position", "outcome", "FLAG", "message", "grade equals position"));
        Doc c1 = f.emp("Cee", "CC-7", null, "cee", Map.of("grade", "Staff"));
        assertNull(Data.str(f.get(HcmDocTypes.EMPLOYEE, c1.number()).data(), "department"), "SET does nothing while hcm.rules.set_actions_enabled is off");
        assertNull(f.get(HcmDocTypes.EMPLOYEE, c1.number()).data().get("ruleFlags"), "@field comparison is off too");
        on(env, HcmB1Config.RULES_SET);
        Doc c2 = f.emp("Dee", "CC-7", null, "dee", Map.of("grade", "Staff"));
        assertEquals("Delivery", Data.str(f.get(HcmDocTypes.EMPLOYEE, c2.number()).data(), "department"), "SET writes the value");
        assertNotNull(f.get(HcmDocTypes.EMPLOYEE, c2.number()).data().get("ruleFlags"), "grade 'Staff' equals position 'Staff': the @position comparison flags it");
        f.ref(HcmDocTypes.R_HR_RULE, "RS3", HcmFix.m("name", "Never write identity (demo)", "docKind", "EMPLOYEE", "event", "SAVE", "field", "costCentre", "op", "EQ", "value", "CC-8", "outcome", "SET", "message", "x", "setField", "status", "setValue", "TERMINATED"));
        Doc c3 = f.emp("Eve", "CC-8", null, "eve", Map.of());
        assertEquals("ACTIVE", f.get(HcmDocTypes.EMPLOYEE, c3.number()).status(), "status is never written by a rule");
        // lifecycle trail
        assertThrows(PlatformException.Conflict.class, () -> env.b1Service.lifecycle(bossU, anna.number()), "off by default");
        on(env, HcmB1Config.LIFECYCLE, "hcm.assets.enabled");
        f.ref(HcmB1Kinds.R_ASSET_TYPE, "LAPTOP", HcmFix.m("name", "Laptop (demo)"));
        f.doc(HcmB1Kinds.EMPASSET, HcmFix.m("employee", anna.number(), "assetType", "LAPTOP", "description", "Laptop", "issuedOn", "2026-12-01"));
        f.act(HcmDocTypes.EMPLOYEE, f.get(HcmDocTypes.EMPLOYEE, anna.number()), "changejob", HcmFix.m("effectiveDate", "2026-12-09", "changeType", "TRANSFER", "costCentre", "CC-2"), f.e.user);
        List<Map<String, Object>> trail = env.b1Service.lifecycle(bossU, anna.number());
        assertEquals("EMPLOYEE", trail.get(0).get("kind"));
        assertTrue(trail.stream().anyMatch(r -> "JOBHISTORY".equals(r.get("kind"))), "the job change is on the timeline");
        assertTrue(trail.stream().anyMatch(r -> "EMPASSET".equals(r.get("kind"))));
        assertThrows(PlatformException.Forbidden.class, () -> env.b1Service.lifecycle(f.user("lee"), anna.number()), "not for people outside the line");
        // projection
        on(env, HcmB1Config.WORKFORCE_FORECAST);
        long start = env.hcmCore.all(HcmDocTypes.EMPLOYEE, "ACTIVE").size();
        f.ref(HcmB1Kinds.R_PLAN_SCENARIO, "GROW", HcmFix.m("name", "Growth (demo)", "months", 3L, "monthlyHires", 2L, "monthlyAttritionBp", 0L));
        List<Map<String, Object>> fc = env.b1Service.forecast("GROW");
        assertEquals(3, fc.size());
        assertEquals(start + 6, Data.lng(fc.get(2), "headcount"));
        assertNull(fc.get(0).get("cost"), "no cost without the planner's own assumption");
        f.ref(HcmB1Kinds.R_PLAN_SCENARIO, "COST", HcmFix.m("name", "Cost (demo)", "months", 2L, "monthlyHires", 1L, "monthlyAttritionBp", 0L, "startHeads", 10L, "avgMonthlyCost", 1000L, "costPerHire", 500L));
        List<Map<String, Object>> cf = env.b1Service.forecast("COST");
        assertEquals(11 * 1000 + 500, Data.lng(cf.get(0), "cost"));
        assertEquals(11 * 1000 + 500 + 12 * 1000 + 500, Data.lng(cf.get(1), "cumulativeCost"));
        f.ref(HcmB1Kinds.R_PLAN_SCENARIO, "BAD", HcmFix.m("name", "Bad (demo)", "months", 3L, "monthlyAttritionBp", 20_000L));
        assertThrows(PlatformException.Invalid.class, () -> env.b1Service.forecast("BAD"));
        assertNotNull(leeU);
    }

    @Test void rulesAndTrailInMemory() { rulesAndTrail(inMem()); }

    @Test void privacyInMemory() { privacy(inMem()); }

    @Test void talentInMemory() { talent(inMem()); }

    @Test void serviceInMemory() { service(inMem()); }

    @Test void timeInMemory() { time(inMem()); }

    @Test void scheduleInMemory() { schedule(inMem()); }

    @Test void orgPeopleInMemory() { orgPeople(inMem()); }

    @Test void orgInMemory() { org(inMem()); }

    static ErpEnv inMem() { return ErpEnv.inMemory(new TestEnv.MutableClock(java.time.Instant.parse("2026-12-09T05:00:00Z"))); }
}
