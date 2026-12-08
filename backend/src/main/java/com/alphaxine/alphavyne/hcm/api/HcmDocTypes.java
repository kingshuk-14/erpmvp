package com.alphaxine.alphavyne.hcm.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Human capital core: employee master with reporting lines, leave types and leave requests with balances, weekly timesheets (HCM-001, 021, 022 basics). Payroll is NOT part
 * of this module (statutory content, see docs/APPROVALS_REQUIRED.md). Personal data is kept to what the organisation structure and leave need; no identity numbers, bank or pay data.
 */
@Component
public class HcmDocTypes implements DocTypeProvider {
    public static final String MODULE = "hcm";
    public static final String EMPLOYEE = "EMPLOYEE", LEAVE = "LEAVEREQUEST", TIMESHEET = "TIMESHEET", LEAVE_TYPE = "LEAVE_TYPE", HOLIDAY = "HOLIDAY";
    public static final String POSITION = "POSITION", JOBHISTORY = "JOBHISTORY", EMPDOC = "EMPDOC", GLOBALASSIGN = "GLOBALASSIGN", TASK = "TASK", REQUISITION = "REQUISITION", CANDIDATE = "CANDIDATE", APPLICATION = "APPLICATION",
            INTERVIEW = "INTERVIEW", SCORECARD = "SCORECARD", OFFER = "OFFER", ONBOARDING = "ONBOARDING", GOAL = "GOAL", CHECKIN = "CHECKIN", FEEDBACK = "FEEDBACK", RCYCLE = "RCYCLE", REVIEW = "REVIEW", CASSESS = "CASSESS",
            SUCCESSION = "SUCCESSION", IDP = "IDP", SESSION = "SESSION", ENROLMENT = "ENROLMENT", SALARY = "SALARY", CCYCLE = "CCYCLE", CPLAN = "CPLAN", EQUITY = "EQUITY", SURVEY = "SURVEY", SURVEYRESP = "SURVEYRESP", ROSTER = "ROSTER", CAREERSITE = "CAREERSITE",
            OUTBOUND = "OUTBOUND", NURTURE = "NURTURE", PUNCH = "PUNCH", DEMAND = "DEMAND", EQEVENT = "EQEVENT", PAYRUN = "PAYRUN";
    public static final String R_ONBOARDING_TASK = "ONBOARDING_TASK", R_TALENT_POOL = "TALENT_POOL", R_REVIEW_TEMPLATE = "REVIEW_TEMPLATE", R_COMPETENCY = "COMPETENCY", R_ROLE_COMPETENCY = "ROLE_COMPETENCY", R_COURSE = "COURSE",
            R_COMPLIANCE_RULE = "COMPLIANCE_RULE", R_PAY_GRADE = "PAY_GRADE", R_SHIFT = "SHIFT", R_HR_RULE = "HR_RULE", R_COUNTRY_FIELD = "COUNTRY_FIELD", R_PAY_GROUP = "PAY_GROUP", R_PAY_RULESET = "PAY_RULESET";
    public static final String[] EMPLOYMENT = {"PERMANENT", "CONTRACT", "CONTINGENT"};
    public static final String P_EMP_TERMINATE = "hcm.employee.terminate", P_LEAVE_SUBMIT = "hcm.leaverequest.submit", P_LEAVE_DECIDE = "hcm.leaverequest.decide", P_TS_SUBMIT = "hcm.timesheet.submit", P_TS_DECIDE = "hcm.timesheet.decide", P_EMP_CHANGEJOB = "hcm.employee.changejob";

    @Override
    public List<DocType> docTypes() {
        DocType emp = DocType.of(MODULE, EMPLOYEE, "Employee").prefix("EE").statuses("ACTIVE", "TERMINATED").initial("ACTIVE").editable("ACTIVE").date(null).currency(null)
                .field(new Field("name", "Name", Type.TEXT, true)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("costCentre", "Cost centre (organisation unit code)", Type.TEXT, true))
                .field(new Field("position", "Position", Type.TEXT, true)).field(new Field("grade", "Grade (the key of the cost rate used to value this person's approved hours; required to approve timesheets while the margin basis is HOURS)", Type.TEXT, false)).field(new Field("department", "Department", Type.TEXT, false)).field(Field.doc("manager", "Reports to", false, EMPLOYEE))
                .field(Field.enumOf("employmentType", "Employment type", true, EMPLOYMENT)).field(new Field("joiningDate", "Joining date", Type.DATE, true)).field(new Field("email", "Work email", Type.TEXT, false))
                .field(new Field("workCountry", "Country of work (ISO code)", Type.TEXT, false)).field(new Field("countryData", "Country-specific data, one KEY=value per line (the keys are the configured country data fields of the country of work)", Type.TEXTAREA, false))
                .field(new Field("emergencyContact", "Emergency contact (name and phone; the employee can edit it in self-service)", Type.TEXT, false)).field(new Field("homeAddress", "Home address (the employee can edit it in self-service)", Type.TEXT, false)).field(new Field("userName", "Login name in AlphaVyne (so people cannot approve their own requests)", Type.TEXT, false))
                .field(new Field("sourceApplication", "Hired from application (set by the hire action)", Type.TEXT, false)).field(Field.doc("positionCode", "Position (position management; vacancy is checked against its headcount)", false, POSITION)).field(new Field("phone", "Phone", Type.TEXT, false))
                .field(Field.enumOf("gender", "Gender (optional, self-declared; shown only in restricted diversity analytics)", false, "FEMALE", "MALE", "OTHER", "NOT_DISCLOSED"))
                .field(new Field("contractEnd", "Contract end date (required for contract and contingent workers)", Type.DATE, false)).field(new Field("agency", "Agency or contractor (contingent workers)", Type.TEXT, false))
                .field(Field.enumOf("siteAccess", "Site access status (record only; no access-control integration)", false, "NOT_REQUIRED", "REQUESTED", "GRANTED", "REVOKED"))
                .transition(new Transition("changejob", "Change job (transfer, promotion, manager change)", List.of("ACTIVE"), "ACTIVE", P_EMP_CHANGEJOB, false, List.of(new Field("effectiveDate", "Effective date", Type.DATE, true),
                        Field.enumOf("changeType", "Type of change", true, "TRANSFER", "PROMOTION", "MANAGER_CHANGE", "POSITION_CHANGE", "OTHER"), Field.doc("positionCode", "New position", false, POSITION), new Field("position", "New position title", Type.TEXT, false),
                        new Field("costCentre", "New cost centre", Type.TEXT, false), new Field("grade", "New grade", Type.TEXT, false), Field.doc("manager", "New manager", false, EMPLOYEE), new Field("reason", "Reason", Type.TEXT, false))))
                .transition(new Transition("terminate", "Terminate employment", List.of("ACTIVE"), "TERMINATED", P_EMP_TERMINATE, false, List.of(new Field("lastDay", "Last working day", Type.DATE, true), new Field("reason", "Reason", Type.TEXT, false)))).build();
        DocType leave = DocType.of(MODULE, LEAVE, "Leave request").prefix("LR").statuses("DRAFT", "SUBMITTED", "APPROVED", "REJECTED", "CANCELLED").editable("DRAFT").company(null).date(null).currency(null)
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(Field.ref("leaveType", "Leave type", true, LEAVE_TYPE)).field(new Field("fromDate", "First day", Type.DATE, true)).field(new Field("toDate", "Last day", Type.DATE, true))
                .field(new Field("reason", "Reason", Type.TEXT, false))
                .transition(new Transition("submit", "Submit", List.of("DRAFT"), "SUBMITTED", P_LEAVE_SUBMIT))
                .transition(new Transition("approve", "Approve", List.of("SUBMITTED"), "APPROVED", P_LEAVE_DECIDE))
                .transition(new Transition("reject", "Reject", List.of("SUBMITTED"), "REJECTED", P_LEAVE_DECIDE, false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "SUBMITTED", "APPROVED"), "CANCELLED", P_LEAVE_SUBMIT)).build();
        DocType ts = DocType.of(MODULE, TIMESHEET, "Timesheet").prefix("TS").statuses("DRAFT", "SUBMITTED", "APPROVED", "REJECTED").editable("DRAFT", "REJECTED").company(null).date(null).currency(null)
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(new Field("weekStart", "Week starting (Monday)", Type.DATE, true))
                .line(new Field("date", "Date", Type.DATE, true)).line(new Field("hours", "Hours", Type.QTY, true)).line(new Field("activity", "Task, project or WBS element", Type.TEXT, true))
                .transition(new Transition("submit", "Submit", List.of("DRAFT", "REJECTED"), "SUBMITTED", P_TS_SUBMIT))
                .transition(new Transition("approve", "Approve", List.of("SUBMITTED"), "APPROVED", P_TS_DECIDE))
                .transition(new Transition("reject", "Reject", List.of("SUBMITTED"), "REJECTED", P_TS_DECIDE, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        List<DocType> out = new java.util.ArrayList<>(List.of(emp, leave, ts));
        out.addAll(HcmPeopleTypes.docTypes());
        out.addAll(HcmTalentTypes.docTypes());
        out.addAll(HcmRewardTypes.docTypes());
        out.addAll(HcmCareerTypes.docTypes());
        out.addAll(HcmWave5Types.docTypes());
        return out;
    }

    @Override
    public List<RefKind> refKinds() {
        List<RefKind> out = new java.util.ArrayList<>(List.of(new RefKind(MODULE, LEAVE_TYPE, "Leave types (entitlement in whole days per calendar year; blank = no limit). Empty until you enter your own policy",
                List.of(new Field("name", "Name", Type.TEXT, true), new Field("annualDays", "Days per year (blank = unlimited)", Type.NUMBER, false),
                        Field.enumOf("accrual", "Accrual (UPFRONT = the whole year is available from 1 January; MONTHLY = one twelfth per month elapsed, rounded down)", false, "UPFRONT", "MONTHLY"),
                        new Field("carryOverDays", "Most unused days carried into the next year (blank or 0 = none)", Type.NUMBER, false),
                        new Field("carryOverExpiryMonths", "Carried days lapse at the end of this month of the new year, 1 to 12 (blank = they last the whole year)", Type.NUMBER, false),
                        new Field("proRata", "Pro-rata for people who join during the year (the joining month counts whole; days rounded down). Off = the full entitlement", Type.BOOL, false),
                        new Field("demo", "DEMO record (set by the demo seed; excluded from statutory reports)", Type.BOOL, false)), "leavetype"),
                new RefKind(MODULE, HOLIDAY, "Holidays (dates that do not count as leave days; Monday to Friday minus these is the working week). None are built in: enter those of your locations",
                List.of(new Field("name", "Name", Type.TEXT, true), new Field("date", "Date", Type.DATE, true), new Field("demo", "DEMO record (excluded from statutory reports)", Type.BOOL, false)), "holiday")));
        out.addAll(HcmPeopleTypes.refKinds());
        out.addAll(HcmTalentTypes.refKinds());
        out.addAll(HcmRewardTypes.refKinds());
        out.addAll(HcmWave5Types.refKinds());
        return out;
    }

    @Override
    public List<RefSeed> demoReferenceData() {
        List<RefSeed> out = new java.util.ArrayList<>(List.of(new RefSeed(LEAVE_TYPE, "ANNUAL", Map.of("name", "Annual leave (demo entitlement, set your own policy)", "annualDays", 18L, "demo", true)),
                new RefSeed(LEAVE_TYPE, "SICK", Map.of("name", "Sick leave (demo entitlement, set your own policy)", "annualDays", 8L, "demo", true)),
                new RefSeed(LEAVE_TYPE, "UNPAID", Map.of("name", "Unpaid leave (demo, no limit)", "demo", true))));
        out.addAll(HcmPeopleTypes.demoReferenceData());
        out.addAll(HcmTalentTypes.demoReferenceData());
        out.addAll(HcmRewardTypes.demoReferenceData());
        return out;
    }
}
