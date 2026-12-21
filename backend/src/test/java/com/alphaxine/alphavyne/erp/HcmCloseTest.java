package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.hcm.api.ComplianceAlertChannel;
import com.alphaxine.alphavyne.hcm.internal.service.HcmJobs;
import com.alphaxine.alphavyne.hcm.internal.service.LogOnlyAlertChannel;
import com.alphaxine.alphavyne.platform.cluster.internal.JobScheduler;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryClusterLock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** HCM close-out over the real services (clock 2026-11-19): leave accrual, carry-over and team calendar (HCM-022), career path (HCM-018), compliance expiry alerts as a job (HCM-020), self-service contact edit (HCM-004). */
class HcmCloseTest {
    static Map<String, Object> m(Object... kv) { return ErpEnv.m(kv); }

    @SuppressWarnings("unchecked")
    static Map<String, Object> row(Map<String, Object> bal, String type) {
        return ((List<Map<String, Object>>) bal.get("rows")).stream().filter(r -> type.equals(r.get("leaveType"))).findFirst().orElseThrow();
    }

    Doc leave(HcmFix f, Doc emp, String type, String from, String to, Principal by) {
        return f.e.engine.create("hcm", "LEAVEREQUEST", m("employee", emp.number(), "leaveType", type, "fromDate", from, "toDate", to), null, by);
    }

    @Test void leaveAccruesMonthlyCarriesOverUnusedDaysUpToTheLimitAndChecksTheBalanceAsOfTheStartDate() {
        HcmFix f = new HcmFix();
        f.ref("LEAVE_TYPE", "VAC", m("name", "Vacation (test)", "annualDays", 12L, "accrual", "MONTHLY", "carryOverDays", 3L, "proRata", false, "carryOverExpiryMonths", 0L));
        f.ref("LEAVE_TYPE", "UP", m("name", "Upfront (test)", "annualDays", 12L));
        Doc boss = f.emp("Boss", "CC-1", null, "boss", m());
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", m());
        Principal bossU = f.user("boss"), annaU = f.user("anna");
        // last year: 5 working days taken of 12; 7 unused, the carry-over limit is 3
        Doc old = leave(f, anna, "VAC", "2025-06-02", "2025-06-06", annaU);
        f.act("LEAVEREQUEST", old, "submit", annaU);
        f.act("LEAVEREQUEST", old, "approve", bossU);
        Map<String, Object> bal = f.e.people.leaveBalance(anna.number(), 2026);
        Map<String, Object> vac = row(bal, "VAC");
        assertEquals("12", vac.get("entitled")); assertEquals("11", vac.get("accrued"), "12 x 11 months / 12 on 2026-11-19"); assertEquals(3L, vac.get("carriedIn"));
        assertEquals("14", vac.get("available"), "11 accrued + 3 carried, nothing taken yet");
        assertEquals("12", row(bal, "UP").get("accrued"), "an upfront type has the whole year"); assertEquals(0L, row(bal, "UP").get("carriedIn"));
        // in January only one twelfth plus the carried days are there: 4 days fit, 5 do not
        Doc five = leave(f, anna, "VAC", "2026-01-05", "2026-01-09", annaU);
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> f.act("LEAVEREQUEST", five, "submit", annaU));
        assertTrue(String.valueOf(ex.getMessage()).contains("1 accrued") || ex.errors().toString().contains("1 accrued"), "the refusal explains the accrual: " + ex.errors());
        Doc four = leave(f, anna, "VAC", "2026-01-12", "2026-01-15", annaU);
        assertEquals("SUBMITTED", f.act("LEAVEREQUEST", four, "submit", annaU).status());
        // the same five days in December are fine: twelve twelfths have accrued by then
        Doc dec = leave(f, anna, "VAC", "2026-12-07", "2026-12-11", annaU);
        assertEquals("SUBMITTED", f.act("LEAVEREQUEST", dec, "submit", annaU).status());
    }

    @Test void theTeamLeaveCalendarShowsWhoIsAwayWithinTheCallersScope() {
        HcmFix f = new HcmFix();
        f.ref("LEAVE_TYPE", "VAC", m("name", "Vacation (test)", "annualDays", 20L));
        Doc boss = f.emp("Boss", "CC-1", null, "boss", m());
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", m());
        Doc ben = f.emp("Ben", "CC-1", boss.number(), "ben", m());
        Doc other = f.emp("Other", "CC-2", null, "other", m());
        Principal bossU = f.user("boss"), annaU = f.user("anna"), benU = f.user("ben"), otherU = f.user("other");
        Doc a = leave(f, anna, "VAC", "2026-11-23", "2026-11-25", annaU); f.act("LEAVEREQUEST", a, "submit", annaU); f.act("LEAVEREQUEST", a, "approve", bossU);
        Doc b = leave(f, ben, "VAC", "2026-11-24", "2026-11-24", benU); f.act("LEAVEREQUEST", b, "submit", benU);   // waiting, not counted as away
        Doc o = leave(f, other, "VAC", "2026-11-23", "2026-11-23", otherU); f.act("LEAVEREQUEST", o, "submit", otherU);
        Map<String, Object> cal = f.e.self.leaveCalendar(bossU, LocalDate.parse("2026-11-22"), LocalDate.parse("2026-11-28"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) cal.get("rows");
        assertEquals(List.of(anna.number(), ben.number()), rows.stream().map(r -> (String) r.get("employee")).toList(), "the boss sees the team, not the other department");
        @SuppressWarnings("unchecked") Map<String, Long> away = (Map<String, Long>) cal.get("awayPerDay");
        assertEquals(1L, (long) away.get("2026-11-23")); assertEquals(1L, (long) away.get("2026-11-24"), "only approved leave counts"); assertEquals(0L, (long) away.get("2026-11-26"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> mine = (List<Map<String, Object>>) f.e.self.leaveCalendar(benU, LocalDate.parse("2026-11-22"), LocalDate.parse("2026-11-28")).get("rows");
        assertEquals(1, mine.size(), "a person without reports sees only their own leave");
        assertThrows(PlatformException.Invalid.class, () -> f.e.self.leaveCalendar(bossU, LocalDate.parse("2026-01-01"), LocalDate.parse("2026-06-30")), "at most 62 days");
        assertEquals(3, f.e.self.leaveCalendar(f.e.user, LocalDate.parse("2026-11-22"), LocalDate.parse("2026-11-28")).get("rows") instanceof List<?> l ? l.size() : 0, "HR with hcm.scope.all sees everyone");
    }

    @Test void theCareerPathGraphFollowsConfiguredNextPositionsAndShowsTheGapToEachStep() {
        HcmFix f = new HcmFix();
        f.ref("COMPETENCY", "SAP-FI", m("name", "SAP Finance (test)"));
        f.ref("COMPETENCY", "LEAD", m("name", "Leadership (test)"));
        Doc junior = f.doc("POSITION", m("title", "Junior consultant (demo)", "companyCode", "1000", "costCentre", "CC-1", "headcount", 5L));
        Doc senior = f.doc("POSITION", m("title", "Senior consultant (demo)", "companyCode", "1000", "costCentre", "CC-1", "headcount", 3L));
        Doc lead = f.doc("POSITION", m("title", "Lead consultant (demo)", "companyCode", "1000", "costCentre", "CC-1", "headcount", 1L));
        Doc mgr = f.doc("POSITION", m("title", "Practice manager (demo)", "companyCode", "1000", "costCentre", "CC-1", "headcount", 1L));
        f.ref("ROLE_COMPETENCY", "SEN-FI", m("name", "Senior needs FI 3", "positionCode", senior.number(), "competency", "SAP-FI", "requiredLevel", 3L));
        f.ref("ROLE_COMPETENCY", "LEAD-FI", m("name", "Lead needs FI 4", "positionCode", lead.number(), "competency", "SAP-FI", "requiredLevel", 4L));
        f.ref("ROLE_COMPETENCY", "LEAD-LD", m("name", "Lead needs leadership 3", "positionCode", lead.number(), "competency", "LEAD", "requiredLevel", 3L));
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.update("hcm", "POSITION", junior.number(), m("title", "Junior consultant (demo)", "companyCode", "1000", "costCentre", "CC-1", "headcount", 5L, "nextPositions", "POS-9999999"), null, junior.version(), f.e.user), "a next step must exist");
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.update("hcm", "POSITION", junior.number(), m("title", "Junior consultant (demo)", "companyCode", "1000", "costCentre", "CC-1", "headcount", 5L, "nextPositions", junior.number()), null, junior.version(), f.e.user), "not its own next step");
        f.e.engine.update("hcm", "POSITION", junior.number(), m("title", "Junior consultant (demo)", "companyCode", "1000", "costCentre", "CC-1", "headcount", 5L, "nextPositions", senior.number()), null, junior.version(), f.e.user);
        f.e.engine.update("hcm", "POSITION", senior.number(), m("title", "Senior consultant (demo)", "companyCode", "1000", "costCentre", "CC-1", "headcount", 3L, "nextPositions", lead.number() + ", " + mgr.number()), null, senior.version(), f.e.user);
        f.e.engine.update("hcm", "POSITION", lead.number(), m("title", "Lead consultant (demo)", "companyCode", "1000", "costCentre", "CC-1", "headcount", 1L, "nextPositions", senior.number() + "," + mgr.number()), null, lead.version(), f.e.user);   // a loop back must not hang
        Doc anna = f.emp("Anna", "CC-1", null, "anna", m("positionCode", junior.number()));
        f.e.engine.create("hcm", "CASSESS", m("employee", anna.number(), "competency", "SAP-FI", "level", 3L, "assessedOn", "2026-10-01", "source", "SELF"), null, f.user("anna"));
        Map<String, Object> g = f.e.talent.careerPath(anna.number(), 3);
        @SuppressWarnings("unchecked") List<Map<String, Object>> nodes = (List<Map<String, Object>>) g.get("nodes");
        assertEquals(List.of(junior.number(), senior.number(), lead.number(), mgr.number()), nodes.stream().map(n -> (String) n.get("position")).toList(), "each position once, even with a loop");
        Map<String, Object> sn = nodes.get(1), ln = nodes.get(2);
        assertEquals(1L, ((Number) sn.get("depth")).longValue()); assertEquals(true, sn.get("ready"), "FI 3 is held");
        assertEquals(2L, ((Number) ln.get("gapCount")).longValue()); assertEquals(4L, ((Number) ln.get("gapLevels")).longValue(), "FI 4 vs 3 = 1, leadership 3 vs 0 = 3"); assertEquals(false, ln.get("ready"));
        assertEquals(0L, ((Number) nodes.get(3).get("requirements")).longValue(), "no requirements configured: shown, but not claimed as ready"); assertEquals(false, nodes.get(3).get("ready"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> edges = (List<Map<String, Object>>) g.get("edges");
        assertTrue(edges.stream().anyMatch(e -> junior.number().equals(e.get("from")) && senior.number().equals(e.get("to"))));
        assertEquals(2, ((List<?>) f.e.talent.careerPath(anna.number(), 1).get("nodes")).size(), "depth 1 stops after the first step");
        Doc nopos = f.emp("Nobody", "CC-1", null, "nobody", m());
        assertThrows(PlatformException.Invalid.class, () -> f.e.talent.careerPath(nopos.number(), 3));
    }

    @Test void expiringCertificationsRaiseOneTaskEachFromTheJobAndOfferTheAlertToTheChannels() {
        HcmFix f = new HcmFix();
        f.ref("COURSE", "SAFETY", m("name", "Safety (test)", "delivery", "SELF_PACED", "validityMonths", 10L));
        f.ref("COMPLIANCE_RULE", "SAFE-ALL", m("name", "Everybody takes safety (test)", "course", "SAFETY", "dueDays", 30L, "warnDays", 30L));
        Doc anna = f.emp("Anna", "CC-1", null, "anna", m());
        Doc ben = f.emp("Ben", "CC-1", null, "ben", m());
        // Anna completed on 2026-02-01: valid until 2026-12-01, 12 days away, inside the 30-day renewal window. Ben completed in June: valid until April 2027.
        for (Doc e : List.of(anna, ben)) {
            Doc enr = f.e.engine.create("hcm", "ENROLMENT", m("employee", e.number(), "course", "SAFETY"), null, f.e.user);
            f.act("ENROLMENT", enr, "complete", m("completedOn", e == anna ? "2026-02-01" : "2026-06-01"), f.e.user);
        }
        List<Map<String, Object>> sent = new ArrayList<>();
        ComplianceAlertChannel recorder = a -> { sent.add(a); return true; };
        HcmJobs.ComplianceSweep job = new HcmJobs.ComplianceSweep(new HcmJobs(f.e.learning, List.of(recorder)));
        assertEquals("hcm-compliance-sweep", job.name()); assertTrue(job.interval().toHours() <= 24);
        JobScheduler s = new JobScheduler(new InMemoryClusterLock(), List.of(job), false, "hcm-compliance-sweep", List.of());
        assertEquals(JobScheduler.Outcome.RAN, s.tick("hcm-compliance-sweep"));
        List<Doc> tasks = f.e.hcmCore.byField("TASK", "category", "LEARNING");
        assertEquals(1, tasks.size(), "only the expiring certification raises a task: " + tasks.stream().map(t -> Data.str(t.data(), "title")).toList());
        Doc t = tasks.get(0);
        assertEquals("anna", Data.str(t.data(), "assignee")); assertEquals("2026-12-01", Data.str(t.data(), "dueDate")); assertTrue(Data.str(t.data(), "title").contains("SAFETY"));
        assertTrue(f.e.self.inbox(f.user("anna")).stream().anyMatch(i -> t.number().equals(i.get("number"))), "it is in Anna's inbox");
        assertEquals(1, sent.size()); assertEquals("2026-12-01", sent.get(0).get("expiresOn"));
        assertEquals(JobScheduler.Outcome.RAN, s.tick("hcm-compliance-sweep"));
        assertEquals(1, f.e.hcmCore.byField("TASK", "category", "LEARNING").size(), "running it again raises nothing new"); assertEquals(1, sent.size());
        // with the stub channel nothing leaves the system and the result says so
        Map<String, Object> r = f.e.learning.raiseExpiryAlerts("tester", List.of(new LogOnlyAlertChannel()));
        assertEquals(0L, ((Number) r.get("raised")).longValue()); assertEquals(1L, ((Number) r.get("alreadyRaised")).longValue());
        assertFalse(sent.isEmpty());
    }

    @Test void anEmployeeEditsOnlyTheirOwnContactDataAndNothingElse() {
        HcmFix f = new HcmFix();
        Doc anna = f.emp("Anna", "CC-1", null, "anna", m());
        Principal annaU = f.user("anna");
        Map<String, Object> p = f.e.self.updateContact(annaU, m("phone", "+91 98300 00000", "emergencyContact", "Mallika (demo) +91 33 4067 0040"));
        assertEquals("+91 98300 00000", p.get("phone")); assertEquals("Mallika (demo) +91 33 4067 0040", p.get("emergencyContact"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.self.updateContact(annaU, m("position", "CEO")), "HR data stays with HR");
        assertThrows(PlatformException.Invalid.class, () -> f.e.self.updateContact(annaU, m("homeAddress", "<script>x</script>")), "no markup");
        assertThrows(PlatformException.Invalid.class, () -> f.e.self.updateContact(annaU, m("phone", "call me")), "phone format");
        assertThrows(PlatformException.Invalid.class, () -> f.e.self.updateContact(annaU, m()), "nothing to change");
        assertEquals("Staff", Data.str(f.get("EMPLOYEE", anna.number()).data(), "position"));
        assertThrows(PlatformException.NotFound.class, () -> f.e.self.updateContact(f.user("stranger"), m("phone", "12345")), "a login without an employee record");
        assertEquals("+91 98300 00000", Data.str(f.get("EMPLOYEE", anna.number()).data(), "phone"));
        f.e.self.updateContact(annaU, m("emergencyContact", ""));
        assertEquals(null, Data.str(f.get("EMPLOYEE", anna.number()).data(), "emergencyContact"), "an empty value clears it");
    }

    @Test void anInterviewIsHandedToAnyCalendarAsAnIcsInvitationWithoutALiveCalendarConnection() {
        HcmFix f = new HcmFix();
        Doc boss = f.emp("Hiring manager", "CC-1", null, "hm", m());
        Doc pos = f.doc("POSITION", m("title", "Analyst (demo)", "companyCode", "1000", "costCentre", "CC-1", "headcount", 2L));
        Doc req = f.doc("REQUISITION", m("title", "Analyst", "companyCode", "1000", "costCentre", "CC-1", "positionCode", pos.number(), "openings", 1L, "hiringManager", boss.number(), "employmentType", "PERMANENT"));
        f.act("REQUISITION", req, "submit", f.e.user);
        f.act("REQUISITION", req, "approve", f.e.approver);
        f.act("REQUISITION", f.get("REQUISITION", req.number()), "post", m("careerSite", true), f.e.user);
        Doc cand = f.doc("CANDIDATE", m("name", "Applicant, Candice; (demo)", "email", "candice@example.invalid", "source", "REFERRAL"));
        Doc app = f.doc("APPLICATION", m("candidate", cand.number(), "requisition", req.number(), "appliedOn", "2026-11-19"));
        f.act("APPLICATION", app, "screen", f.e.user);
        Doc iv = f.doc("INTERVIEW", m("application", app.number(), "round", "Technical", "scheduledDate", "2026-12-02", "startTime", "10:00", "durationMinutes", 90L, "interviewer", boss.number(), "mode", "VIDEO", "location", "https://meet.example.invalid/room"));
        String ics = (String) new com.alphaxine.alphavyne.hcm.internal.service.InterviewCalendar(f.e.hcmCore).ics(iv.number()).get("content");
        assertTrue(ics.startsWith("BEGIN:VCALENDAR\r\n") && ics.endsWith("END:VCALENDAR\r\n"), ics);
        assertTrue(ics.contains("DTSTART:20261202T100000\r\n") && ics.contains("DTEND:20261202T113000\r\n"), "90 minutes from 10:00: " + ics);
        assertTrue(ics.contains("SUMMARY:Interview Technical: Applicant\\, Candice\\; (demo)"), "commas and semicolons are escaped: " + ics);
        assertTrue(ics.contains("UID:" + iv.number() + "@alphavyne"));
        f.act("INTERVIEW", iv, "cancel", f.e.user);
        assertThrows(PlatformException.Conflict.class, () -> new com.alphaxine.alphavyne.hcm.internal.service.InterviewCalendar(f.e.hcmCore).ics(iv.number()), "a cancelled interview has no invitation");
    }
}
