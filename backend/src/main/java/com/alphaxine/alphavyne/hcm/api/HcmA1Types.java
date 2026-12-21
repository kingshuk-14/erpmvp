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

/**
 * Wave A1 (people and platform) document types and configuration kinds: leave balance adjustments and opening balances (HCM-035), resignation with notice and last working day (HCM-067, 124),
 * exit clearance templates (HCM-068), skills register (HCM-084), activity types (HCM-047). Nothing here carries a statutory value: notice periods, probation lengths, leave entitlements and
 * clearance lists are configuration the customer supplies; the demo seed is labelled demo.
 */
final class HcmA1Types {
    private HcmA1Types() {}

    static final String[] ADJ_KINDS = {"OPENING_BALANCE", "TAKEN_BEFORE", "GRANT", "CORRECTION_ADD", "CORRECTION_SUBTRACT", "ENCASHMENT"};
    static final String[] AREAS = {"IT", "FINANCE", "ADMIN", "HR", "MANAGER", "PROJECT", "OTHER"};
    static final String P_ADJ_APPLY = "hcm.leaveadjustment.apply", P_RES_SUBMIT = "hcm.resignation.submit", P_RES_DECIDE = "hcm.resignation.decide", P_RES_HR = "hcm.resignation.hr";

    static List<DocType> docTypes() {
        DocType adj = base(LEAVE_ADJUSTMENT, "Leave balance adjustment", "LA").statuses("DRAFT", "APPLIED", "CANCELLED").editable("DRAFT")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(Field.ref("leaveType", "Leave type", true, LEAVE_TYPE)).field(num("year", "Calendar year the adjustment counts in", true))
                .field(Field.enumOf("adjustmentType", "Type: OPENING_BALANCE (balance brought in at cut-over, adds), TAKEN_BEFORE (leave already taken before go-live, subtracts), GRANT (adds), CORRECTION_ADD, CORRECTION_SUBTRACT, ENCASHMENT (subtracts)", true, ADJ_KINDS))
                .field(new Field("days", "Days (positive, in half-day steps: 0.5, 1, 2.5)", Type.QTY, true)).field(text("reason", "Reason or source document (required)", true))
                .transition(t("apply", "Apply to the balance (not to your own balance)", s("DRAFT"), "APPLIED", P_ADJ_APPLY))
                .transition(t("reverse", "Reverse (removes it from the balance)", s("APPLIED"), "CANCELLED", P_ADJ_APPLY, text("reason", "Reason", true)))
                .transition(t("cancel", "Cancel the draft", s("DRAFT"), "CANCELLED", "hcm.leave_adjustment.update")).build();
        DocType res = base(RESIGNATION, "Resignation", "RS").statuses("DRAFT", "SUBMITTED", "MANAGER_APPROVED", "APPROVED", "REJECTED", "WITHDRAWN", "COMPLETED").editable("DRAFT")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(date("submittedOn", "Date of resignation", true)).field(date("requestedLastDay", "Last working day you ask for (blank = the end of the notice period)", false))
                .field(text("reason", "Reason (optional)", false)).field(num("noticeDays", "Notice period in days (set from the employee record or the default; shown, not edited)", false)).field(date("earliestLastDay", "End of the notice period (set by the system)", false))
                .field(date("approvedLastDay", "Approved last working day (set on approval)", false)).field(bool("buyout", "Notice shortfall waived or bought out (HR decides)")).field(text("hrNote", "HR note", false))
                .transition(t("submit", "Submit", s("DRAFT"), "SUBMITTED", P_RES_SUBMIT))
                .transition(t("approve", "Manager: approve and propose the last working day", s("SUBMITTED"), "MANAGER_APPROVED", P_RES_DECIDE, date("lastDay", "Proposed last working day", true)))
                .transition(t("reject", "Reject", s("SUBMITTED", "MANAGER_APPROVED"), "REJECTED", P_RES_DECIDE, text("reason", "Reason", true)))
                .transition(t("hrapprove", "HR: confirm the last working day and open the exit clearance", s("MANAGER_APPROVED"), "APPROVED", P_RES_HR, date("lastDay", "Approved last working day", true), bool("buyout", "Notice shortfall waived or bought out")))
                .transition(t("withdraw", "Withdraw", s("DRAFT", "SUBMITTED", "MANAGER_APPROVED"), "WITHDRAWN", P_RES_SUBMIT))
                .transition(t("complete", "HR: complete (ends employment; all mandatory clearance tasks must be done)", s("APPROVED"), "COMPLETED", P_RES_HR)).build();
        DocType skill = base(EMPSKILL, "Employee skill", "SK").statuses("ACTIVE", "ARCHIVED").initial("ACTIVE").editable("ACTIVE")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(Field.ref("skill", "Skill", true, R_SKILL)).field(num("level", "Level 1 (basic) to 5 (expert)", true)).field(new Field("yearsExperience", "Years of experience", Type.QTY, false))
                .field(Field.enumOf("source", "Where the entry comes from", true, "SELF", "MANAGER", "CERTIFICATE", "ASSESSED")).field(text("certification", "Certification name (if any)", false)).field(date("certExpiry", "Certification valid until", false))
                .field(bool("verified", "Verified by the manager or HR"))
                .transition(t("archive", "Archive", s("ACTIVE"), "ARCHIVED", "hcm.empskill.archive")).build();
        return List.of(adj, res, skill);
    }

    static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, R_CLEARANCE_TASK, "Exit clearance task templates (generated for each approved resignation). Empty until you enter your own list: IT access, assets, finance dues, knowledge transfer...",
                        List.of(text("name", "Task", true), Field.enumOf("area", "Area", true, AREAS), text("assignee", "Login name that does it (blank = the fallback assignee)", false), num("offsetDays", "Due, days after the last working day (negative = before)", true), bool("mandatory", "Must be done before the resignation can be completed")), "clearancetask"),
                new RefKind(MODULE, R_SKILL, "Skills (the vocabulary of the skills register)", List.of(text("name", "Skill", true), text("category", "Category (language, cloud, SAP module...)", false), bool("demo", "DEMO record")), "skill"),
                new RefKind(MODULE, R_ACTIVITY_TYPE, "Timesheet activity types (billable work, internal, bench, training...)", List.of(text("name", "Activity type", true), bool("billable", "Billable by default"), bool("demo", "DEMO record")), "activitytype"),
                new RefKind(MODULE, R_REPORT_DEF, "Saved HR report definitions (ad hoc employee list: chosen columns and filters)", List.of(text("name", "Report name", true), text("columns", "Columns, comma-separated field names (see the report designer for the list)", true),
                        text("status", "Employee status filter (ACTIVE, TERMINATED or blank)", false), text("costCentre", "Cost centre filter (blank = all)", false), text("employmentType", "Employment type filter (blank = all)", false)), "reportdef"));
    }

    static List<RefSeed> demoReferenceData() {
        return List.of(new RefSeed(R_ACTIVITY_TYPE, "DEMO-BILLABLE", Map.of("name", "Billable delivery (demo)", "billable", true, "demo", true)),
                new RefSeed(R_ACTIVITY_TYPE, "DEMO-INTERNAL", Map.of("name", "Internal work (demo)", "billable", false, "demo", true)),
                new RefSeed(R_ACTIVITY_TYPE, "DEMO-BENCH", Map.of("name", "Bench, learning (demo)", "billable", false, "demo", true)),
                new RefSeed(R_SKILL, "DEMO-JAVA", Map.of("name", "Java (demo)", "category", "Programming", "demo", true)),
                new RefSeed(R_SKILL, "DEMO-SAP-FI", Map.of("name", "SAP Finance (demo)", "category", "SAP", "demo", true)));
    }
}
