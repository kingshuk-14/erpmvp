package com.alphaxine.alphavyne.hcm.api;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;
import static com.alphaxine.alphavyne.hcm.api.HcmPeopleTypes.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider.RefSeed;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import java.util.Map;

/** Performance, goals, feedback, competencies, succession, development plans, learning, surveys and rosters. */
final class HcmTalentTypes {
    private HcmTalentTypes() {}

    static List<DocType> docTypes() {
        DocType goal = base(GOAL, "Goal", "GL").statuses("DRAFT", "ACTIVE", "ACHIEVED", "MISSED", "CANCELLED").editable("DRAFT")
                .field(Field.enumOf("level", "Level", true, "COMPANY", "DEPARTMENT", "INDIVIDUAL")).field(Field.doc("employee", "Owner (required for individual goals)", false, EMPLOYEE)).field(text("title", "Goal", true)).field(area("description", "Description", false))
                .field(text("cycle", "Cycle (e.g. 2026)", true)).field(Field.doc("parentGoal", "Aligned to goal", false, GOAL)).field(num("weight", "Weight %", false)).field(text("target", "Target or measure", false)).field(date("dueDate", "Due date", false))
                .transition(t("activate", "Activate", s("DRAFT"), "ACTIVE", "hcm.goal.activate")).transition(t("achieve", "Close as achieved", s("ACTIVE"), "ACHIEVED", "hcm.goal.activate"))
                .transition(t("miss", "Close as missed", s("ACTIVE"), "MISSED", "hcm.goal.activate")).transition(t("cancel", "Cancel", s("DRAFT", "ACTIVE"), "CANCELLED", "hcm.goal.activate")).build();
        DocType checkin = base(CHECKIN, "Goal check-in", "GC").statuses("RECORDED").initial("RECORDED").editable()
                .field(Field.doc("goal", "Goal", true, GOAL)).field(date("checkinDate", "Date", true)).field(num("progress", "Progress % (0 to 100)", true)).field(Field.enumOf("confidence", "Confidence", true, "ON_TRACK", "AT_RISK", "OFF_TRACK")).field(area("comment", "Comment", false)).build();
        DocType feedback = base(FEEDBACK, "Feedback", "FB").statuses("SENT", "REQUESTED", "ANSWERED").initial("SENT").editable()
                .field(Field.doc("toEmployee", "To (or asked, for a request)", true, EMPLOYEE)).field(Field.doc("fromEmployee", "From (filled from your login)", false, EMPLOYEE))
                .field(Field.enumOf("type", "Type", true, "PRAISE", "FEEDBACK", "COACHING_NOTE", "REQUEST")).field(area("text", "Text", true))
                .field(Field.enumOf("visibility", "Who can see it", true, "RECIPIENT", "RECIPIENT_AND_MANAGER", "AUTHOR_ONLY")).field(Field.doc("inReplyTo", "In reply to request", false, FEEDBACK)).field(Field.doc("about", "About employee (for a request)", false, EMPLOYEE)).build();
        DocType rcycle = base(RCYCLE, "Review cycle", "RC").statuses("DRAFT", "OPEN", "CALIBRATION", "CLOSED").editable("DRAFT").company("companyCode")
                .field(text("name", "Name", true)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.ref("template", "Review template", true, R_REVIEW_TEMPLATE)).field(date("startDate", "Period start", true)).field(date("endDate", "Period end", true))
                .transition(t("open", "Open (creates a review per employee)", s("DRAFT"), "OPEN", "hcm.rcycle.manage")).transition(t("calibrate", "Start calibration", s("OPEN"), "CALIBRATION", "hcm.rcycle.manage"))
                .transition(t("close", "Close (finalises every review)", s("CALIBRATION"), "CLOSED", "hcm.rcycle.manage")).build();
        DocType review = base(REVIEW, "Performance review", "PR").statuses("DRAFT", "SELF_DONE", "MANAGER_DONE", "CALIBRATED", "FINAL").editable("DRAFT", "SELF_DONE").optionalLines()
                .field(Field.doc("cycle", "Cycle", true, RCYCLE)).field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(Field.doc("reviewer", "Reviewer (the manager)", false, EMPLOYEE))
                .field(area("selfComment", "Employee's comment", false)).field(area("managerComment", "Manager's comment", false)).field(Field.enumOf("potential", "Potential (manager)", false, "LOW", "MEDIUM", "HIGH"))
                .line(text("criterion", "Criterion", true)).line(num("selfRating", "Self rating", false)).line(num("managerRating", "Manager rating", false)).line(text("comment", "Comment", false))
                .transition(t("selfdone", "Submit self-assessment", s("DRAFT"), "SELF_DONE", "hcm.review.self")).transition(t("managerdone", "Submit manager assessment", s("SELF_DONE"), "MANAGER_DONE", "hcm.review.manager"))
                .transition(t("calibrate", "Calibrate", s("MANAGER_DONE", "CALIBRATED"), "CALIBRATED", "hcm.review.calibrate", num("finalRating", "Final rating", true), Field.enumOf("finalPotential", "Final potential", true, "LOW", "MEDIUM", "HIGH"), text("reason", "Reason (required if changed)", false))).build();
        DocType cassess = base(CASSESS, "Competency assessment", "CS").statuses("RECORDED").initial("RECORDED").editable()
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(Field.ref("competency", "Competency", true, R_COMPETENCY)).field(num("level", "Level (1 to 5)", true)).field(date("assessedOn", "Assessed on", true))
                .field(Field.enumOf("source", "Source", true, "MANAGER", "SELF", "REVIEW", "TRAINING")).field(text("note", "Note", false)).build();
        DocType succ = base(SUCCESSION, "Succession plan", "SP").statuses("ACTIVE", "ARCHIVED").initial("ACTIVE").editable("ACTIVE")
                .field(Field.doc("position", "Position", true, POSITION)).field(Field.ref("pool", "Talent pool", false, R_TALENT_POOL)).field(text("notes", "Notes", false))
                .line(Field.doc("successor", "Successor", true, EMPLOYEE)).line(Field.enumOf("readiness", "Readiness", true, "READY_NOW", "READY_1_2Y", "READY_3_5Y")).line(text("note", "Development note", false))
                .transition(t("archive", "Archive", s("ACTIVE"), "ARCHIVED", "hcm.succession.update")).build();
        DocType idp = base(IDP, "Development plan", "IDP").statuses("DRAFT", "ACTIVE", "COMPLETED").editable("DRAFT", "ACTIVE")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(Field.doc("careerTarget", "Career path target position", false, POSITION)).field(date("reviewDate", "Review date", false))
                .line(Field.ref("competency", "Competency", true, R_COMPETENCY)).line(num("currentLevel", "Current level", true)).line(num("targetLevel", "Target level", true)).line(Field.ref("course", "Course", false, R_COURSE)).line(text("action", "Development action", true)).line(date("dueDate", "Due", false))
                .transition(t("activate", "Activate", s("DRAFT"), "ACTIVE", "hcm.idp.activate")).transition(t("complete", "Complete", s("ACTIVE"), "COMPLETED", "hcm.idp.activate")).build();
        DocType session = base(SESSION, "Course session", "CSN").statuses("SCHEDULED", "COMPLETED", "CANCELLED").initial("SCHEDULED").editable("SCHEDULED")
                .field(Field.ref("course", "Course", true, R_COURSE)).field(date("startDate", "Start", true)).field(date("endDate", "End", true)).field(num("capacity", "Seats", true)).field(text("instructor", "Instructor", false)).field(text("location", "Location or link", false))
                .transition(t("complete", "Mark held", s("SCHEDULED"), "COMPLETED", "hcm.session.update")).transition(t("cancel", "Cancel", s("SCHEDULED"), "CANCELLED", "hcm.session.update")).build();
        DocType enr = base(ENROLMENT, "Course enrolment", "EN").statuses("ENROLLED", "COMPLETED", "CANCELLED").initial("ENROLLED").editable("ENROLLED")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(Field.ref("course", "Course", true, R_COURSE)).field(Field.doc("session", "Session (instructor-led or virtual)", false, SESSION)).field(date("dueDate", "Due date", false))
                .transition(t("complete", "Record completion", s("ENROLLED"), "COMPLETED", "hcm.enrolment.complete", date("completedOn", "Completed on", true), num("score", "Score", false)))
                .transition(t("cancel", "Cancel", s("ENROLLED"), "CANCELLED", "hcm.enrolment.update")).build();
        DocType survey = base(SURVEY, "Pulse survey", "SV").statuses("DRAFT", "OPEN", "CLOSED").editable("DRAFT")
                .field(text("title", "Title", true)).field(bool("anonymous", "Anonymous (responses carry no user name)")).field(date("closeDate", "Closes on", false)).line(text("question", "Question", true)).line(Field.enumOf("qtype", "Answer type", true, "RATING", "TEXT"))
                .transition(t("open", "Open", s("DRAFT"), "OPEN", "hcm.survey.manage")).transition(t("close", "Close", s("OPEN"), "CLOSED", "hcm.survey.manage")).build();
        DocType sresp = base(SURVEYRESP, "Survey response", "SR").statuses("RECEIVED").initial("RECEIVED").editable()
                .field(Field.doc("survey", "Survey", true, SURVEY)).line(num("question", "Question number", true)).line(num("rating", "Rating 1 to 5", false)).line(text("text", "Comment", false)).optionalLines().build();
        DocType roster = base(ROSTER, "Shift roster", "RO").statuses("DRAFT", "PUBLISHED").editable("DRAFT").company("companyCode")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(text("costCentre", "Cost centre", true)).field(date("weekStart", "Week starting (Monday)", true))
                .line(date("date", "Date", true)).line(Field.ref("shift", "Shift", true, R_SHIFT)).line(Field.doc("employee", "Employee", true, EMPLOYEE))
                .transition(t("publish", "Publish", s("DRAFT"), "PUBLISHED", "hcm.roster.publish")).build();
        return List.of(goal, checkin, feedback, rcycle, review, cassess, succ, idp, session, enr, survey, sresp, roster);
    }

    static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, R_REVIEW_TEMPLATE, "Performance review templates", List.of(text("name", "Name", true), text("criteria", "Criteria, separated by semicolons", true), num("scaleMax", "Highest rating", true)), "reviewtemplate"),
                new RefKind(MODULE, R_COMPETENCY, "Competencies", List.of(text("name", "Name", true), text("description", "Description", false)), "competency"),
                new RefKind(MODULE, R_ROLE_COMPETENCY, "Role competency requirements", List.of(text("name", "Label", true), text("positionCode", "Position number the requirement applies to", true), Field.ref("competency", "Competency", true, R_COMPETENCY), num("requiredLevel", "Required level (1 to 5)", true)), "rolecompetency"),
                new RefKind(MODULE, R_COURSE, "Course catalogue", List.of(text("name", "Name", true), Field.enumOf("delivery", "Delivery", true, "INSTRUCTOR_LED", "VIRTUAL", "SELF_PACED"), num("hours", "Hours", false), Field.ref("competency", "Develops competency", false, R_COMPETENCY),
                        bool("certification", "Certification or compliance course"), num("validityMonths", "Valid for months after completion (blank = does not expire)", false)), "course"),
                new RefKind(MODULE, R_COMPLIANCE_RULE, "Compliance training rules (who must take which course)", List.of(text("name", "Name", true), Field.ref("course", "Course", true, R_COURSE), text("positionCode", "Only this position number (blank = all)", false),
                        Field.enumOf("employmentType", "Only this employment type (blank = all)", false, EMPLOYMENT), num("dueDays", "Due, days after assignment", true), num("warnDays", "Renew when it expires within, days", true)), "compliancerule"),
                new RefKind(MODULE, R_SHIFT, "Shifts", List.of(text("name", "Name", true), text("startTime", "Start (HH:mm)", true), text("endTime", "End (HH:mm)", true), Field.ref("requiredCourse", "Needs a valid completion of course (certification)", false, R_COURSE)), "shift"));
    }

    static List<RefSeed> demoReferenceData() {
        return List.of(
                new RefSeed(R_REVIEW_TEMPLATE, "ANNUAL", Map.of("name", "Annual review (demo template)", "criteria", "Delivery;Collaboration;Ownership", "scaleMax", 5L)),
                new RefSeed(R_COMPETENCY, "SAP-FI", Map.of("name", "SAP Finance (demo)")),
                new RefSeed(R_COMPETENCY, "LEADERSHIP", Map.of("name", "Leadership (demo)")),
                new RefSeed(R_COURSE, "SAFETY", Map.of("name", "Workplace safety (demo, set your own validity)", "delivery", "SELF_PACED", "hours", 2L, "certification", true, "validityMonths", 12L)),
                new RefSeed(R_COURSE, "SAP-FI-101", Map.of("name", "SAP Finance fundamentals (demo)", "delivery", "INSTRUCTOR_LED", "hours", 16L, "competency", "SAP-FI")),
                new RefSeed(R_SHIFT, "DAY", Map.of("name", "Day shift (demo)", "startTime", "09:00", "endTime", "17:00")));
    }
}
