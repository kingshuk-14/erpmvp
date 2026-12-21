package com.alphaxine.alphavyne.hcm.api;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider.RefSeed;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import java.util.Map;

/** Employee-central depth (positions, job history, documents, assignments, tasks), recruiting and onboarding document types. */
final class HcmPeopleTypes {
    private HcmPeopleTypes() {}

    static DocType.Builder base(String kind, String label, String prefix) { return DocType.of(MODULE, kind, label).prefix(prefix).company(null).date(null).currency(null); }

    static Field text(String n, String l, boolean r) { return new Field(n, l, Type.TEXT, r); }

    static Field area(String n, String l, boolean r) { return new Field(n, l, Type.TEXTAREA, r); }

    static Field date(String n, String l, boolean r) { return new Field(n, l, Type.DATE, r); }

    static Field num(String n, String l, boolean r) { return new Field(n, l, Type.NUMBER, r); }

    static Field money(String n, String l, boolean r) { return new Field(n, l, Type.MONEY, r); }

    static Field bool(String n, String l) { return new Field(n, l, Type.BOOL, false); }

    static Transition t(String action, String label, String[] from, String to, String perm, Field... params) { return new Transition(action, label, List.of(from), to, perm, false, List.of(params)); }

    static Transition ta(String action, String label, String[] from, String to, String perm, Field... params) { return new Transition(action, label, List.of(from), to, perm, true, List.of(params)); }

    static String[] s(String... v) { return v; }

    static List<DocType> docTypes() {
        DocType position = base(POSITION, "Position", "POS").statuses("ACTIVE", "CLOSED").initial("ACTIVE").editable("ACTIVE").company("companyCode")
                .field(text("title", "Position title", true)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(text("costCentre", "Cost centre (organisation unit code)", true))
                .field(num("headcount", "Approved headcount (positions to fill)", true)).field(Field.doc("reportsTo", "Reports to position", false, POSITION)).field(text("jobFamily", "Job family", false)).field(Field.ref("jobCode", "Job code from the job catalogue (HCM-006)", false, HcmB1Kinds.R_JOB)).field(bool("critical", "Critical position (succession planning focus)"))
                .field(text("nextPositions", "Career path: positions a person in this one can move to next (position numbers, comma-separated)", false))
                .transition(t("close", "Close position", s("ACTIVE"), "CLOSED", "hcm.position.close", text("reason", "Reason", false))).build();
        DocType history = base(JOBHISTORY, "Job history entry", "JH").statuses("RECORDED").initial("RECORDED").editable()
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(date("effectiveDate", "Effective date", true))
                .field(Field.enumOf("changeType", "Type of change", true, "HIRE", "TRANSFER", "PROMOTION", "MANAGER_CHANGE", "POSITION_CHANGE", "TERMINATION", "CONFIRMATION", "PROBATION_EXTENDED", "OTHER")).field(text("summary", "What changed", true)).build();
        DocType empdoc = base(EMPDOC, "Employee document", "ED").statuses("ACTIVE", "ARCHIVED").initial("ACTIVE").editable("ACTIVE")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(Field.enumOf("category", "Category", true, "CONTRACT", "CERTIFICATE", "POLICY_ACK", "QUALIFICATION", "OTHER")).field(text("title", "Title", true))
                .field(text("storageRef", "Where the file is kept (file name or storage reference; the file itself is not stored in AlphaVyne)", true)).field(date("expiryDate", "Valid until", false)).field(bool("confidential", "Confidential"))
                .transition(t("archive", "Archive", s("ACTIVE"), "ARCHIVED", "hcm.empdoc.archive")).build();
        DocType ga = base(GLOBALASSIGN, "Global assignment", "GA").statuses("PLANNED", "ACTIVE", "ENDED", "CANCELLED").initial("PLANNED").editable("PLANNED")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(Field.enumOf("assignmentType", "Type", true, "SHORT_TERM", "LONG_TERM", "COMMUTER", "PERMANENT_TRANSFER"))
                .field(text("homeCountry", "Home country (ISO code)", true)).field(text("hostCountry", "Host country (ISO code)", true)).field(date("startDate", "Start", true)).field(date("endDate", "Planned end", false)).field(text("hostCostCentre", "Host cost centre", false))
                .line(text("component", "Pay component (name only; no amounts or tax)", true)).line(num("homePct", "Home share %", true)).line(num("hostPct", "Host share %", true))
                .transition(t("activate", "Start assignment", s("PLANNED"), "ACTIVE", "hcm.globalassign.manage")).transition(t("end", "End assignment", s("ACTIVE"), "ENDED", "hcm.globalassign.manage", date("endDate", "End date", true)))
                .transition(t("cancel", "Cancel", s("PLANNED"), "CANCELLED", "hcm.globalassign.manage")).build();
        DocType task = base(TASK, "HR task", "HT").statuses("OPEN", "DONE", "CANCELLED").initial("OPEN").editable("OPEN")
                .field(text("title", "Task", true)).field(text("assignee", "Assigned to (login name)", true)).field(Field.doc("employee", "About employee", false, EMPLOYEE)).field(date("dueDate", "Due date", false))
                .field(Field.enumOf("category", "Category", true, "ONBOARDING", "RULE", "REVIEW", "LEARNING", "OFFBOARDING", "OTHER")).field(text("source", "Source document", false)).field(Field.doc("onboarding", "Onboarding case", false, ONBOARDING))
                .field(text("phase", "Phase", false)).field(bool("mandatory", "Must be done before the onboarding can move on")).field(Field.enumOf("kind", "Kind of work", false, "DOCUMENT", "FORM", "POLICY", "EQUIPMENT", "ACCESS", "CHECKIN", "MEETING", "OTHER"))
                .transition(t("complete", "Mark done", s("OPEN"), "DONE", "hcm.task.complete")).transition(t("cancel", "Cancel", s("OPEN"), "CANCELLED", "hcm.task.update")).build();

        DocType req = base(REQUISITION, "Job requisition", "RQ").statuses("DRAFT", "SUBMITTED", "APPROVED", "OPEN", "FILLED", "CLOSED", "REJECTED").editable("DRAFT", "REJECTED").company("companyCode")
                .field(text("title", "Job title", true)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(text("costCentre", "Cost centre", true)).field(Field.doc("positionCode", "Position being filled (checked against approved headcount)", false, POSITION))
                .field(num("openings", "Number of openings", true)).field(Field.doc("hiringManager", "Hiring manager", true, EMPLOYEE)).field(area("justification", "Business justification (internal)", false)).field(area("publicDescription", "Job description shown to candidates on the career site and job boards (public text: no internal or personal data)", false)).field(date("targetDate", "Target start date", false))
                .field(Field.enumOf("employmentType", "Employment type", true, EMPLOYMENT))
                .transition(t("submit", "Submit for approval", s("DRAFT", "REJECTED"), "SUBMITTED", "hcm.requisition.submit"))
                .transition(ta("approve", "Approve", s("SUBMITTED"), "APPROVED", "hcm.requisition.approve"))
                .transition(t("reject", "Reject", s("SUBMITTED"), "REJECTED", "hcm.requisition.approve", text("reason", "Reason", true)))
                .transition(t("post", "Post the job", s("APPROVED"), "OPEN", "hcm.requisition.post", bool("internal", "Internal job board"), bool("careerSite", "Career site"), bool("jobBoard", "External job boards"), bool("social", "Social media")))
                .transition(t("recordposting", "Record a manual posting (Naukri, LinkedIn... posted by HR; A-600)", s("OPEN"), "OPEN", "hcm.requisition.post", Field.enumOf("board", "Where it was posted", true, "NAUKRI", "LINKEDIN", "OTHER"), text("url", "Posting URL", true), money("cost", "Posting cost (minor units, optional)", false), date("postedOn", "Posted on", false)))
                .transition(t("close", "Close requisition", s("APPROVED", "OPEN"), "CLOSED", "hcm.requisition.post", text("reason", "Reason", false))).build();
        DocType cand = base(CANDIDATE, "Candidate", "CA").statuses("POOL", "ACTIVE", "HIRED", "REJECTED", "WITHDRAWN").initial("POOL").editable("POOL", "ACTIVE")
                .field(text("name", "Name", true)).field(text("email", "Email", true)).field(text("phone", "Phone", false)).field(Field.enumOf("source", "Source", true, "REFERRAL", "CAREER_SITE", "JOB_BOARD", "SOCIAL", "AGENCY", "CAMPUS", "OTHER"))
                .field(Field.ref("pool", "Talent pool", false, R_TALENT_POOL)).field(bool("nurtureConsent", "Agreed to receive career news by e-mail")).field(bool("nurtureOptOut", "Opted out of career news")).field(text("currentEmployer", "Current employer", false)).field(area("notes", "Notes", false))
                .line(date("contactDate", "Contact date", true)).line(Field.enumOf("channel", "Channel", true, "EMAIL", "CALL", "EVENT", "MEETING", "OTHER")).line(text("note", "What was discussed", true))
                .transition(t("withdraw", "Withdraw from process", s("POOL", "ACTIVE"), "WITHDRAWN", "hcm.candidate.update")).optionalLines().build();
        DocType app = base(APPLICATION, "Application", "AP").statuses("APPLIED", "SCREENING", "INTERVIEW", "OFFER", "HIRED", "REJECTED", "WITHDRAWN").initial("APPLIED").editable("APPLIED")
                .field(Field.doc("candidate", "Candidate", true, CANDIDATE)).field(Field.doc("requisition", "Requisition", true, REQUISITION)).field(date("appliedOn", "Applied on", true))
                .field(text("channel", "Applied through (set by the career site)", false)).field(text("careerSite", "Career site", false)).field(area("coverNote", "Cover note from the candidate", false))
                .transition(t("screen", "Move to screening", s("APPLIED"), "SCREENING", "hcm.application.decide")).transition(t("interview", "Move to interviews", s("SCREENING"), "INTERVIEW", "hcm.application.decide"))
                .transition(t("offerstage", "Move to offer", s("INTERVIEW"), "OFFER", "hcm.application.decide"))
                .transition(t("hire", "Hire (creates the employee and onboarding)", s("OFFER"), "HIRED", "hcm.application.hire", text("costCentre", "Cost centre (default: the requisition's)", false)))
                .transition(t("reject", "Reject", s("APPLIED", "SCREENING", "INTERVIEW", "OFFER"), "REJECTED", "hcm.application.decide", text("reason", "Reason", true)))
                .transition(t("withdraw", "Candidate withdrew", s("APPLIED", "SCREENING", "INTERVIEW", "OFFER"), "WITHDRAWN", "hcm.application.decide")).build();
        DocType interview = base(INTERVIEW, "Interview", "IV").statuses("SCHEDULED", "COMPLETED", "CANCELLED").initial("SCHEDULED").editable("SCHEDULED")
                .field(Field.doc("application", "Application", true, APPLICATION)).field(text("round", "Round (screen, technical, panel...)", true)).field(date("scheduledDate", "Date", true)).field(text("startTime", "Start time (HH:mm)", true))
                .field(num("durationMinutes", "Duration in minutes", true)).field(Field.doc("interviewer", "Interviewer", true, EMPLOYEE)).field(Field.enumOf("mode", "Mode", true, "ONSITE", "VIDEO", "PHONE")).field(text("location", "Room or meeting link", false))
                .transition(t("complete", "Mark completed", s("SCHEDULED"), "COMPLETED", "hcm.interview.update")).transition(t("cancel", "Cancel", s("SCHEDULED"), "CANCELLED", "hcm.interview.update")).build();
        DocType score = base(SCORECARD, "Interview scorecard", "SC").statuses("DRAFT", "SUBMITTED").editable("DRAFT")
                .field(Field.doc("interview", "Interview", true, INTERVIEW)).field(Field.enumOf("recommendation", "Recommendation", true, "STRONG_YES", "YES", "NO", "STRONG_NO")).field(area("comments", "Overall comments", false))
                .line(text("criterion", "Criterion", true)).line(num("rating", "Rating (1 to 5)", true)).line(text("comment", "Comment", false))
                .transition(t("submit", "Submit (locks it)", s("DRAFT"), "SUBMITTED", "hcm.scorecard.submit")).build();
        DocType offer = base(OFFER, "Offer", "OF").statuses("DRAFT", "SUBMITTED", "APPROVED", "SENT", "ACCEPTED", "DECLINED", "WITHDRAWN").editable("DRAFT").currency("currency")
                .field(Field.doc("application", "Application", true, APPLICATION)).field(text("jobTitle", "Job title", true)).field(Field.ref("payGrade", "Pay grade (the salary must be inside its range)", false, R_PAY_GRADE)).field(money("annualBase", "Annual base salary", true))
                .field(new Field("currency", "Currency", Type.CURRENCY, true)).field(money("bonus", "Sign-on or annual bonus", false)).field(date("startDate", "Start date", true)).field(Field.enumOf("employmentType", "Employment type", true, EMPLOYMENT))
                .field(date("expiryDate", "Offer valid until", true)).field(date("contractEnd", "Contract end date (contract and contingent offers)", false)).amount("annualBase")
                .transition(t("submit", "Submit for approval", s("DRAFT"), "SUBMITTED", "hcm.offer.submit")).transition(ta("approve", "Approve", s("SUBMITTED"), "APPROVED", "hcm.offer.approve"))
                .transition(t("reject", "Send back", s("SUBMITTED"), "DRAFT", "hcm.offer.approve", text("reason", "Reason", true))).transition(t("send", "Send to candidate (generates the letter)", s("APPROVED"), "SENT", "hcm.offer.send"))
                .transition(t("accept", "Record acceptance", s("SENT"), "ACCEPTED", "hcm.offer.send", date("acceptedOn", "Accepted on", true), text("signedName", "Click to sign: type the candidate's full name as it appears on the letter (internal evidence, not a qualified e-signature; A-602)", true))).transition(t("decline", "Record decline", s("SENT"), "DECLINED", "hcm.offer.send", text("reason", "Reason", false)))
                .transition(t("withdraw", "Withdraw", s("DRAFT", "SUBMITTED", "APPROVED", "SENT"), "WITHDRAWN", "hcm.offer.send")).build();
        DocType onb = base(ONBOARDING, "Onboarding case", "OB").statuses("PREBOARDING", "ACTIVE", "COMPLETED", "CANCELLED").initial("PREBOARDING").editable("PREBOARDING", "ACTIVE")
                .field(Field.doc("employee", "New hire", true, EMPLOYEE)).field(Field.doc("buddy", "Buddy", false, EMPLOYEE)).field(Field.doc("mentor", "Mentor", false, EMPLOYEE))
                .transition(t("refresh", "Create missing tasks (after linking the new hire's login or buddy)", s("PREBOARDING"), "PREBOARDING", "hcm.onboarding.manage"))
                .transition(t("start", "Day one: start (pre-boarding tasks must be done)", s("PREBOARDING"), "ACTIVE", "hcm.onboarding.manage")).transition(t("complete", "Complete (all required tasks done)", s("ACTIVE"), "COMPLETED", "hcm.onboarding.manage"))
                .transition(t("cancel", "Cancel", s("PREBOARDING", "ACTIVE"), "CANCELLED", "hcm.onboarding.manage")).build();
        return List.of(position, history, empdoc, ga, task, req, cand, app, interview, score, offer, onb);
    }

    static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, R_ONBOARDING_TASK, "Onboarding task templates (generated for each new hire)", List.of(text("name", "Task", true), Field.enumOf("phase", "Phase", true, "PRE_BOARDING", "DAY_1", "DAY_30", "DAY_60", "DAY_90"),
                        num("offsetDays", "Due, days from joining date (negative = before)", true), Field.enumOf("owner", "Done by", true, "NEW_HIRE", "MANAGER", "BUDDY", "FIXED"), text("assignee", "Login name when 'Done by' is FIXED (HR, IT, facilities...)", false),
                        Field.enumOf("kind", "Kind", true, "DOCUMENT", "FORM", "POLICY", "EQUIPMENT", "ACCESS", "CHECKIN", "MEETING", "OTHER"), bool("mandatory", "Required")), "onboardingtask"),
                new RefKind(MODULE, R_TALENT_POOL, "Talent pools", List.of(text("name", "Name", true), Field.enumOf("scope", "For", true, "CANDIDATES", "EMPLOYEES")), "talentpool"),
                new RefKind(MODULE, R_HR_RULE, "HR business rules (validation and workflow triggers)", List.of(text("name", "Name", true), text("docKind", "Document kind (e.g. EMPLOYEE, LEAVEREQUEST)", true), Field.enumOf("event", "When", true, "SAVE", "ACTION"), text("action", "Action name for 'ACTION' (blank = any)", false),
                        text("field", "Field of the document", true), Field.enumOf("op", "Condition", true, "EQ", "NE", "GT", "GE", "LT", "LE", "EMPTY", "NOT_EMPTY", "IN"), text("value", "Value (for IN: comma-separated)", false),
                        Field.enumOf("match", "With further conditions: ALL must hold (default) or ANY of them", false, "ALL", "ANY"),
                        text("field2", "Second condition: field", false), Field.enumOf("op2", "Second condition", false, "EQ", "NE", "GT", "GE", "LT", "LE", "EMPTY", "NOT_EMPTY", "IN"), text("value2", "Second condition: value", false),
                        text("field3", "Third condition: field", false), Field.enumOf("op3", "Third condition", false, "EQ", "NE", "GT", "GE", "LT", "LE", "EMPTY", "NOT_EMPTY", "IN"), text("value3", "Third condition: value", false),
                        Field.enumOf("outcome", "Then", true, "BLOCK", "FLAG", "TASK", "SET"), text("message", "Message shown or task title", true), text("assignee", "Login name that receives the task (outcome TASK)", false),
                        text("setField", "Outcome SET (hcm.rules.set_actions_enabled): the field to fill. Never the number, status, employee or login fields", false), text("setValue", "Outcome SET: the value to write, or @field to copy another field of the document. A value beginning @ in a condition compares with that field (HCM-022)", false)), "hrrule"));
    }

    static List<RefSeed> demoReferenceData() {
        return List.of(
                new RefSeed(R_ONBOARDING_TASK, "SIGN-CONTRACT", Map.of("name", "Sign the employment contract and upload it (demo template)", "phase", "PRE_BOARDING", "offsetDays", -7L, "owner", "NEW_HIRE", "kind", "DOCUMENT", "mandatory", true)),
                new RefSeed(R_ONBOARDING_TASK, "ACK-POLICIES", Map.of("name", "Acknowledge the code of conduct and IT policy (demo template)", "phase", "PRE_BOARDING", "offsetDays", -3L, "owner", "NEW_HIRE", "kind", "POLICY", "mandatory", true)),
                new RefSeed(R_ONBOARDING_TASK, "LAPTOP", Map.of("name", "Prepare laptop and accessories (demo template)", "phase", "PRE_BOARDING", "offsetDays", -2L, "owner", "FIXED", "assignee", "hr", "kind", "EQUIPMENT", "mandatory", true)),
                new RefSeed(R_ONBOARDING_TASK, "ACCESS", Map.of("name", "Provision system access (demo template)", "phase", "DAY_1", "offsetDays", 0L, "owner", "FIXED", "assignee", "hr", "kind", "ACCESS", "mandatory", false)),
                new RefSeed(R_ONBOARDING_TASK, "BUDDY-INTRO", Map.of("name", "Meet your buddy (demo template)", "phase", "DAY_1", "offsetDays", 1L, "owner", "BUDDY", "kind", "MEETING", "mandatory", false)),
                new RefSeed(R_ONBOARDING_TASK, "CHECKIN-30", Map.of("name", "30-day check-in with the manager (demo template)", "phase", "DAY_30", "offsetDays", 30L, "owner", "MANAGER", "kind", "CHECKIN", "mandatory", false)),
                new RefSeed(R_ONBOARDING_TASK, "CHECKIN-60", Map.of("name", "60-day check-in with the manager (demo template)", "phase", "DAY_60", "offsetDays", 60L, "owner", "MANAGER", "kind", "CHECKIN", "mandatory", false)),
                new RefSeed(R_ONBOARDING_TASK, "CHECKIN-90", Map.of("name", "90-day review with the manager (demo template)", "phase", "DAY_90", "offsetDays", 90L, "owner", "MANAGER", "kind", "CHECKIN", "mandatory", false)),
                new RefSeed(R_TALENT_POOL, "ENG", Map.of("name", "Engineering candidates (demo)", "scope", "CANDIDATES")));
    }
}
