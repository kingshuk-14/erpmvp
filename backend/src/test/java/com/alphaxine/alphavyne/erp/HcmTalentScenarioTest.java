package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.HcmFix.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** HCM goals, feedback, reviews with calibration and 9-box, competencies, development plans, succession and learning. Demo data; clock fixed at 2026-11-19. */
class HcmTalentScenarioTest {
    @Test void goalsAlignCascadeAndRollUpFromCheckins() {
        HcmFix f = new HcmFix();
        Doc boss = f.emp("Boss", "CC-1", null, "boss", m());
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", m());
        Principal annaU = f.user("anna"), bossU = f.user("boss");
        Doc company = f.doc("GOAL", m("level", "COMPANY", "title", "Grow revenue 20%", "cycle", "2026"));
        assertThrows(PlatformException.Forbidden.class, () -> f.e.engine.create("hcm", "GOAL", m("level", "COMPANY", "title", "Mine", "cycle", "2026"), null, annaU), "company goals are set by HR");
        assertThrows(PlatformException.Invalid.class, () -> f.doc("GOAL", m("level", "INDIVIDUAL", "title", "No owner", "cycle", "2026")), "owner needed");
        Doc dept = f.doc("GOAL", m("level", "DEPARTMENT", "title", "Win 5 new accounts", "cycle", "2026", "parentGoal", company.number(), "weight", 100L));
        assertThrows(PlatformException.Invalid.class, () -> f.doc("GOAL", m("level", "DEPARTMENT", "title", "Wrong parent", "cycle", "2026", "parentGoal", dept.number())), "a department goal aligns to a company goal");
        assertThrows(PlatformException.Invalid.class, () -> f.act("GOAL", dept, "activate", f.e.user), "the company goal is not active yet");
        f.act("GOAL", company, "activate", f.e.user);
        f.act("GOAL", dept, "activate", f.e.user);
        Doc g1 = f.e.engine.create("hcm", "GOAL", m("level", "INDIVIDUAL", "employee", anna.number(), "title", "Close two deals", "cycle", "2026", "parentGoal", dept.number(), "weight", 60L), null, annaU);
        Doc g2 = f.e.engine.create("hcm", "GOAL", m("level", "INDIVIDUAL", "employee", anna.number(), "title", "Update the CRM", "cycle", "2026", "parentGoal", dept.number(), "weight", 50L), null, bossU);
        f.act("GOAL", g1, "activate", f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.act("GOAL", g2, "activate", f.e.user), "60% + 50% is more than 100%");
        assertThrows(PlatformException.Forbidden.class, () -> f.e.engine.create("hcm", "GOAL", m("level", "INDIVIDUAL", "employee", boss.number(), "title", "For the boss", "cycle", "2026"), null, annaU), "not for your manager");
        assertThrows(PlatformException.Invalid.class, () -> f.doc("CHECKIN", m("goal", g2.number(), "checkinDate", "2026-11-18", "progress", 10L, "confidence", "ON_TRACK")), "goal not active");
        assertThrows(PlatformException.Invalid.class, () -> f.doc("CHECKIN", m("goal", g1.number(), "checkinDate", "2026-11-18", "progress", 120L, "confidence", "ON_TRACK")), "progress above 100");
        f.e.engine.create("hcm", "CHECKIN", m("goal", g1.number(), "checkinDate", "2026-11-18", "progress", 50L, "confidence", "AT_RISK", "comment", "one signed"), null, annaU);
        assertEquals(50L, Data.lng(f.get("GOAL", g1.number()).data(), "progress"));
        assertEquals("AT_RISK", Data.str(f.get("GOAL", g1.number()).data(), "confidence"));
        List<Map<String, Object>> tree = f.e.performance.goalTree("2026");
        assertEquals(List.of("COMPANY", "DEPARTMENT", "INDIVIDUAL"), tree.stream().map(r -> r.get("level")).toList());
        assertEquals("50.0", tree.get(1).get("alignedProgress"), "department progress rolls up from its aligned goals");
        assertEquals("50.0", tree.get(0).get("alignedProgress"));
    }

    @Test void feedbackVisibilityAndRequests() {
        HcmFix f = new HcmFix();
        Doc boss = f.emp("Boss", "CC-1", null, "boss", m());
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", m());
        Doc ben = f.emp("Ben", "CC-1", boss.number(), "ben", m());
        Principal annaU = f.user("anna"), bossU = f.user("boss"), benU = f.user("ben");
        Doc praise = f.e.engine.create("hcm", "FEEDBACK", m("toEmployee", anna.number(), "type", "PRAISE", "text", "Great demo", "visibility", "RECIPIENT_AND_MANAGER"), null, benU);
        assertEquals(ben.number(), Data.str(praise.data(), "fromEmployee"), "the author comes from the login, not from the form");
        Doc private1 = f.e.engine.create("hcm", "FEEDBACK", m("toEmployee", anna.number(), "type", "FEEDBACK", "text", "Only for you", "visibility", "RECIPIENT"), null, benU);
        Doc note = f.e.engine.create("hcm", "FEEDBACK", m("toEmployee", anna.number(), "type", "COACHING_NOTE", "text", "Work on estimates", "visibility", "AUTHOR_ONLY"), null, bossU);
        assertThrows(PlatformException.Forbidden.class, () -> f.e.engine.create("hcm", "FEEDBACK", m("toEmployee", anna.number(), "type", "COACHING_NOTE", "text", "x", "visibility", "AUTHOR_ONLY"), null, benU), "coaching notes come from the manager");
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.create("hcm", "FEEDBACK", m("toEmployee", ben.number(), "type", "PRAISE", "text", "me", "visibility", "RECIPIENT"), null, benU), "not to yourself");
        assertTrue(f.e.scope.visible(annaU, praise) && f.e.scope.visible(bossU, praise) && f.e.scope.visible(benU, praise));
        assertTrue(f.e.scope.visible(annaU, private1) && f.e.scope.visible(benU, private1));
        assertFalse(f.e.scope.visible(bossU, private1), "recipient-only feedback is hidden from the manager");
        assertFalse(f.e.scope.visible(annaU, note), "an author-only note is not shown to the person");
        assertFalse(f.e.scope.visible(f.e.user, note), "not even to HR");
        assertTrue(f.e.scope.visible(bossU, note));
        Doc req = f.e.engine.create("hcm", "FEEDBACK", m("toEmployee", ben.number(), "type", "REQUEST", "about", anna.number(), "text", "How was my demo?", "visibility", "RECIPIENT"), null, annaU);
        assertEquals("REQUESTED", req.status());
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.create("hcm", "FEEDBACK", m("toEmployee", anna.number(), "type", "FEEDBACK", "text", "answer", "visibility", "RECIPIENT", "inReplyTo", req.number()), null, bossU), "the request was not addressed to the boss");
        f.e.engine.create("hcm", "FEEDBACK", m("toEmployee", anna.number(), "type", "FEEDBACK", "text", "Clear and calm", "visibility", "RECIPIENT", "inReplyTo", req.number()), null, benU);
        assertEquals("ANSWERED", f.get("FEEDBACK", req.number()).status());
    }

    @Test void reviewCycleSelfAndManagerAssessmentCalibrationAndNineBox() {
        HcmFix f = new HcmFix();
        f.ref("REVIEW_TEMPLATE", "ANNUAL", m("name", "Annual (test)", "criteria", "Delivery;Collaboration", "scaleMax", 5L));
        Doc boss = f.emp("Boss", "CC-1", null, "boss", m());
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", m());
        Doc ben = f.emp("Ben", "CC-1", boss.number(), "ben", m());
        Doc cy = f.doc("RCYCLE", m("name", "FY26 (test)", "companyCode", "1000", "template", "ANNUAL", "startDate", "2026-01-01", "endDate", "2026-12-31"));
        Doc opened = f.act("RCYCLE", cy, "open", f.e.user);
        assertEquals(2L, Data.lng(opened.data(), "reviewsCreated"));
        assertEquals(List.of(boss.number() + " (no manager)"), opened.data().get("skipped"), "the top of the tree has no reviewer");
        Doc ra = f.e.hcmCore.byField("REVIEW", "employee", anna.number()).get(0), rb = f.e.hcmCore.byField("REVIEW", "employee", ben.number()).get(0);
        Principal annaU = f.user("anna"), bossU = f.user("boss");
        assertThrows(PlatformException.Invalid.class, () -> f.act("REVIEW", ra, "selfdone", annaU), "rate every criterion first");
        List<Map<String, Object>> mine = List.of(m("criterion", "Delivery", "selfRating", 4L), m("criterion", "Collaboration", "selfRating", 5L));
        f.e.engine.update("hcm", "REVIEW", ra.number(), m("cycle", cy.number(), "employee", anna.number(), "reviewer", boss.number()), mine, f.get("REVIEW", ra.number()).version(), annaU);
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.update("hcm", "REVIEW", ra.number(), m("cycle", cy.number(), "employee", anna.number(), "reviewer", boss.number()),
                List.of(m("criterion", "Delivery", "selfRating", 4L, "managerRating", 5L), m("criterion", "Collaboration", "selfRating", 5L)), f.get("REVIEW", ra.number()).version(), annaU), "employees cannot set the manager's rating");
        assertThrows(PlatformException.Forbidden.class, () -> f.act("REVIEW", f.get("REVIEW", ra.number()), "selfdone", bossU), "only the employee submits the self-assessment");
        assertEquals("SELF_DONE", f.act("REVIEW", f.get("REVIEW", ra.number()), "selfdone", annaU).status());
        assertEquals("4.50", Data.str(f.get("REVIEW", ra.number()).data(), "selfAvg"));
        List<Map<String, Object>> mgr = List.of(m("criterion", "Delivery", "selfRating", 4L, "managerRating", 3L), m("criterion", "Collaboration", "selfRating", 5L, "managerRating", 3L));
        Map<String, Object> hdr = m("cycle", cy.number(), "employee", anna.number(), "reviewer", boss.number(), "potential", "HIGH");
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.update("hcm", "REVIEW", ra.number(), hdr, List.of(m("criterion", "Delivery", "selfRating", 1L, "managerRating", 3L), m("criterion", "Collaboration", "selfRating", 5L, "managerRating", 3L)), f.get("REVIEW", ra.number()).version(), bossU), "the manager cannot change the self rating");
        f.e.engine.update("hcm", "REVIEW", ra.number(), hdr, mgr, f.get("REVIEW", ra.number()).version(), bossU);
        assertThrows(PlatformException.Forbidden.class, () -> f.act("REVIEW", f.get("REVIEW", ra.number()), "managerdone", annaU), "not the reviewer");
        assertEquals("MANAGER_DONE", f.act("REVIEW", f.get("REVIEW", ra.number()), "managerdone", bossU).status());
        assertEquals("3.00", Data.str(f.get("REVIEW", ra.number()).data(), "managerAvg"));
        // Ben: HR completes both assessments with 5 and potential LOW
        Map<String, Object> bh = m("cycle", cy.number(), "employee", ben.number(), "reviewer", boss.number(), "potential", "LOW");
        f.e.engine.update("hcm", "REVIEW", rb.number(), bh, List.of(m("criterion", "Delivery", "selfRating", 5L, "managerRating", 5L), m("criterion", "Collaboration", "selfRating", 5L, "managerRating", 5L)), rb.version(), f.e.user);
        f.act("REVIEW", f.get("REVIEW", rb.number()), "selfdone", f.e.user);
        f.act("REVIEW", f.get("REVIEW", rb.number()), "managerdone", f.e.user);
        Map<String, Object> box = f.e.performance.nineBox(cy.number());
        assertEquals(2L, ((Number) box.get("placed")).longValue());
        assertEquals(1L, cell(box, "MEDIUM", "HIGH"), "Anna: 3 of 5 = 60% is medium performance, potential high");
        assertEquals(1L, cell(box, "HIGH", "LOW"), "Ben: 5 of 5, potential low");
        Doc annaDone = f.get("REVIEW", ra.number());
        assertThrows(PlatformException.Invalid.class, () -> f.act("REVIEW", annaDone, "calibrate", m("finalRating", 4L, "finalPotential", "HIGH"), f.e.user), "a change needs a reason");
        assertThrows(PlatformException.Invalid.class, () -> f.act("REVIEW", annaDone, "calibrate", m("finalRating", 7L, "finalPotential", "HIGH", "reason", "x"), f.e.user), "beyond the scale");
        Doc cal = f.act("REVIEW", annaDone, "calibrate", m("finalRating", 4L, "finalPotential", "HIGH", "reason", "Led the migration (calibration panel)"), f.e.user);
        assertEquals("CALIBRATED", cal.status());
        assertEquals(1, ((List<?>) cal.data().get("calibrationLog")).size());
        assertEquals(1L, cell(f.e.performance.nineBox(cy.number()), "HIGH", "HIGH"), "calibrated 4 of 5 = 80% is high");
        f.act("RCYCLE", f.get("RCYCLE", cy.number()), "calibrate", f.e.user);
        Doc closed = f.act("RCYCLE", f.get("RCYCLE", cy.number()), "close", f.e.user);
        assertEquals(2L, Data.lng(closed.data(), "reviewsFinalised"));
        assertEquals("FINAL", f.get("REVIEW", ra.number()).status());
        assertEquals("FINAL", f.get("REVIEW", rb.number()).status());
        assertEquals("5.00", Data.str(f.get("REVIEW", rb.number()).data(), "finalRating"), "an uncalibrated review keeps the manager's rating");
    }

    @SuppressWarnings("unchecked")
    static long cell(Map<String, Object> box, String perf, String pot) {
        for (Object c : (List<Object>) box.get("cells")) { Map<String, Object> x = (Map<String, Object>) c; if (perf.equals(x.get("performance")) && pot.equals(x.get("potential"))) return ((Number) x.get("count")).longValue(); }
        throw new AssertionError("no cell");
    }

    @Test void competencyGapsDevelopmentPlansAndSuccession() {
        HcmFix f = new HcmFix();
        f.ref("COMPETENCY", "SAP-FI", m("name", "SAP Finance (test)"));
        f.ref("COMPETENCY", "LEAD", m("name", "Leadership (test)"));
        f.ref("COURSE", "FI-101", m("name", "SAP FI basics (test)", "delivery", "SELF_PACED", "competency", "SAP-FI"));
        f.ref("ROLE_COMPETENCY", "LEAD-FI", m("name", "Lead consultant needs FI 4", "positionCode", "POS-0000001", "competency", "SAP-FI", "requiredLevel", 4L));
        f.ref("ROLE_COMPETENCY", "LEAD-LD", m("name", "Lead consultant needs leadership 3", "positionCode", "POS-0000001", "competency", "LEAD", "requiredLevel", 3L));
        Doc lead = f.doc("POSITION", m("title", "Lead consultant (demo)", "companyCode", "1000", "costCentre", "CC-1", "headcount", 2L, "critical", true));
        assertEquals("POS-0000001", lead.number());
        Doc boss = f.emp("Boss", "CC-1", null, "boss", m("positionCode", lead.number()));
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", m());
        Doc ben = f.emp("Ben", "CC-1", boss.number(), "ben", m());
        Principal bossU = f.user("boss"), annaU = f.user("anna"), benU = f.user("ben");
        f.e.engine.create("hcm", "CASSESS", m("employee", boss.number(), "competency", "SAP-FI", "level", 2L, "assessedOn", "2026-06-01", "source", "SELF"), null, bossU);
        f.e.engine.create("hcm", "CASSESS", m("employee", boss.number(), "competency", "SAP-FI", "level", 3L, "assessedOn", "2026-10-01", "source", "SELF"), null, bossU);
        assertThrows(PlatformException.Forbidden.class, () -> f.e.engine.create("hcm", "CASSESS", m("employee", anna.number(), "competency", "SAP-FI", "level", 5L, "assessedOn", "2026-10-01", "source", "SELF"), null, benU), "not somebody else's self-assessment");
        assertThrows(PlatformException.Forbidden.class, () -> f.e.engine.create("hcm", "CASSESS", m("employee", anna.number(), "competency", "SAP-FI", "level", 3L, "assessedOn", "2026-10-01", "source", "MANAGER"), null, benU), "managers assess their team");
        List<Map<String, Object>> gaps = f.e.talent.gaps(boss.number(), null);
        assertEquals(2, gaps.size());
        Map<String, Object> fi = gaps.stream().filter(g -> "SAP-FI".equals(g.get("competency"))).findFirst().orElseThrow();
        assertEquals(3L, ((Number) fi.get("current")).longValue(), "the latest assessment counts");
        assertEquals(1L, ((Number) fi.get("gap")).longValue());
        Map<String, Object> ld = gaps.stream().filter(g -> "LEAD".equals(g.get("competency"))).findFirst().orElseThrow();
        assertEquals(3L, ((Number) ld.get("gap")).longValue());
        assertEquals(false, ld.get("assessed"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> sug = (List<Map<String, Object>>) f.e.talent.suggestPlan(boss.number(), null).get("lines");
        assertEquals(2, sug.size());
        assertEquals("FI-101", sug.stream().filter(l -> "SAP-FI".equals(l.get("competency"))).findFirst().orElseThrow().get("course"), "the catalogue course that develops the competency is proposed");
        assertThrows(PlatformException.Invalid.class, () -> f.doc("IDP", m("employee", boss.number()), List.of(m("competency", "SAP-FI", "currentLevel", 3L, "targetLevel", 3L, "action", "none"))), "target must be above current");
        Doc idp = f.doc("IDP", m("employee", boss.number(), "careerTarget", lead.number()), List.of(m("competency", "SAP-FI", "currentLevel", 3L, "targetLevel", 4L, "course", "FI-101", "action", "Complete FI 101")));
        assertEquals("ACTIVE", f.act("IDP", idp, "activate", f.e.user).status());
        // succession
        Doc plan = f.doc("SUCCESSION", m("position", lead.number()), List.of(m("successor", anna.number(), "readiness", "READY_1_2Y")));
        assertThrows(PlatformException.Conflict.class, () -> f.doc("SUCCESSION", m("position", lead.number()), List.of(m("successor", ben.number(), "readiness", "READY_NOW"))), "one active plan per position");
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.update("hcm", "SUCCESSION", plan.number(), m("position", lead.number()), null, plan.version(), f.e.user), "lines are required");
        Map<String, Object> ov = f.e.talent.successionOverview("1000");
        @SuppressWarnings("unchecked") Map<String, Object> row = ((List<Map<String, Object>>) ov.get("rows")).get(0);
        assertEquals("AT_RISK", row.get("coverage"), "critical position without a ready-now successor");
        assertEquals(1L, ((Number) ov.get("criticalAtRisk")).longValue());
        f.e.engine.update("hcm", "SUCCESSION", plan.number(), m("position", lead.number()), List.of(m("successor", anna.number(), "readiness", "READY_NOW"), m("successor", ben.number(), "readiness", "READY_3_5Y")), plan.version(), f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.update("hcm", "SUCCESSION", plan.number(), m("position", lead.number()), List.of(m("successor", boss.number(), "readiness", "READY_NOW")), f.get("SUCCESSION", plan.number()).version(), f.e.user), "the incumbent cannot succeed themselves");
        @SuppressWarnings("unchecked") Map<String, Object> row2 = ((List<Map<String, Object>>) f.e.talent.successionOverview("1000").get("rows")).get(0);
        assertEquals("COVERED", row2.get("coverage"));
        assertEquals(2, ((List<?>) row2.get("successors")).size());
    }

    @Test void learningSessionsCompletionsExpiryAndComplianceByRule() {
        HcmFix f = new HcmFix();
        f.ref("COURSE", "SAFETY", m("name", "Safety (test)", "delivery", "SELF_PACED", "hours", 2L, "certification", true, "validityMonths", 12L));
        f.ref("COURSE", "SAP101", m("name", "SAP 101 (test)", "delivery", "INSTRUCTOR_LED", "hours", 16L));
        f.ref("COMPLIANCE_RULE", "SAFE-ALL", m("name", "Everybody takes safety (test)", "course", "SAFETY", "dueDays", 30L, "warnDays", 30L));
        Doc anna = f.emp("Anna", "CC-1", null, "anna", m());
        Doc ben = f.emp("Ben", "CC-1", null, "ben", m());
        Doc s = f.doc("SESSION", m("course", "SAP101", "startDate", "2026-12-07", "endDate", "2026-12-08", "capacity", 1L));
        assertThrows(PlatformException.Invalid.class, () -> f.doc("SESSION", m("course", "SAFETY", "startDate", "2026-12-07", "endDate", "2026-12-08", "capacity", 5L)), "self-paced courses have no sessions");
        Doc e1 = f.doc("ENROLMENT", m("employee", anna.number(), "course", "SAP101", "session", s.number()));
        assertThrows(PlatformException.Conflict.class, () -> f.doc("ENROLMENT", m("employee", ben.number(), "course", "SAP101", "session", s.number())), "no seat left");
        assertThrows(PlatformException.Conflict.class, () -> f.doc("ENROLMENT", m("employee", anna.number(), "course", "SAP101", "session", s.number())), "open enrolment already");
        assertThrows(PlatformException.Invalid.class, () -> f.doc("ENROLMENT", m("employee", ben.number(), "course", "SAP101")), "instructor-led needs a session");
        assertThrows(PlatformException.Forbidden.class, () -> f.e.engine.create("hcm", "ENROLMENT", m("employee", anna.number(), "course", "SAFETY"), null, f.user("ben")), "enrol yourself or your reports");
        // compliance by rule
        Map<String, Object> run = f.e.learning.assignByRule("system");
        assertEquals(2L, ((Number) run.get("created")).longValue(), "both employees get the safety course");
        assertEquals(0L, ((Number) f.e.learning.assignByRule("system").get("created")), "the run is idempotent");
        Doc safeAnna = f.e.hcmCore.byField("ENROLMENT", "employee", anna.number()).stream().filter(x -> "SAFETY".equals(Data.str(x.data(), "course"))).findFirst().orElseThrow();
        assertEquals("2026-12-19", Data.str(safeAnna.data(), "dueDate"), "due 30 days after assignment");
        Doc done = f.act("ENROLMENT", safeAnna, "complete", m("completedOn", "2025-11-30", "score", 90L), f.e.user);
        assertEquals("2026-11-30", Data.str(done.data(), "expiresOn"), "valid for 12 months from the completion");
        assertThrows(PlatformException.Invalid.class, () -> f.act("ENROLMENT", f.e.hcmCore.byField("ENROLMENT", "employee", ben.number()).stream().filter(x -> "SAFETY".equals(Data.str(x.data(), "course"))).findFirst().orElseThrow(), "complete", m("completedOn", "2026-12-30"), f.e.user), "completion in the future");
        List<Map<String, Object>> exp = f.e.learning.expiring(30);
        assertEquals(1, exp.size());
        assertEquals(false, exp.get(0).get("expired"));
        assertEquals("EXPIRING", f.e.learning.compliance("SAFETY").stream().filter(r -> anna.number().equals(r.get("employee"))).findFirst().orElseThrow().get("status"));
        Map<String, Object> renew = f.e.learning.assignByRule("system");
        assertEquals(1L, ((Number) renew.get("renewals")).longValue(), "Anna's certificate expires within the warning period: a renewal is assigned");
        assertEquals("ASSIGNED", f.e.learning.compliance("SAFETY").stream().filter(r -> anna.number().equals(r.get("employee"))).findFirst().orElseThrow().get("status"));
        assertTrue(f.e.learning.validOn(anna.number(), "SAFETY", java.time.LocalDate.parse("2026-11-19")));
        assertFalse(f.e.learning.validOn(anna.number(), "SAFETY", java.time.LocalDate.parse("2026-12-01")), "expired on 2026-11-30");
        // roster uses the certification
        f.ref("SHIFT", "NIGHT", m("name", "Night (test)", "startTime", "22:00", "endTime", "06:00", "requiredCourse", "SAFETY"));
        assertThrows(PlatformException.Invalid.class, () -> f.doc("ROSTER", m("companyCode", "1000", "costCentre", "CC-1", "weekStart", "2026-12-07"), List.of(m("date", "2026-12-08", "shift", "NIGHT", "employee", anna.number()))), "certificate expired by then");
        assertThrows(PlatformException.Invalid.class, () -> f.doc("ROSTER", m("companyCode", "1000", "costCentre", "CC-1", "weekStart", "2026-12-07"), List.of(m("date", "2026-12-08", "shift", "NIGHT", "employee", ben.number()))), "no certificate at all");
        assertEquals("DRAFT", f.doc("ROSTER", m("companyCode", "1000", "costCentre", "CC-1", "weekStart", "2026-11-16"), List.of(m("date", "2026-11-19", "shift", "NIGHT", "employee", anna.number()))).status(), "valid on the day");
    }
}
