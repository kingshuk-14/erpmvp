package com.alphaxine.alphavyne.hcm.api;

import static com.alphaxine.alphavyne.hcm.api.HcmB1Kinds.*;
import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;
import static com.alphaxine.alphavyne.hcm.api.HcmPeopleTypes.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;

/**
 * Wave B2 personal-data and employee-service kinds that need no statutory constant: bank details (HCM-013), consent and data subject requests (HCM-115, 116), grievances (HCM-118), background checks (HCM-061),
 * configurable forms (HCM-063, 065), travel requests (HCM-101, 102), incentives (HCM-088), benefit plans and enrolment (HCM-098). All are off until their switch is on. No statutory form, rate or deadline ships (A-1600 ff).
 */
final class HcmB1PrivacyTypes {
    private HcmB1PrivacyTypes() {}

    static List<DocType> docTypes() {
        DocType bank = base(EMPBANK, "Employee bank account", "EB").statuses("ACTIVE", "ARCHIVED").initial("ACTIVE").editable("ACTIVE")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(text("holderName", "Account holder", true)).field(text("bankName", "Bank", true)).field(text("accountNumber", "Account number (shown masked except to holders of hcm.empbank.reveal)", true))
                .field(text("branchCode", "Branch or routing code (format is not checked; it differs by country)", false)).field(text("country", "Country (ISO code)", false)).field(bool("primary", "Primary account"))
                .transition(t("archive", "Archive", s("ACTIVE"), "ARCHIVED", "hcm.empbank.update")).build();
        DocType consent = base(CONSENT, "Consent record", "CN").statuses("GIVEN", "WITHDRAWN").initial("GIVEN").editable()
                .field(Field.doc("employee", "Data principal", true, EMPLOYEE)).field(Field.ref("purpose", "Purpose", true, R_CONSENT_PURPOSE)).field(date("givenOn", "Given on", true)).field(date("withdrawnOn", "Withdrawn on", false))
                .transition(t("withdraw", "Withdraw consent", s("GIVEN"), "WITHDRAWN", "hcm.consent.create")).build();
        DocType dsar = base(DSAR, "Data subject request", "DS").statuses("RECEIVED", "IN_PROGRESS", "FULFILLED", "REFUSED").initial("RECEIVED").editable("RECEIVED")
                .field(Field.doc("employee", "Data principal", true, EMPLOYEE)).field(Field.enumOf("requestType", "Request", true, "ACCESS", "CORRECTION", "ERASURE", "PORTABILITY", "OBJECTION", "OTHER")).field(date("receivedOn", "Received on", true))
                .field(date("dueOn", "Answer by (from privacy.request.response_days; set by the system)", false)).field(area("details", "Details", false)).field(text("response", "Response", false))
                .transition(t("start", "Start handling", s("RECEIVED"), "IN_PROGRESS", "hcm.dsar.manage"))
                .transition(t("fulfil", "Fulfilled", s("RECEIVED", "IN_PROGRESS"), "FULFILLED", "hcm.dsar.manage", text("response", "What was done", true)))
                .transition(t("refuse", "Refuse with a reason", s("RECEIVED", "IN_PROGRESS"), "REFUSED", "hcm.dsar.manage", text("response", "Reason", true))).build();
        DocType gv = base(GRIEVANCE, "Grievance (restricted)", "GV").statuses("OPEN", "INVESTIGATING", "CLOSED").initial("OPEN").editable("OPEN")
                .field(Field.doc("employee", "Complainant", true, EMPLOYEE)).field(Field.enumOf("category", "Category", true, "HARASSMENT", "DISCRIMINATION", "CONDUCT", "WORKPLACE", "OTHER")).field(area("description", "Describe what happened", true))
                .field(Field.doc("investigator", "Investigator", false, EMPLOYEE)).field(date("dueDate", "Target date (hcm.grievance.target_days; legal timelines are A-1604)", false)).field(text("outcome", "Outcome", false))
                .transition(t("investigate", "Start the investigation", s("OPEN"), "INVESTIGATING", "hcm.grievance.manage", Field.doc("investigator", "Investigator", true, EMPLOYEE)))
                .transition(t("close", "Close with an outcome", s("OPEN", "INVESTIGATING"), "CLOSED", "hcm.grievance.manage", text("outcome", "Outcome", true))).build();
        DocType bgv = base(BGV, "Background check", "BG").statuses("REQUESTED", "CLEARED", "ADVERSE", "CANCELLED").initial("REQUESTED").editable("REQUESTED")
                .field(Field.doc("employee", "Person checked", true, EMPLOYEE)).field(Field.ref("checkType", "Check", true, R_BGV_CHECK)).field(text("vendor", "Vendor (the check itself is done outside)", false)).field(Field.doc("consent", "Consent record (required, must be given)", true, CONSENT))
                .field(date("requestedOn", "Requested on", true)).field(text("result", "Result summary (no report content)", false))
                .transition(t("clear", "Record: cleared", s("REQUESTED"), "CLEARED", "hcm.bgv.manage", text("result", "Result", false)))
                .transition(t("adverse", "Record: adverse finding", s("REQUESTED"), "ADVERSE", "hcm.bgv.manage", text("result", "Result", true)))
                .transition(t("cancel", "Cancel", s("REQUESTED"), "CANCELLED", "hcm.bgv.manage")).build();
        DocType fs = base(FORMSUB, "Form submission", "FS").statuses("SUBMITTED", "ACCEPTED", "RETURNED").initial("SUBMITTED").editable("SUBMITTED")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(Field.ref("form", "Form", true, R_FORM_DEF)).field(area("answers", "Answers, one key=value per line", true)).field(text("signedName", "Typed signature (the person's full name)", false)).field(text("signedOn", "Signed on (set by the system)", false)).field(text("reviewNote", "Review note", false))
                .transition(t("accept", "Accept", s("SUBMITTED"), "ACCEPTED", "hcm.formsub.review")).transition(t("return", "Return for correction", s("SUBMITTED"), "RETURNED", "hcm.formsub.review", text("reviewNote", "What to fix", true))).build();
        DocType tr = base(TRAVELREQ, "Travel request", "TR").statuses("SUBMITTED", "APPROVED", "REJECTED", "CANCELLED", "CLAIMED").initial("SUBMITTED").editable("SUBMITTED")
                .field(Field.doc("employee", "Traveller", true, EMPLOYEE)).field(text("purpose", "Purpose", true)).field(text("fromCity", "From", true)).field(text("toCity", "To", true)).field(date("departDate", "Departure", true)).field(date("returnDate", "Return", true))
                .field(Field.ref("policy", "Travel policy", false, R_TRAVEL_POLICY)).field(num("estimateMinor", "Estimated cost in minor units", true)).field(text("currency", "Currency", true)).field(text("project", "Project (PJ-nnn) to charge", false)).field(text("exception", "Reason, when the estimate is above the policy", false)).field(text("expenseClaim", "Expense claim number (set when claimed)", false))
                .transition(t("approve", "Approve", s("SUBMITTED"), "APPROVED", "hcm.travelreq.approve")).transition(t("reject", "Reject", s("SUBMITTED"), "REJECTED", "hcm.travelreq.approve", text("reason", "Reason", true)))
                .transition(t("claimed", "Link the expense claim", s("APPROVED"), "CLAIMED", "hcm.travelreq.create", text("expenseClaim", "Expense claim number", true))).transition(t("cancel", "Cancel", s("SUBMITTED", "APPROVED"), "CANCELLED", "hcm.travelreq.create")).build();
        DocType inc = base(INCENTIVE, "Incentive award", "IN").statuses("PROPOSED", "APPROVED", "REJECTED", "PAID").initial("PROPOSED").editable("PROPOSED")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(Field.ref("plan", "Incentive plan", true, R_INCENTIVE_PLAN)).field(text("period", "Period", true)).field(num("targetMinor", "Target amount in minor units", true)).field(num("achievementPct", "Achievement in percent", true)).field(num("payoutMinor", "Payout in minor units (target x achievement, limited by the plan cap; set by the system)", false))
                .transition(t("approve", "Approve", s("PROPOSED"), "APPROVED", "hcm.incentive.approve")).transition(t("reject", "Reject", s("PROPOSED"), "REJECTED", "hcm.incentive.approve", text("reason", "Reason", true)))
                .transition(t("paid", "Record as paid (payment itself is made outside payroll until payroll is approved)", s("APPROVED"), "PAID", "hcm.incentive.approve")).build();
        DocType be = base(BENEFITENROL, "Benefit enrolment", "BE").statuses("ENROLLED", "WAIVED", "ENDED").initial("ENROLLED").editable("ENROLLED")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(Field.ref("plan", "Benefit plan", true, R_BENEFIT_PLAN)).field(text("dependants", "Covered dependants: DEPENDANT numbers, comma-separated", false))
                .transition(t("end", "End the enrolment", s("ENROLLED"), "ENDED", "hcm.benefitenrol.update")).build();
        return List.of(bank, consent, dsar, gv, bgv, fs, tr, inc, be);
    }

    static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, R_CONSENT_PURPOSE, "Consent purposes (HCM-116): what a person can consent to. None shipped; the company states its own purposes", List.of(text("name", "Purpose", true), area("description", "What is done with the data", true), bool("demo", "DEMO record")), "consentpurpose"),
                new RefKind(MODULE, R_BGV_CHECK, "Background check types (HCM-061). None shipped", List.of(text("name", "Name", true), bool("demo", "DEMO record")), "bgvcheck"),
                new RefKind(MODULE, R_FORM_DEF, "Form definitions (HCM-063, 065): fields as lines of key|label|TYPE|required (TYPE is TEXT, NUMBER, DATE or YESNO). No statutory form ships; the company enters its own (A-1600)", List.of(text("name", "Name", true), area("fields", "Fields, one per line: key|label|TYPE|Y or N", true), bool("signature", "Needs a typed signature"), bool("demo", "DEMO record")), "formdef"),
                new RefKind(MODULE, R_TRAVEL_POLICY, "Travel policies (HCM-101): a daily limit per trip day. None shipped", List.of(text("name", "Name", true), num("maxPerDayMinor", "Most per trip day in minor units (blank = no limit)", false), bool("demo", "DEMO record")), "travelpolicy"),
                new RefKind(MODULE, R_INCENTIVE_PLAN, "Incentive plans (HCM-088). None shipped", List.of(text("name", "Name", true), num("capPct", "Most achievement paid, in percent (blank = no cap)", false), bool("demo", "DEMO record")), "incentiveplan"),
                new RefKind(MODULE, R_BENEFIT_PLAN, "Benefit plans (HCM-098). None shipped", List.of(text("name", "Name", true), date("windowFrom", "Enrolment opens", false), date("windowTo", "Enrolment closes", false), num("maxDependants", "Most covered dependants (blank = no limit)", false), text("eligibleGrades", "Eligible grades, comma-separated (blank = all)", false), bool("demo", "DEMO record")), "benefitplan"));
    }
}
