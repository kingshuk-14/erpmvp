package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.HcmFix.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** HCM employee-central depth, recruiting (requisition to hire) and onboarding over the real services. Demo data only; no payroll or statutory rules. Clock fixed at 2026-11-19. */
class HcmRecruitingScenarioTest {
    @Test void positionsHeadcountJobHistoryAndContingentWorkers() {
        HcmFix f = new HcmFix();
        Doc pos = f.doc("POSITION", m("title", "SAP consultant (demo)", "companyCode", "1000", "costCentre", "CC-1", "headcount", 1L));
        Doc a = f.emp("A", "CC-1", null, "a", m("positionCode", pos.number()));
        assertThrows(PlatformException.Invalid.class, () -> f.emp("B", "CC-1", null, "b", m("positionCode", pos.number())), "the position is full");
        assertEquals(1, f.count("JOBHISTORY", "employee", a.number()));
        assertEquals("HIRE", Data.str(f.e.hcmCore.byField("JOBHISTORY", "employee", a.number()).get(0).data(), "changeType"));
        assertThrows(PlatformException.Invalid.class, () -> f.doc("JOBHISTORY", m("employee", a.number(), "effectiveDate", "2026-11-19", "changeType", "OTHER", "summary", "by hand")), "history is written by the system only");
        Doc c = f.emp("C", "CC-2", null, "c", m());
        Doc moved = f.act("EMPLOYEE", c, "changejob", m("effectiveDate", "2026-12-01", "changeType", "MANAGER_CHANGE", "manager", a.number()), f.e.user);
        assertEquals(a.number(), Data.str(moved.data(), "manager"));
        assertEquals(2, f.count("JOBHISTORY", "employee", c.number()), "hire + the job change");
        assertThrows(PlatformException.Invalid.class, () -> f.act("EMPLOYEE", moved, "changejob", m("effectiveDate", "2026-12-02", "changeType", "OTHER"), f.e.user), "nothing changes");
        assertThrows(PlatformException.Invalid.class, () -> f.act("EMPLOYEE", moved, "changejob", m("effectiveDate", "2026-12-02", "changeType", "TRANSFER", "manager", c.number()), f.e.user), "a manager cannot be the employee");
        Doc edited = f.edit(a, m("costCentre", "CC-9"), f.e.user);
        assertEquals("CC-9", Data.str(edited.data(), "costCentre"));
        assertEquals(2, f.count("JOBHISTORY", "employee", a.number()), "a direct edit is written to the history as well");
        assertThrows(PlatformException.Conflict.class, () -> f.act("POSITION", pos, "close", f.e.user), "an incumbent holds the position");
        // contract and contingent workers
        assertThrows(PlatformException.Invalid.class, () -> f.emp("Temp", "CC-1", null, "t", m("employmentType", "CONTINGENT")), "contract end is required");
        Doc temp = f.emp("Temp", "CC-1", null, "t", m("employmentType", "CONTINGENT", "contractEnd", "2026-11-25", "agency", "Staffing Co (demo)", "siteAccess", "GRANTED"));
        List<Map<String, Object>> soon = f.e.workforce.contractExpiry(30);
        assertEquals(1, soon.size());
        assertEquals(6L, ((Number) soon.get(0).get("daysLeft")).longValue());
        Doc gone = f.act("EMPLOYEE", temp, "terminate", m("lastDay", "2026-11-19"), f.e.user);
        assertEquals("REVOKED", Data.str(gone.data(), "siteAccess"), "site access is flagged for withdrawal on termination (record only)");
        assertEquals("TERMINATION", Data.str(f.e.hcmCore.byField("JOBHISTORY", "employee", temp.number()).stream().filter(h -> "TERMINATION".equals(Data.str(h.data(), "changeType"))).findFirst().orElseThrow().data(), "changeType"));
    }

    @Test void requisitionToHireWithApprovalInterviewsScorecardsOfferAndOnboarding() {
        HcmFix f = new HcmFix();
        f.ref("PAY_GRADE", "G1", m("name", "Grade 1 (test)", "currency", "INR", "minSalary", 30_000_000L, "maxSalary", 60_000_000L));
        f.ref("LEAVE_TYPE", "ANNUAL", m("name", "Annual leave (test)", "annualDays", 18L));
        f.ref("ONBOARDING_TASK", "SIGN", m("name", "Sign the contract (test)", "phase", "PRE_BOARDING", "offsetDays", -7L, "owner", "NEW_HIRE", "kind", "DOCUMENT", "mandatory", true));
        f.ref("ONBOARDING_TASK", "LAPTOP", m("name", "Prepare laptop (test)", "phase", "PRE_BOARDING", "offsetDays", -2L, "owner", "FIXED", "assignee", "itdesk", "kind", "EQUIPMENT", "mandatory", true));
        f.ref("ONBOARDING_TASK", "CHECK30", m("name", "30-day check-in (test)", "phase", "DAY_30", "offsetDays", 30L, "owner", "MANAGER", "kind", "CHECKIN", "mandatory", false));
        Doc boss = f.emp("Hiring manager", "CC-1", null, "hm", m());
        Doc pos = f.doc("POSITION", m("title", "Analyst (demo)", "companyCode", "1000", "costCentre", "CC-1", "headcount", 2L));
        Map<String, Object> rh = m("title", "Analyst", "companyCode", "1000", "costCentre", "CC-1", "positionCode", pos.number(), "openings", 1L, "hiringManager", boss.number(), "employmentType", "PERMANENT");
        Doc req = f.doc("REQUISITION", rh);
        Doc cand = f.doc("CANDIDATE", m("name", "Candice Applicant (demo)", "email", "candice@example.invalid", "source", "REFERRAL"));
        assertEquals("POOL", cand.status());
        assertThrows(PlatformException.Conflict.class, () -> f.doc("CANDIDATE", m("name", "Duplicate (demo)", "email", "CANDICE@example.invalid", "source", "OTHER")), "same email");
        assertThrows(PlatformException.Invalid.class, () -> f.doc("APPLICATION", m("candidate", cand.number(), "requisition", req.number(), "appliedOn", "2026-11-19")), "requisition is not open");
        f.act("REQUISITION", req, "submit", f.e.user);
        assertThrows(PlatformException.Forbidden.class, () -> f.act("REQUISITION", req, "approve", f.e.user), "the requester cannot approve");
        Doc big = f.doc("REQUISITION", m("title", "Too many", "companyCode", "1000", "costCentre", "CC-1", "positionCode", pos.number(), "openings", 3L, "hiringManager", boss.number(), "employmentType", "PERMANENT"));
        f.act("REQUISITION", big, "submit", f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.act("REQUISITION", big, "approve", f.e.approver), "more openings than the position's headcount allows");
        assertEquals("APPROVED", f.act("REQUISITION", req, "approve", f.e.approver).status());
        assertThrows(PlatformException.Invalid.class, () -> f.act("REQUISITION", f.get("REQUISITION", req.number()), "post", f.e.user), "choose a channel");
        Doc open = f.act("REQUISITION", f.get("REQUISITION", req.number()), "post", m("careerSite", true, "internal", true), f.e.user);
        assertEquals("OPEN", open.status());
        assertEquals("INTERNAL, CAREER_SITE", Data.str(open.data(), "channels"));
        assertTrue(Data.str(open.data(), "externalPublishing").startsWith("NOT_TRANSMITTED"), "nothing leaves the system");
        Doc app = f.doc("APPLICATION", m("candidate", cand.number(), "requisition", req.number(), "appliedOn", "2026-11-19"));
        assertEquals("ACTIVE", f.get("CANDIDATE", cand.number()).status());
        assertThrows(PlatformException.Conflict.class, () -> f.doc("APPLICATION", m("candidate", cand.number(), "requisition", req.number(), "appliedOn", "2026-11-19")), "one application per requisition");
        assertThrows(PlatformException.Invalid.class, () -> f.doc("INTERVIEW", m("application", app.number(), "round", "Screen", "scheduledDate", "2026-12-02", "startTime", "10:00", "durationMinutes", 60L, "interviewer", boss.number(), "mode", "VIDEO")), "not in screening yet");
        f.act("APPLICATION", app, "screen", f.e.user);
        Map<String, Object> iv = m("application", app.number(), "round", "Technical", "scheduledDate", "2026-12-02", "startTime", "10:00", "durationMinutes", 60L, "interviewer", boss.number(), "mode", "VIDEO");
        Doc interview = f.doc("INTERVIEW", iv);
        Doc cand2 = f.doc("CANDIDATE", m("name", "Second Applicant (demo)", "email", "second@example.invalid", "source", "JOB_BOARD"));
        Doc app2 = f.doc("APPLICATION", m("candidate", cand2.number(), "requisition", req.number(), "appliedOn", "2026-11-19"));
        f.act("APPLICATION", app2, "screen", f.e.user);
        assertThrows(PlatformException.Conflict.class, () -> f.doc("INTERVIEW", m("application", app2.number(), "round", "Technical", "scheduledDate", "2026-12-02", "startTime", "10:30", "durationMinutes", 60L, "interviewer", boss.number(), "mode", "VIDEO")), "interviewer double-booked");
        assertEquals("SCHEDULED", f.doc("INTERVIEW", m("application", app2.number(), "round", "Technical", "scheduledDate", "2026-12-02", "startTime", "11:00", "durationMinutes", 60L, "interviewer", boss.number(), "mode", "VIDEO")).status());
        Doc leave = f.doc("LEAVEREQUEST", m("employee", boss.number(), "leaveType", "ANNUAL", "fromDate", "2026-12-03", "toDate", "2026-12-03"));
        f.act("LEAVEREQUEST", leave, "submit", f.e.user);
        f.act("LEAVEREQUEST", leave, "approve", f.e.approver);
        assertThrows(PlatformException.Conflict.class, () -> f.doc("INTERVIEW", m("application", app2.number(), "round", "Panel", "scheduledDate", "2026-12-03", "startTime", "10:00", "durationMinutes", 60L, "interviewer", boss.number(), "mode", "ONSITE")), "interviewer on approved leave");
        // scorecards: only the interviewer, once, rated 1 to 5, then submitted; the offer stage needs one
        f.act("APPLICATION", app, "interview", f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.act("APPLICATION", f.get("APPLICATION", app.number()), "offerstage", f.e.user), "needs a submitted scorecard");
        Principal hm = f.user("hm"), other = f.user("someone");
        List<Map<String, Object>> lines = List.of(m("criterion", "Technical depth", "rating", 4L), m("criterion", "Communication", "rating", 5L));
        assertThrows(PlatformException.Forbidden.class, () -> f.e.engine.create("hcm", "SCORECARD", m("interview", interview.number(), "recommendation", "YES"), lines, other), "not the interviewer");
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.create("hcm", "SCORECARD", m("interview", interview.number(), "recommendation", "YES"), List.of(m("criterion", "x", "rating", 6L)), hm), "rating out of range");
        Doc card = f.e.engine.create("hcm", "SCORECARD", m("interview", interview.number(), "recommendation", "YES"), lines, hm);
        assertEquals("4.50", Data.str(card.data(), "average"));
        assertThrows(PlatformException.Conflict.class, () -> f.e.engine.create("hcm", "SCORECARD", m("interview", interview.number(), "recommendation", "NO"), lines, hm), "one scorecard per interview");
        f.e.engine.transition("hcm", "SCORECARD", card.number(), "submit", Map.of(), hm);
        Map<String, Object> sum = f.e.recruiting.summary(app.number(), other);
        assertEquals(Boolean.TRUE, sum.get("othersHiddenUntilYouSubmit"), "a hiring-team member sees nobody's scores before submitting their own");
        assertNull(sum.get("averageRating"));
        assertEquals("4.50", f.e.recruiting.summary(app.number(), hm).get("averageRating"));
        assertEquals("4.50", f.e.recruiting.summary(app.number(), f.e.user).get("averageRating"), "HR sees all");
        f.act("APPLICATION", f.get("APPLICATION", app.number()), "offerstage", f.e.user);
        // offer
        Map<String, Object> oh = m("application", app.number(), "jobTitle", "Analyst", "payGrade", "G1", "annualBase", 70_000_000L, "currency", "INR", "startDate", "2026-12-15", "employmentType", "PERMANENT", "expiryDate", "2026-12-01");
        assertThrows(PlatformException.Invalid.class, () -> f.doc("OFFER", oh), "salary above the grade maximum");
        Map<String, Object> ok = new java.util.LinkedHashMap<>(oh);
        ok.put("annualBase", 45_000_000L);
        Doc offer = f.doc("OFFER", ok);
        f.act("OFFER", offer, "submit", f.e.user);
        assertThrows(PlatformException.Forbidden.class, () -> f.act("OFFER", offer, "approve", f.e.user), "the preparer cannot approve");
        f.act("OFFER", offer, "approve", f.e.approver);
        Doc sent = f.act("OFFER", f.get("OFFER", offer.number()), "send", f.e.user);
        assertTrue(Data.str(sent.data(), "letter").contains("Candice Applicant (demo)") && Data.str(sent.data(), "letter").contains("450000.00"), Data.str(sent.data(), "letter"));
        assertThrows(PlatformException.Conflict.class, () -> f.act("OFFER", sent, "accept", m("acceptedOn", "2026-12-05", "signedName", "Test Candidate"), f.e.user), "the offer expired on 2026-12-01");
        assertThrows(PlatformException.Invalid.class, () -> f.act("OFFER", sent, "accept", m("acceptedOn", "2026-11-25"), f.e.user), "click to sign needs the typed name (A-602)");
        Doc accepted = f.act("OFFER", sent, "accept", m("acceptedOn", "2026-11-25", "signedName", "Test Candidate"), f.e.user);
        Map<?, ?> ev = (Map<?, ?>) accepted.data().get("acceptance");
        assertEquals("CLICK_TO_SIGN", ev.get("method"));
        assertTrue(String.valueOf(ev.get("label")).contains("Not a qualified electronic signature"));
        assertEquals(64, String.valueOf(ev.get("letterSha256")).length());
        assertEquals(ev.get("letterSha256"), Data.str(accepted.data(), "letterSha256"), "the digest at acceptance equals the digest of the letter that was sent");
        assertEquals(Boolean.TRUE, f.e.recruiting.verifyAcceptance(sent.number()).get("digestMatches"), "the evidence can be re-verified");
        // hire: employee, salary, onboarding, requisition filled
        Doc hired = f.act("APPLICATION", f.get("APPLICATION", app.number()), "hire", f.e.user);
        assertEquals("HIRED", hired.status());
        Doc emp = f.get("EMPLOYEE", Data.str(hired.data(), "employee"));
        assertEquals(boss.number(), Data.str(emp.data(), "manager"));
        assertEquals(pos.number(), Data.str(emp.data(), "positionCode"));
        assertEquals("2026-12-15", Data.str(emp.data(), "joiningDate"));
        assertEquals("FILLED", f.get("REQUISITION", req.number()).status());
        assertEquals("HIRED", f.get("CANDIDATE", cand.number()).status());
        Doc salary = f.e.hcmCore.byField("SALARY", "employee", emp.number()).get(0);
        assertEquals(45_000_000L, salary.amount());
        assertEquals("ACTIVE", salary.status());
        assertThrows(PlatformException.Conflict.class, () -> f.act("APPLICATION", f.get("APPLICATION", app2.number()), "hire", f.e.user), "second candidate is still in screening: cannot be hired");
        // onboarding: the new hire has no login yet, so that task waits; link the login, refresh, finish pre-boarding, start, complete
        Doc onb = f.get("ONBOARDING", Data.str(hired.data(), "onboarding"));
        assertEquals("PREBOARDING", onb.status());
        assertEquals(List.of("Sign the contract (test)"), onb.data().get("tasksWithoutOwner"));
        assertEquals(2L, Data.lng(onb.data(), "tasksCreated"), "laptop (fixed login) and the 30-day check-in (manager 'hm')");
        f.edit(emp, m("userName", "newhire"), f.e.user);
        Doc refreshed = f.act("ONBOARDING", onb, "refresh", f.e.user);
        assertEquals(3L, Data.lng(refreshed.data(), "tasksCreated"));
        assertEquals(List.of(), refreshed.data().get("tasksWithoutOwner"));
        Doc again = f.act("ONBOARDING", f.get("ONBOARDING", onb.number()), "refresh", f.e.user);
        assertEquals(3L, Data.lng(again.data(), "tasksCreated"), "refresh is idempotent");
        List<Doc> tasks = f.e.hcmCore.byField("TASK", "onboarding", onb.number());
        assertEquals(3, tasks.size());
        Doc sign = tasks.stream().filter(t -> "newhire".equals(Data.str(t.data(), "assignee"))).findFirst().orElseThrow();
        assertEquals("2026-12-08", Data.str(sign.data(), "dueDate"), "seven days before joining");
        assertThrows(PlatformException.Invalid.class, () -> f.act("ONBOARDING", f.get("ONBOARDING", onb.number()), "start", f.e.user), "pre-boarding is not finished");
        assertThrows(PlatformException.Forbidden.class, () -> f.act("TASK", sign, "complete", f.only("nosy", "hcm.task.complete", "hcm.module.access")), "only the assignee completes it");
        f.act("TASK", sign, "complete", f.only("newhire", "hcm.task.complete"));
        Doc laptop = tasks.stream().filter(t -> "itdesk".equals(Data.str(t.data(), "assignee"))).findFirst().orElseThrow();
        f.act("TASK", laptop, "complete", f.only("itdesk", "hcm.task.complete"));
        assertEquals("ACTIVE", f.act("ONBOARDING", f.get("ONBOARDING", onb.number()), "start", f.e.user).status());
        assertEquals("COMPLETED", f.act("ONBOARDING", f.get("ONBOARDING", onb.number()), "complete", f.e.user).status(), "the optional 30-day check-in does not block completion");
        assertNotNull(f.e.self.inbox(f.only("hm", "hcm.leaverequest.decide")));
    }
}
