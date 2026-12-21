package com.alphaxine.alphavyne.hcm.api;

import static com.alphaxine.alphavyne.hcm.api.HcmB1Kinds.*;
import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;
import static com.alphaxine.alphavyne.hcm.api.HcmPeopleTypes.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider.RefSeed;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import java.util.Map;

/**
 * Wave B1 organisation and employee master: organisation unit tree and its history (HCM-026, 030), scheduled (effective-dated) employee changes (HCM-002), matrix and dotted-line reporting (HCM-028),
 * concurrent assignments (HCM-009), typed contacts and dependants (HCM-014, 015), the job catalogue (HCM-006), custom employee fields (HCM-023), HR partner scope (HCM-024), work schedules (HCM-039)
 * and accrual rules (HCM-033). Nothing statutory ships: every list below is empty until the company enters its own.
 */
final class HcmB1OrgTypes {
    private HcmB1OrgTypes() {}

    static final String[] CHANGE_TYPES = {"TRANSFER", "PROMOTION", "MANAGER_CHANGE", "POSITION_CHANGE", "OTHER"};

    static List<DocType> docTypes() {
        DocType unit = base(ORGUNIT, "Organisation unit", "OU").statuses("ACTIVE", "INACTIVE").initial("ACTIVE").editable("ACTIVE").company("companyCode")
                .field(text("name", "Name", true)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.enumOf("unitType", "Level", true, "DIVISION", "PRACTICE", "DEPARTMENT", "TEAM", "OTHER"))
                .field(Field.doc("parent", "Part of (parent unit; blank = top level)", false, ORGUNIT)).field(Field.doc("head", "Head of the unit", false, EMPLOYEE)).field(text("costCentre", "Cost centre usually used by the unit's people (information)", false))
                .transition(t("deactivate", "Close the unit (no active people or sub-units may remain)", s("ACTIVE"), "INACTIVE", "hcm.orgunit.manage", text("reason", "Reason", false)))
                .transition(t("reactivate", "Reopen", s("INACTIVE"), "ACTIVE", "hcm.orgunit.manage")).build();
        DocType hist = base(ORGHISTORY, "Organisation history entry", "OH").statuses("RECORDED").initial("RECORDED").editable()
                .field(Field.enumOf("objectKind", "Object", true, "ORGUNIT", "POSITION")).field(text("objectNumber", "Number", true)).field(date("effectiveDate", "Effective from", true))
                .field(Field.enumOf("changeType", "Change", true, "CREATED", "CHANGED", "CLOSED", "REOPENED")).field(text("summary", "What it looked like from this date (written by the system)", false)).build();
        DocType change = base(EMPCHANGE, "Scheduled employee change", "EC").statuses("SCHEDULED", "APPLIED", "CANCELLED", "FAILED").initial("SCHEDULED").editable("SCHEDULED")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(date("effectiveDate", "Effective date (the daily job applies it on or after this date)", true)).field(Field.enumOf("changeType", "Type of change", true, CHANGE_TYPES))
                .field(Field.doc("positionCode", "New position", false, POSITION)).field(text("position", "New position title", false)).field(text("costCentre", "New cost centre", false)).field(text("grade", "New grade", false))
                .field(Field.doc("manager", "New manager", false, EMPLOYEE)).field(Field.doc("orgUnit", "New organisation unit", false, ORGUNIT)).field(Field.ref("jobCode", "New job code", false, R_JOB)).field(text("reason", "Reason", false))
                .field(text("result", "Outcome of the run that applied it (set by the system)", false))
                .transition(t("apply", "Apply now (not before the effective date)", s("SCHEDULED"), "APPLIED", "hcm.empchange.apply"))
                .transition(t("cancel", "Cancel", s("SCHEDULED", "FAILED"), "CANCELLED", "hcm.empchange.update")).build();
        DocType line = base(REPORTLINE, "Matrix reporting line", "RL").statuses("ACTIVE", "ENDED").initial("ACTIVE").editable("ACTIVE")
                .field(Field.doc("employee", "Employee who reports (also)", true, EMPLOYEE)).field(Field.doc("manager", "Dotted-line or project manager", true, EMPLOYEE)).field(Field.enumOf("relation", "Relation", true, "DOTTED", "PROJECT", "FUNCTIONAL"))
                .field(text("project", "Project (PJ-nnn) for a project manager line", false)).field(date("fromDate", "From", true)).field(date("toDate", "Until (blank = open)", false))
                .field(bool("approvesLeave", "This manager also decides leave (needs hcm.matrix.enabled)")).field(bool("approvesTimesheet", "This manager also decides timesheets")).field(text("note", "Note", false))
                .transition(t("end", "End the line", s("ACTIVE"), "ENDED", "hcm.reportline.manage", date("endDate", "Ends on", true))).build();
        DocType assign = base(ASSIGNMENT, "Concurrent assignment", "AS").statuses("ACTIVE", "ENDED").initial("ACTIVE").editable("ACTIVE")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(Field.enumOf("assignmentType", "Type", true, "CONCURRENT", "SECONDMENT")).field(new Field("companyCode", "Company code of the second assignment", Type.COMPANY, true))
                .field(text("costCentre", "Cost centre", true)).field(text("position", "Position", true)).field(Field.doc("manager", "Manager in the second assignment", false, EMPLOYEE))
                .field(num("fractionPct", "Share of the person's time in this assignment, 1 to 99 (the main employment keeps the rest)", true)).field(date("fromDate", "From", true)).field(date("toDate", "Until (blank = open)", false))
                .transition(t("end", "End the assignment", s("ACTIVE"), "ENDED", "hcm.assignment.manage", date("endDate", "Ends on", true))).build();
        DocType contact = base(EMPCONTACT, "Contact or address", "CT").statuses("ACTIVE", "ARCHIVED").initial("ACTIVE").editable("ACTIVE")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(Field.enumOf("contactType", "Type", true, "PERMANENT_ADDRESS", "CURRENT_ADDRESS", "EMERGENCY_CONTACT", "OTHER_PHONE"))
                .field(text("contactName", "Name (for a contact person)", false)).field(text("relationship", "Relationship", false)).field(text("phone", "Phone", false)).field(area("address", "Address", false)).field(bool("primary", "Primary of its type"))
                .transition(t("archive", "Archive", s("ACTIVE"), "ARCHIVED", "hcm.empcontact.update")).build();
        DocType dep = base(DEPENDANT, "Dependant (personal data of a third party)", "DP").statuses("ACTIVE", "ARCHIVED").initial("ACTIVE").editable("ACTIVE")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(text("name", "Name", true)).field(Field.enumOf("relationship", "Relationship", true, "SPOUSE", "CHILD", "PARENT", "OTHER")).field(date("dateOfBirth", "Date of birth", false))
                .field(text("note", "Note (no identity numbers)", false))
                .transition(t("archive", "Archive", s("ACTIVE"), "ARCHIVED", "hcm.dependant.update")).build();
        return List.of(unit, hist, change, line, assign, contact, dep);
    }

    static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, R_JOB, "Job catalogue: job code, family, level and band (HCM-006). Empty until you enter your own", List.of(text("name", "Job title", true), text("jobFamily", "Job family", false), num("level", "Level (1 = lowest)", false),
                        text("band", "Band or designation", false), text("role", "Role description (short)", false), Field.ref("payGrade", "Pay grade this job maps to", false, R_PAY_GRADE), text("billingRole", "Billing role (as on the rate card)", false), bool("demo", "DEMO record")), "job"),
                new RefKind(MODULE, R_CUSTOM_FIELD, "Custom employee fields (HCM-023, A-1202): typed, declared, with their own read level. Switch hcm.custom_fields.enabled to enforce them", List.of(text("key", "Key (letters, digits, underscore)", true), text("label", "Label", true),
                        Field.enumOf("fieldType", "Type", true, "TEXT", "NUMBER", "DATE", "CHOICE", "YES_NO"), text("options", "Choices, comma-separated (type CHOICE)", false), bool("required", "Required"), text("pattern", "Allowed format as a regular expression (type TEXT)", false),
                        Field.enumOf("readLevel", "Who may read it", true, "HR_ONLY", "SELF_AND_HR", "MANAGER_AND_HR"), bool("demo", "DEMO record")), "customfield"),
                new RefKind(MODULE, R_HR_PARTNER, "HR partner scope (HCM-024): the login sees the people of a department, organisation unit, cost centre or company code, and optionally their skip-level managers. Switch hcm.scope.partner_enabled", List.of(text("login", "Login name of the HR partner", true),
                        Field.enumOf("scopeType", "Scope", true, "ORGUNIT", "COSTCENTRE", "DEPARTMENT", "COMPANY"), text("scopeValue", "Unit number, cost centre, department or company code", true), bool("includeSubUnits", "Include sub-units (organisation unit scope)"), bool("skipLevel", "Also see people two levels down from the managers in the scope")), "hrpartner"),
                new RefKind(MODULE, R_WORK_SCHEDULE, "Work schedules (HCM-039): working weekdays and alternate Saturdays. None shipped: Monday to Friday applies until a schedule is assigned and hcm.schedule.enabled is on (A-21)", List.of(text("name", "Name", true),
                        text("weekdays", "Working weekdays, comma-separated: MON,TUE,WED,THU,FRI", true), text("saturdays", "Working Saturdays of the month, comma-separated numbers 1-5 (for example 1,3); blank = none", false), bool("demo", "DEMO record")), "workschedule"),
                new RefKind(MODULE, R_ACCRUAL_RULE, "Leave accrual rules (HCM-033): days per year by tenure and grade for a leave type; the first matching rule wins. Entitlements are policy (A-21): none shipped", List.of(Field.ref("leaveType", "Leave type", true, LEAVE_TYPE),
                        num("minTenureMonths", "Applies from this many months of service (0 = from joining)", true), num("maxTenureMonths", "Up to this many months (blank = no upper limit)", false), text("grade", "Grade it applies to (blank = every grade)", false), num("annualDays", "Days per year", true),
                        num("waitingMonths", "Months after joining before any of it is available (0 = none)", false), bool("demo", "DEMO record")), "accrualrule"));
    }

    static List<RefSeed> demoReferenceData() {
        return List.of(new RefSeed(R_JOB, "DEMO-CONSULTANT", Map.of("name", "Consultant (demo)", "jobFamily", "Delivery", "level", 2L, "band", "B2", "demo", true)),
                new RefSeed(R_JOB, "DEMO-SR-CONSULTANT", Map.of("name", "Senior consultant (demo)", "jobFamily", "Delivery", "level", 3L, "band", "B3", "demo", true)));
    }
}
