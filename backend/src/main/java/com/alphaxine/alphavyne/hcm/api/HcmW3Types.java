package com.alphaxine.alphavyne.hcm.api;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;
import static com.alphaxine.alphavyne.hcm.api.HcmPeopleTypes.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;

/** Gap wave 3 HCM document kinds: nurturing campaigns (HCM-062). Policy values (gap between messages) are configuration; no wording ships. */
public final class HcmW3Types {
    private HcmW3Types() {}

    public static final String NURTURECAMP = "NURTURECAMP", HRLETTER = "HRLETTER", R_LETTER_TEMPLATE = "LETTER_TEMPLATE";

    static List<RefKind> refKinds() {
        return List.of(new RefKind(MODULE, R_LETTER_TEMPLATE, "HR letter templates (HCM-017, HCM-071): text with {merge fields}. Allowed fields: name, employeeNumber, position, department, costCentre, companyCode, employmentType, joiningDate, lastDay, manager, today, signatory. None shipped: the wording is the company's (A-2283)",
                List.of(text("name", "Name", true), Field.enumOf("letterType", "Letter type", true, "APPOINTMENT", "CONFIRMATION", "INCREMENT", "EXPERIENCE", "RELIEVING", "OTHER"), text("subject", "Subject", true), area("body", "Text. {name} {employeeNumber} {position} {department} {costCentre} {companyCode} {employmentType} {joiningDate} {lastDay} {manager} {today} {signatory}", true)), "lettertemplate"));
    }

    static List<DocType> docTypes() {
        DocType camp = base(NURTURECAMP, "Candidate nurturing campaign", "NC").statuses("DRAFT", "APPROVED", "RUNNING", "CLOSED", "CANCELLED").editable("DRAFT")
                .field(text("name", "Campaign name", true)).field(Field.ref("pool", "Talent pool", true, R_TALENT_POOL)).field(date("startDate", "First day (step days count from here)", true)).field(text("author", "Author (set by the system)", false)).field(text("approvedBy", "Approved by (set by the system)", false))
                .line(num("dayOffset", "Send this many days after the first day", true)).line(text("subject", "Subject", true)).line(area("body", "Message. {name} = candidate name, {optout} = the opt-out link", true))
                .transition(t("approve", "Approve (not by the author)", s("DRAFT"), "APPROVED", "hcm.nurturecamp.approve")).transition(t("start", "Start (steps are sent by the daily job)", s("APPROVED"), "RUNNING", "hcm.nurturecamp.run"))
                .transition(t("close", "Close", s("RUNNING"), "CLOSED", "hcm.nurturecamp.run")).transition(t("cancel", "Cancel", s("DRAFT", "APPROVED"), "CANCELLED", "hcm.nurturecamp.update")).build();
        DocType letter = base(HRLETTER, "HR letter", "HL").statuses("DRAFT", "ISSUED", "CANCELLED").editable("DRAFT")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(Field.ref("template", "Letter template", true, R_LETTER_TEMPLATE)).field(text("signatory", "Signed by (name and title, typed; {signatory} in the template)", false))
                .field(text("subject", "Subject (set from the template)", false)).field(area("body", "Letter text (set from the template and the employee record; edit before issuing)", false)).field(date("issuedOn", "Issued on (set when issued)", false)).field(text("issuedBy", "Issued by (set by the system)", false))
                .transition(t("issue", "Issue (locks the text)", s("DRAFT"), "ISSUED", "hcm.hrletter.issue")).transition(t("cancel", "Cancel", s("DRAFT", "ISSUED"), "CANCELLED", "hcm.hrletter.issue", text("reason", "Reason", true))).build();
        return List.of(camp, letter);
    }
}
