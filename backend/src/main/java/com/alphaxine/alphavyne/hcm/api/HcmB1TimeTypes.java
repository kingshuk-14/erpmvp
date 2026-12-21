package com.alphaxine.alphavyne.hcm.api;

import static com.alphaxine.alphavyne.hcm.api.HcmB1Kinds.*;
import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;
import static com.alphaxine.alphavyne.hcm.api.HcmPeopleTypes.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import java.util.List;

/** Wave B1 time and attendance: daily attendance (HCM-050), regularisation, work-from-home and on-duty requests, compensatory time (HCM-040). Policy values (late time, hours earning a day) are configuration, never built in (A-21). */
final class HcmB1TimeTypes {
    private HcmB1TimeTypes() {}

    static final String[] MODES = {"OFFICE", "WFH", "ON_DUTY", "CLIENT_SITE"};

    static List<DocType> docTypes() {
        DocType att = base(ATTENDANCE, "Attendance", "AT").statuses("RECORDED").initial("RECORDED").editable("RECORDED")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(date("date", "Date", true)).field(text("clockIn", "Clock in (HH:mm)", false)).field(text("clockOut", "Clock out (HH:mm)", false))
                .field(Field.enumOf("mode", "Where", true, MODES)).field(text("source", "Source (MANUAL, IMPORT, REGULARISED; set by the system)", false)).field(bool("lateMark", "Late mark (set by the system from hcm.attendance.late_after)"))
                .field(num("minutes", "Minutes worked (set by the system)", false)).build();
        DocType reg = base(ATTREG, "Attendance request (regularisation, work from home, on duty)", "AR").statuses("SUBMITTED", "APPROVED", "REJECTED", "CANCELLED").initial("SUBMITTED").editable("SUBMITTED")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(date("date", "Date", true)).field(Field.enumOf("requestType", "Request", true, "REGULARISE", "WFH", "ON_DUTY"))
                .field(text("clockIn", "Clock in (HH:mm)", false)).field(text("clockOut", "Clock out (HH:mm)", false)).field(text("reason", "Reason", true)).field(text("decisionNote", "Decision note", false))
                .transition(t("approve", "Approve (writes the attendance record)", s("SUBMITTED"), "APPROVED", "hcm.attreg.approve"))
                .transition(t("reject", "Reject", s("SUBMITTED"), "REJECTED", "hcm.attreg.approve", text("reason", "Reason", true)))
                .transition(t("cancel", "Withdraw", s("SUBMITTED"), "CANCELLED", "hcm.attreg.create")).build();
        DocType off = base(COMPOFF, "Compensatory time claim", "CO").statuses("SUBMITTED", "APPROVED", "REJECTED", "CANCELLED").initial("SUBMITTED").editable("SUBMITTED")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(date("workDate", "Date worked (a day off or holiday)", true)).field(num("hours", "Hours worked", true)).field(text("reason", "What was worked on", true))
                .field(text("days", "Days earned (set when approved from the configured hours)", false)).field(text("adjustment", "Leave adjustment created (set by the system)", false)).field(date("expiresOn", "Use by (information; hcm.compoff.expiry_days)", false))
                .transition(t("approve", "Approve (credits the configured leave type)", s("SUBMITTED"), "APPROVED", "hcm.compoff.approve"))
                .transition(t("reject", "Reject", s("SUBMITTED"), "REJECTED", "hcm.compoff.approve", text("reason", "Reason", true)))
                .transition(t("cancel", "Withdraw", s("SUBMITTED"), "CANCELLED", "hcm.compoff.create")).build();
        return List.of(att, reg, off);
    }
}
