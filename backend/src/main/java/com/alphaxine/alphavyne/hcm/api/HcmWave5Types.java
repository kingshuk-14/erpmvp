package com.alphaxine.alphavyne.hcm.api;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;
import static com.alphaxine.alphavyne.hcm.api.HcmPeopleTypes.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;

/**
 * Wave 5 additions: outbound requests to external services (HCM-005, 006, 011, 028), candidate nurturing messages (HCM-006), time-clock punches (HCM-021),
 * workforce demand entries (HCM-027), equity events (HCM-016), configurable country data fields (HCM-001) and the payroll STRUCTURE (HCM-024, 025: pay groups,
 * empty rule-set shells, payroll runs that cannot calculate; no statutory logic, approval A-20).
 */
final class HcmWave5Types {
    private HcmWave5Types() {}

    static List<DocType> docTypes() {
        DocType outbound = base(OUTBOUND, "Outbound request", "OUT").statuses("RECORDED").initial("RECORDED").editable()
                .field(Field.enumOf("channel", "Channel", true, "JOB_BOARD", "SOCIAL", "EMAIL", "ACCESS_CONTROL", "PROVISIONING")).field(text("subject", "Subject", true)).field(area("body", "Content handed to the service", false))
                .field(text("target", "Recipient or system", false)).field(text("relatedKind", "Related document kind", false)).field(text("relatedNumber", "Related document", false)).field(Field.enumOf("delivery", "Delivery", false, "NOT_TRANSMITTED", "SENT", "FAILED")).field(text("result", "Outcome reported by the adapter", false))
                .transition(t("retry", "Hand over again", s("RECORDED"), "RECORDED", "hcm.outbound.retry")).build();
        DocType nurture = base(NURTURE, "Candidate nurturing message", "NM").statuses("DRAFT", "APPROVED", "SENT", "CANCELLED").editable("DRAFT")
                .field(Field.ref("pool", "Talent pool", true, R_TALENT_POOL)).field(text("subject", "Subject", true)).field(area("body", "Message", true))
                .transition(t("approve", "Approve (not by the author)", s("DRAFT"), "APPROVED", "hcm.nurture.approve")).transition(t("send", "Hand over to the e-mail channel", s("APPROVED"), "SENT", "hcm.nurture.send"))
                .transition(t("cancel", "Cancel", s("DRAFT", "APPROVED"), "CANCELLED", "hcm.nurture.update")).optionalLines().build();
        DocType punch = base(PUNCH, "Time-clock punch", "PN").statuses("OPEN", "CLOSED", "CANCELLED").initial("OPEN").editable()
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(text("clockIn", "Clock in (yyyy-MM-ddTHH:mm, site-local time; blank = now)", false)).field(text("activity", "Task, project or WBS element", true))
                .field(Field.enumOf("source", "Captured by", false, "WEB", "MOBILE", "TERMINAL", "MANUAL")).field(text("clockOut", "Clock out (set by the clock-out action)", false))
                .transition(t("clockout", "Clock out", s("OPEN"), "CLOSED", "hcm.punch.clock", text("at", "Clock out time (yyyy-MM-ddTHH:mm; blank = now)", false)))
                .transition(t("cancel", "Cancel (correction)", s("OPEN", "CLOSED"), "CANCELLED", "hcm.punch.correct", text("reason", "Reason", true))).optionalLines().build();
        DocType demand = base(DEMAND, "Workforce demand", "WD").statuses("ACTIVE", "CLOSED").initial("ACTIVE").editable("ACTIVE").company("companyCode")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.doc("positionCode", "Position the demand is for", true, POSITION)).field(date("fromDate", "From", true)).field(date("toDate", "To", true))
                .field(num("headcount", "Headcount required in the period", true)).field(Field.enumOf("source", "Where the demand comes from", true, "MANUAL", "ORDERBOOK", "PROJECT", "OTHER")).field(text("reference", "Order, project or WBS reference", false)).field(text("note", "Note", false))
                .transition(t("close", "Close", s("ACTIVE"), "CLOSED", "hcm.demand.manage")).optionalLines().build();
        DocType eqevent = base(EQEVENT, "Equity event", "QE").statuses("RECORDED").initial("RECORDED").editable()
                .field(Field.doc("award", "Equity award", true, EQUITY)).field(Field.enumOf("eventType", "Event", true, "EXERCISE", "CANCEL")).field(date("eventDate", "Date", true)).field(num("units", "Units", true)).field(text("note", "Note", false)).optionalLines().build();
        DocType payrun = base(PAYRUN, "Payroll run (structure only)", "PR").statuses("DRAFT", "CALCULATED", "APPROVED", "POSTED", "CANCELLED").initial("DRAFT").editable("DRAFT")
                .field(Field.ref("payGroup", "Pay group", true, R_PAY_GROUP)).field(date("periodStart", "Period start", true)).field(date("periodEnd", "Period end", true)).field(Field.enumOf("runType", "Run type", true, "REGULAR", "OFF_CYCLE", "RETROACTIVE"))
                .field(date("retroFrom", "Recalculate from (retroactive runs)", false)).field(text("fiDocument", "Finance document (set by the posting)", false))
                .transition(t("calculate", "Calculate (needs a signed-off payroll engine)", s("DRAFT"), "CALCULATED", "hcm.payrun.calculate")).transition(t("approve", "Approve results", s("CALCULATED"), "APPROVED", "hcm.payrun.approve"))
                .transition(t("post", "Post to Finance", s("APPROVED"), "POSTED", "hcm.payrun.post")).transition(t("cancel", "Cancel", s("DRAFT", "CALCULATED", "APPROVED"), "CANCELLED", "hcm.payrun.calculate")).optionalLines().build();
        return List.of(outbound, nurture, punch, demand, eqevent, payrun);
    }

    static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, R_COUNTRY_FIELD, "Country-specific employee data fields (definitions are yours; none are shipped, A-23)", List.of(text("country", "Country (ISO code, as in the employee's country of work)", true), text("key", "Field key (letters, digits, underscore)", true),
                        text("label", "Label", true), bool("required", "Required"), text("pattern", "Allowed format as a regular expression (blank = any)", false), num("maxLength", "Longest value (blank = 100)", false), bool("confidential", "Visible to HR and the person only"),
                        num("minLength", "Shortest value (blank = no minimum; HCM-011)", false), text("allowedValues", "Allowed values, comma separated (blank = any; HCM-011)", false), text("hint", "Help text shown with the field", false)), "countryfield"),
                new RefKind(MODULE, R_PAY_GROUP, "Pay groups (STRUCTURE ONLY: payroll is not built, A-20)", List.of(text("name", "Name", true), text("country", "Country (ISO code)", true), new Field("currency", "Currency", Type.CURRENCY, true), new Field("companyCode", "Company code", Type.COMPANY, true),
                        Field.enumOf("frequency", "Pay frequency", true, "MONTHLY", "SEMI_MONTHLY", "BIWEEKLY", "WEEKLY")), "paygroup"),
                new RefKind(MODULE, R_PAY_RULESET, "Payroll rule sets (EMPTY SHELLS: the statutory content must come from a signed-off specification, A-20)", List.of(text("name", "Name", true), text("country", "Country (ISO code)", true), text("version", "Version of the specification", true),
                        date("effectiveFrom", "Effective from", true), Field.enumOf("kind", "Rule family", true, "STATUTORY", "PAY_SCALE", "UNION_AGREEMENT", "COMPANY_POLICY"), text("specificationRef", "Reference to the signed-off specification document", false),
                        text("signedOffBy", "Signed off by (qualified professional)", false), date("signedOffOn", "Signed off on", false)), "payruleset"));
    }
}
