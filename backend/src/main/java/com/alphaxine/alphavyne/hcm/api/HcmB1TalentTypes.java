package com.alphaxine.alphavyne.hcm.api;

import static com.alphaxine.alphavyne.hcm.api.HcmB1Kinds.*;
import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;
import static com.alphaxine.alphavyne.hcm.api.HcmPeopleTypes.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;

/** Wave B1 talent: training requests and budgets (HCM-083), curricula and learning plans (HCM-082), mentoring (HCM-092), 360 feedback (HCM-075), improvement plans (HCM-078), project feedback (HCM-077), referrals and agencies (HCM-060). */
final class HcmB1TalentTypes {
    private HcmB1TalentTypes() {}

    static List<DocType> docTypes() {
        DocType tq = base(TRAINREQ, "Training request", "TQ").statuses("SUBMITTED", "APPROVED", "REJECTED", "COMPLETED", "CANCELLED").initial("SUBMITTED").editable("SUBMITTED")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(text("title", "Course or event", true)).field(Field.ref("vendor", "Training vendor", false, R_TRAINING_VENDOR)).field(Field.ref("budget", "Training budget it is charged to", false, R_TRAINING_BUDGET))
                .field(num("costMinor", "Cost in minor units of the budget currency", false)).field(date("startDate", "Starts", false)).field(date("endDate", "Ends", false)).field(text("justification", "Why it helps the work", true)).field(text("completedOn", "Completed on", false))
                .transition(t("approve", "Approve", s("SUBMITTED"), "APPROVED", "hcm.trainreq.approve"))
                .transition(t("reject", "Reject", s("SUBMITTED"), "REJECTED", "hcm.trainreq.approve", text("reason", "Reason", true)))
                .transition(t("complete", "Record completion", s("APPROVED"), "COMPLETED", "hcm.trainreq.complete", date("completedOn", "Completed on", true)))
                .transition(t("cancel", "Cancel", s("SUBMITTED", "APPROVED"), "CANCELLED", "hcm.trainreq.create")).build();
        DocType lp = base(LEARNPLAN, "Learning plan", "LP").statuses("ACTIVE", "COMPLETED", "CANCELLED").initial("ACTIVE").editable("ACTIVE")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(Field.ref("curriculum", "Curriculum it follows", false, R_CURRICULUM)).field(text("title", "Plan name", true)).field(area("items", "Courses and milestones, one per line", true)).field(date("targetDate", "Finish by", false)).field(text("progress", "Progress note", false))
                .transition(t("complete", "Mark complete", s("ACTIVE"), "COMPLETED", "hcm.learnplan.update")).transition(t("cancel", "Cancel", s("ACTIVE"), "CANCELLED", "hcm.learnplan.update")).build();
        DocType mn = base(MENTORSHIP, "Mentoring pair", "MN").statuses("PROPOSED", "ACTIVE", "ENDED").initial("PROPOSED").editable("PROPOSED")
                .field(Field.doc("mentor", "Mentor", true, EMPLOYEE)).field(Field.doc("mentee", "Mentee", true, EMPLOYEE)).field(text("focus", "Focus area", false)).field(area("goals", "Goals", false)).field(date("startDate", "Starts", false)).field(date("endDate", "Ended on", false))
                .transition(t("activate", "Start the mentoring", s("PROPOSED"), "ACTIVE", "hcm.mentorship.manage", date("startDate", "Starts", true)))
                .transition(t("end", "End the mentoring", s("PROPOSED", "ACTIVE"), "ENDED", "hcm.mentorship.manage", date("endDate", "Ended on", true))).build();
        DocType fb = base(FB360, "360 feedback round", "FB").statuses("OPEN", "CLOSED").initial("OPEN").editable("OPEN")
                .field(Field.doc("employee", "Person being reviewed", true, EMPLOYEE)).field(text("cycle", "Round name", true)).field(text("raters", "Raters: employee numbers, comma-separated", true)).field(date("dueDate", "Answer by", false))
                .transition(t("close", "Close the round", s("OPEN"), "CLOSED", "hcm.feedback360.manage")).build();
        DocType fr = base(FB360RESP, "360 feedback answer", "FR").statuses("SUBMITTED").initial("SUBMITTED").editable()
                .field(Field.doc("feedback", "Round", true, FB360)).field(Field.doc("rater", "Rater (set by the system)", false, EMPLOYEE)).field(num("score", "Overall score 1 to 5", true)).field(area("comment", "Comment", false)).build();
        DocType pip = base(PIP, "Performance improvement plan", "PP").statuses("ACTIVE", "COMPLETED_SUCCESS", "COMPLETED_NOT_MET", "CANCELLED").initial("ACTIVE").editable("ACTIVE")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(area("reason", "Reason for the plan", true)).field(date("startDate", "Starts", true)).field(date("endDate", "Review date", true)).field(area("goals", "Expected improvements and support", true)).field(area("checkpoints", "Check-in notes", false)).field(text("outcome", "Outcome note", false))
                .transition(t("succeed", "Close: expectations met", s("ACTIVE"), "COMPLETED_SUCCESS", "hcm.pip.close", text("outcome", "Outcome", true)))
                .transition(t("notmet", "Close: expectations not met", s("ACTIVE"), "COMPLETED_NOT_MET", "hcm.pip.close", text("outcome", "Outcome", true)))
                .transition(t("cancel", "Cancel", s("ACTIVE"), "CANCELLED", "hcm.pip.close", text("outcome", "Reason", true))).build();
        DocType pf = base(PROJFEEDBACK, "Project feedback on a team member", "PF").statuses("SUBMITTED").initial("SUBMITTED").editable()
                .field(Field.doc("employee", "Team member", true, EMPLOYEE)).field(text("project", "Project (PJ-nnn)", true)).field(date("periodEnd", "Period end", true)).field(num("rating", "Rating 1 to 5", true)).field(area("comment", "Comment", false)).field(Field.doc("author", "Given by (set by the system)", false, EMPLOYEE)).build();
        DocType rf = base(REFERRAL, "Employee referral", "RF").statuses("SUBMITTED", "HIRED", "NOT_HIRED", "BONUS_PAID").initial("SUBMITTED").editable("SUBMITTED")
                .field(Field.doc("referrer", "Referred by", true, EMPLOYEE)).field(text("candidateName", "Candidate name", true)).field(text("candidateEmail", "Candidate email (personal data)", true)).field(text("role", "Role or requisition", true)).field(Field.ref("agency", "Agency (for agency referrals)", false, R_AGENCY))
                .field(date("hiredOn", "Joined on", false)).field(text("bonusDueOn", "Bonus payable from (set by the system)", false)).field(text("bonusMinor", "Bonus in minor units (set by the system from hcm.referral.bonus_minor)", false))
                .transition(t("hire", "Record the hire", s("SUBMITTED"), "HIRED", "hcm.referral.manage", date("hiredOn", "Joined on", true)))
                .transition(t("nothire", "Not hired", s("SUBMITTED"), "NOT_HIRED", "hcm.referral.manage"))
                .transition(t("paid", "Bonus paid (recorded; payment is made outside)", s("HIRED"), "BONUS_PAID", "hcm.referral.manage")).build();
        return List.of(tq, lp, mn, fb, fr, pip, pf, rf);
    }

    static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, R_TRAINING_VENDOR, "Training vendors (HCM-083). None shipped", List.of(text("name", "Name", true), text("contact", "Contact", false), bool("demo", "DEMO record")), "trainingvendor"),
                new RefKind(MODULE, R_TRAINING_BUDGET, "Training budgets (HCM-083): an amount for a scope and year; requests are checked against it when hcm.training.budget_check is on", List.of(text("name", "Name", true), text("scope", "Cost centre or unit it covers (blank = whole company)", false), num("year", "Year", true), num("amountMinor", "Budget in minor units", true), bool("demo", "DEMO record")), "trainingbudget"),
                new RefKind(MODULE, R_CURRICULUM, "Curricula (HCM-082): a named set of courses. None shipped", List.of(text("name", "Name", true), area("courses", "Courses, one per line", true), bool("demo", "DEMO record")), "curriculum"),
                new RefKind(MODULE, R_MENTOR_PROFILE, "Mentor profiles (HCM-092): who offers mentoring, in which areas, how many mentees. The code is the employee number", List.of(text("areas", "Areas, comma-separated", true), num("maxMentees", "Most mentees at once (blank = hcm.mentoring.max_mentees)", false), bool("demo", "DEMO record")), "mentorprofile"),
                new RefKind(MODULE, R_AGENCY, "Recruitment agencies (HCM-060). None shipped", List.of(text("name", "Name", true), text("contact", "Contact", false), area("terms", "Terms (information)", false), bool("demo", "DEMO record")), "agency"));
    }
}
