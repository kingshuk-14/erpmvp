package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.HcmFix.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.hcm.api.PayrollEngine;
import com.alphaxine.alphavyne.hcm.internal.service.PayrollService;
import com.alphaxine.alphavyne.hcm.internal.service.PdfText;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave 5 HCM: multi-condition rules, country data fields, outbound hand-offs, nurturing, time-clock punches, labour hours, workforce demand, equity events, PDF letter, payroll structure. Demo data; clock fixed at 2026-11-19T09:30Z. */
class HcmWave5Test {
    @Test void rulesCombineSeveralConditionsWithAllOrAny() {
        HcmFix f = new HcmFix();
        f.ref("HR_RULE", "NOINTERN", m("name", "Interns not in Finance", "docKind", "EMPLOYEE", "event", "SAVE", "field", "department", "op", "EQ", "value", "Finance", "field2", "position", "op2", "EQ", "value2", "Intern",
                "outcome", "BLOCK", "message", "Interns cannot be placed in Finance (rule NOINTERN)."));
        f.ref("HR_RULE", "WATCH", m("name", "Watch list", "docKind", "EMPLOYEE", "event", "SAVE", "match", "ANY", "field", "department", "op", "EQ", "value", "Legal", "field2", "position", "op2", "EQ", "value2", "Director",
                "field3", "workCountry", "op3", "EQ", "value3", "ZZ", "outcome", "FLAG", "message", "Needs HR review (rule WATCH)."));
        assertThrows(PlatformException.Invalid.class, () -> f.emp("Ivy", "CC-1", null, "ivy", m("department", "Finance", "position", "Intern")), "both conditions hold");
        Doc ok = f.emp("Fin", "CC-1", null, "fin", m("department", "Finance", "position", "Staff"));
        assertNull(ok.data().get("ruleFlags"), "ALL: one condition alone does nothing");
        assertFalse(f.emp("Intern", "CC-1", null, "intern", m("department", "Sales", "position", "Intern")).data().containsKey("ruleFlags"));
        assertTrue(f.emp("Dir", "CC-1", null, "dir", m("department", "Sales", "position", "Director")).data().containsKey("ruleFlags"), "ANY: the second condition alone is enough");
        assertTrue(f.emp("Zed", "CC-1", null, "zed", m("workCountry", "ZZ")).data().containsKey("ruleFlags"), "ANY: the third condition alone is enough");
        assertFalse(f.emp("Plain", "CC-1", null, "plain", m("department", "Sales")).data().containsKey("ruleFlags"));
    }

    @Test void countrySpecificDataFieldsAreConfigurationAndConfidentialOnesAreHidden() {
        HcmFix f = new HcmFix();
        assertThrows(PlatformException.Invalid.class, () -> f.emp("A", "CC-1", null, "a", m("countryData", "REG=1")), "no country");
        f.ref("COUNTRY_FIELD", "ZZ-REG", m("country", "ZZ", "key", "REG_NO", "label", "Registration number (demo)", "required", true, "pattern", "[A-Z]{3}[0-9]{4}", "confidential", true));
        f.ref("COUNTRY_FIELD", "ZZ-NOTE", m("country", "ZZ", "key", "NOTE", "label", "Note (demo)", "maxLength", 5L));
        assertThrows(PlatformException.Invalid.class, () -> f.emp("B", "CC-1", null, "b", m("workCountry", "ZZ")), "required field missing");
        assertThrows(PlatformException.Invalid.class, () -> f.emp("C", "CC-1", null, "c", m("workCountry", "ZZ", "countryData", "REG_NO=abc")), "format");
        assertThrows(PlatformException.Invalid.class, () -> f.emp("D", "CC-1", null, "d", m("workCountry", "ZZ", "countryData", "REG_NO=ABC1234\nOTHER=x")), "undefined key");
        assertThrows(PlatformException.Invalid.class, () -> f.emp("E", "CC-1", null, "e", m("workCountry", "ZZ", "countryData", "REG_NO=ABC1234\nNOTE=toolong")), "too long");
        assertThrows(PlatformException.Invalid.class, () -> f.emp("F", "CC-1", null, "f", m("workCountry", "ZZ", "countryData", "REG_NO=ABC1234\nREG_NO=ABC1235")), "twice");
        Doc e = f.emp("Zoe", "CC-1", null, "zoe", m("workCountry", "ZZ", "countryData", "REG_NO=ABC1234\nNOTE=ok"));
        assertEquals("ABC1234", ((Map<?, ?>) e.data().get("countryAttributes")).get("REG_NO"));
        Principal stranger = f.only("stranger", "hcm.employee.read", "hcm.module.access");
        Doc seen = f.e.scope.redact(stranger, e);
        assertFalse(Data.str(seen.data(), "countryData").contains("REG_NO"), "confidential field hidden from others");
        assertTrue(Data.str(seen.data(), "countryData").contains("NOTE=ok"));
        assertFalse(((Map<?, ?>) seen.data().get("countryAttributes")).containsKey("REG_NO"));
        assertTrue(Data.str(f.e.scope.redact(f.user("zoe"), e).data(), "countryData").contains("REG_NO"), "the person sees their own");
        assertTrue(Data.str(f.e.scope.redact(f.e.user, e).data(), "countryData").contains("REG_NO"), "HR sees it");
        assertThrows(PlatformException.Invalid.class, () -> f.emp("G", "CC-1", null, "g", m("workCountry", "QQ", "countryData", "X=1")), "a country with no definitions takes none");
    }

    @Test void nurturingNeedsConsentAndASecondApproverAndEveryHandOffIsRecorded() {
        HcmFix f = new HcmFix();
        f.ref("TALENT_POOL", "ENG", m("name", "Engineers (test)", "scope", "CANDIDATES"));
        f.doc("CANDIDATE", m("name", "Yes (demo)", "email", "yes@example.invalid", "source", "OTHER", "pool", "ENG", "nurtureConsent", true));
        f.doc("CANDIDATE", m("name", "No (demo)", "email", "no@example.invalid", "source", "OTHER", "pool", "ENG"));
        f.doc("CANDIDATE", m("name", "Out (demo)", "email", "out@example.invalid", "source", "OTHER", "pool", "ENG", "nurtureConsent", true, "nurtureOptOut", true));
        assertThrows(PlatformException.Invalid.class, () -> f.doc("NURTURE", m("pool", "NOPE", "subject", "Hi", "body", "Hello")), "unknown pool");
        Doc msg = f.doc("NURTURE", m("pool", "ENG", "subject", "News", "body", "Hello {name}"));
        assertThrows(PlatformException.Forbidden.class, () -> f.act("NURTURE", msg, "approve", f.e.user), "the author cannot approve");
        Doc approved = f.act("NURTURE", msg, "approve", f.e.approver);
        Doc sent = f.act("NURTURE", approved, "send", f.e.user);
        assertEquals("SENT", sent.status());
        assertEquals(1L, Data.lng(sent.data(), "recipients"));
        assertEquals(1L, Data.lng(sent.data(), "skippedNoConsent"));
        assertEquals(1L, Data.lng(sent.data(), "skippedOptOut"));
        assertEquals(0L, Data.lng(sent.data(), "transmitted"), "the stub adapter transmits nothing");
        List<Doc> out = f.all("OUTBOUND");
        assertEquals(1, out.size());
        assertEquals("NOT_TRANSMITTED", Data.str(out.get(0).data(), "delivery"));
        assertEquals("yes@example.invalid", Data.str(out.get(0).data(), "target"));
        assertTrue(Data.str(out.get(0).data(), "body").startsWith("Hello Yes"), "placeholder replaced");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("hcm", "OUTBOUND", m("channel", "EMAIL", "subject", "x"), null), "only the system writes outbound requests");
        Doc again = f.act("OUTBOUND", out.get(0), "retry", f.e.user);
        assertEquals("NOT_TRANSMITTED", Data.str(again.data(), "delivery"));
    }

    @Test void jobBoardAndSocialPostingsAreRecordedAsOutboundRequests() {
        HcmFix f = new HcmFix();
        Doc boss = f.emp("Hiring manager", "CC-1", null, "hm", m());
        Doc req = f.doc("REQUISITION", m("title", "Analyst", "companyCode", "1000", "costCentre", "CC-1", "openings", 1L, "hiringManager", boss.number(), "employmentType", "PERMANENT", "publicDescription", "Analyse things (public text)."));
        f.act("REQUISITION", req, "submit", f.e.user);
        f.act("REQUISITION", req, "approve", f.e.approver);
        Doc open = f.act("REQUISITION", f.get("REQUISITION", req.number()), "post", m("jobBoard", true, "social", true, "careerSite", true), f.e.user);
        assertTrue(Data.str(open.data(), "externalPublishing").startsWith("NOT_TRANSMITTED"));
        assertTrue(Data.str(open.data(), "externalPublishing").contains("JOB_BOARD"));
        List<Doc> out = f.all("OUTBOUND");
        assertEquals(2, out.size(), "one request per external channel; the career site is hosted");
        assertTrue(out.stream().allMatch(o -> Data.str(o.data(), "body").contains("Analyse things")));
        assertTrue(out.stream().allMatch(o -> req.number().equals(Data.str(o.data(), "relatedNumber"))));
    }

    @Test void onboardingEquipmentAndAccessTasksAreHandedToProvisioningAndCareerSiteFunnelCountsApplications() {
        HcmFix f = new HcmFix();
        f.ref("ONBOARDING_TASK", "LAPTOP", m("name", "Prepare laptop (test)", "phase", "PRE_BOARDING", "offsetDays", -2L, "owner", "FIXED", "assignee", "itdesk", "kind", "EQUIPMENT", "mandatory", true));
        f.ref("ONBOARDING_TASK", "CHECK30", m("name", "30-day check-in (test)", "phase", "DAY_30", "offsetDays", 30L, "owner", "FIXED", "assignee", "hr", "kind", "CHECKIN", "mandatory", false));
        Doc hire = f.emp("New hire", "CC-1", null, "nh", m("joiningDate", "2026-12-01"));
        f.doc("ONBOARDING", m("employee", hire.number()));
        List<Doc> out = f.all("OUTBOUND");
        assertEquals(1, out.size(), "only the equipment task is handed over; the check-in is not");
        assertEquals("PROVISIONING", Data.str(out.get(0).data(), "channel"));
        assertEquals("NOT_TRANSMITTED", Data.str(out.get(0).data(), "delivery"));
        assertEquals(2, f.all("TASK").size(), "the tasks themselves are always created");
        // funnel of a career site
        Doc site = f.doc("CAREERSITE", m("name", "Careers (demo)", "slug", "demo-careers", "companyCode", "1000", "headline", "Join", "privacyNotice", "We keep your data to process the application.", "consentText", "I agree to the processing."),
                List.of(m("type", "JOBS", "title", "Open roles")));
        var funnel = f.e.recruiting.careerSiteFunnel(site.number());
        assertEquals(0L, funnel.get("applications"));
        assertThrows(PlatformException.NotFound.class, () -> f.e.recruiting.careerSiteFunnel("NOPE"));
    }

    @Test void siteAccessChangesAndEndedContractsGoToTheAccessControlChannel() {
        HcmFix f = new HcmFix();
        Doc c = f.emp("Contractor", "CC-1", null, "con", m("employmentType", "CONTRACT", "contractEnd", "2026-11-10", "agency", "Agency (demo)", "siteAccess", "GRANTED"));
        List<Map<String, Object>> done = f.e.workforce.revokeExpiredAccess(f.e.user);
        assertEquals(1, done.size());
        assertEquals("REVOKED", Data.str(f.get("EMPLOYEE", c.number()).data(), "siteAccess"));
        assertEquals(1, f.all("OUTBOUND").size());
        assertEquals("ACCESS_CONTROL", Data.str(f.all("OUTBOUND").get(0).data(), "channel"));
        assertTrue(f.e.workforce.revokeExpiredAccess(f.e.user).isEmpty(), "nothing left to withdraw");
        Doc d = f.emp("Visitor", "CC-1", null, "vis", m("employmentType", "CONTRACT", "contractEnd", "2027-06-01", "agency", "Agency (demo)", "siteAccess", "NOT_REQUIRED"));
        f.edit(d, m("siteAccess", "REQUESTED"), f.e.user);
        assertEquals(2, f.all("OUTBOUND").size(), "a requested access is handed over too");
    }

    private static Doc punch(HcmFix f, Principal by, String emp, String in, String activity) {
        return f.e.engine.create("hcm", "PUNCH", m("employee", emp, "clockIn", in, "activity", activity), null, by);
    }

    @Test void clockPunchesBecomeADraftTimesheetThatFollowsTheNormalRules() {
        HcmFix f = new HcmFix();
        Doc anna = f.emp("Anna", "CC-1", null, "anna", m("grade", "G2"));
        Principal annaU = f.user("anna"), other = f.only("other", "hcm.punch.create", "hcm.punch.clock", "hcm.module.access", "hcm.employee.read", "hcm.timesheet.submit");
        assertThrows(PlatformException.Forbidden.class, () -> punch(f, other, anna.number(), "2026-11-09T09:00", "PRJ-1"), "only for yourself");
        Doc p1 = punch(f, annaU, anna.number(), "2026-11-09T09:00", "PRJ-1");
        assertEquals("OPEN", p1.status());
        assertThrows(PlatformException.Conflict.class, () -> punch(f, annaU, anna.number(), "2026-11-09T10:00", "PRJ-1"), "already clocked in");
        assertThrows(PlatformException.Invalid.class, () -> f.act("PUNCH", p1, "clockout", m("at", "2026-11-09T08:00"), annaU), "before clock in");
        assertThrows(PlatformException.Invalid.class, () -> f.act("PUNCH", p1, "clockout", m("at", "2026-12-16T08:00"), annaU), "future");
        assertThrows(PlatformException.Invalid.class, () -> f.act("PUNCH", p1, "clockout", m("at", "2026-11-10T09:00"), annaU), "longer than the daily limit");
        Doc c1 = f.act("PUNCH", p1, "clockout", m("at", "2026-11-09T17:30"), annaU);
        assertEquals(510L, Data.lng(c1.data(), "minutes"));
        Doc p2 = punch(f, annaU, anna.number(), "2026-11-10T22:00", "PRJ-2");
        f.act("PUNCH", p2, "clockout", m("at", "2026-11-11T02:30"), annaU);
        assertThrows(PlatformException.Invalid.class, () -> punch(f, annaU, anna.number(), "2026-11-09T12:00", "PRJ-1"), "inside an earlier punch");
        Doc p3 = punch(f, annaU, anna.number(), "2026-11-15T20:00", "PRJ-3");
        f.act("PUNCH", p3, "clockout", m("at", "2026-11-16T00:30"), annaU);
        assertThrows(PlatformException.Invalid.class, () -> f.e.punchClock.toTimesheet(anna.number(), "2026-11-10", annaU), "not a Monday");
        assertThrows(PlatformException.Forbidden.class, () -> f.e.punchClock.toTimesheet(anna.number(), "2026-11-09", other));
        Map<String, Object> r = f.e.punchClock.toTimesheet(anna.number(), "2026-11-09", annaU);
        assertEquals(2L, ((Number) r.get("punchesTransferred")).longValue());
        assertEquals(1, ((List<?>) r.get("skipped")).size(), "the punch that runs into the next week is left");
        Doc sheet = f.get("TIMESHEET", (String) r.get("timesheet"));
        assertEquals("DRAFT", sheet.status());
        assertEquals(3, Data.lines(sheet.data()).size(), "the night punch is split at midnight");
        assertEquals(13_000L, Data.lng(sheet.data(), "totalHoursMilli"), "8.5 + 2 + 2.5 hours");
        assertThrows(PlatformException.Invalid.class, () -> f.e.punchClock.toTimesheet(anna.number(), "2026-11-09", annaU), "nothing left to transfer");
        assertThrows(PlatformException.Conflict.class, () -> f.act("PUNCH", f.get("PUNCH", p1.number()), "cancel", m("reason", "oops"), f.e.user), "already in a timesheet");
        f.act("TIMESHEET", sheet, "submit", annaU);
        assertEquals("APPROVED", f.act("TIMESHEET", f.get("TIMESHEET", sheet.number()), "approve", f.e.user).status());
        Doc p4 = punch(f, annaU, anna.number(), "2026-11-12T08:00", "PRJ-1");
        f.act("PUNCH", p4, "clockout", m("at", "2026-11-12T09:00"), annaU);
        assertThrows(PlatformException.Conflict.class, () -> f.e.punchClock.toTimesheet(anna.number(), "2026-11-09", annaU), "the sheet is approved");
        // the labour hand-off for PS/PP: approved hours by activity, no rates
        var all = f.e.labour.approvedHours("PRJ", null, null);
        assertEquals(3, all.size());
        var prj2 = f.e.labour.approvedHours("PRJ-2", LocalDate.parse("2026-11-10"), LocalDate.parse("2026-11-11"));
        assertEquals(2, prj2.size());
        assertEquals(4_500L, prj2.stream().mapToLong(e -> e.hoursMilli()).sum());
        assertTrue(f.e.labour.approvedHours("PRJ-9", null, null).isEmpty());
    }

    @Test void workforceDemandFeedsPlanningAndTheSupplyApi() {
        HcmFix f = new HcmFix();
        Doc pos = f.doc("POSITION", m("title", "Analyst (demo)", "companyCode", "1000", "costCentre", "CC-1", "headcount", 3L));
        f.emp("Anna", "CC-1", null, "anna", m("positionCode", pos.number()));
        assertThrows(PlatformException.Invalid.class, () -> f.doc("DEMAND", m("companyCode", "2000", "positionCode", pos.number(), "fromDate", "2026-12-01", "toDate", "2027-12-31", "headcount", 5L, "source", "ORDERBOOK")), "other company");
        assertThrows(PlatformException.Invalid.class, () -> f.doc("DEMAND", m("companyCode", "1000", "positionCode", pos.number(), "fromDate", "2027-12-31", "toDate", "2026-12-01", "headcount", 5L, "source", "MANUAL")), "reversed period");
        f.doc("DEMAND", m("companyCode", "1000", "positionCode", pos.number(), "fromDate", "2026-12-01", "toDate", "2028-12-31", "headcount", 5L, "source", "ORDERBOOK", "reference", "SO-demo"));
        Doc closed = f.doc("DEMAND", m("companyCode", "1000", "positionCode", pos.number(), "fromDate", "2026-12-01", "toDate", "2028-12-31", "headcount", 9L, "source", "MANUAL"));
        f.act("DEMAND", closed, "close", f.e.user);
        @SuppressWarnings("unchecked") Map<String, Object> row = ((List<Map<String, Object>>) f.e.workforce.planning("1000").get("positions")).get(0);
        assertEquals(5L, Data.lng(row, "demandHeadcount"), "closed entries do not count");
        assertEquals(0, new java.math.BigDecimal("4").compareTo(new java.math.BigDecimal((String) row.get("demandGap"))), "demand 5, supply 1");
        var sup = f.e.workforce.supply("1000");
        assertEquals(1, sup.size());
        assertEquals(5L, sup.get(0).demandHeadcount());
        assertEquals(1L, sup.get(0).filled());
    }

    @Test void equityEventsExerciseOnlyVestedOptionsAndAreCounted() {
        HcmFix f = new HcmFix();
        Doc anna = f.emp("Anna", "CC-1", null, "anna", m());
        Doc award = f.doc("EQUITY", m("employee", anna.number(), "awardType", "OPTION", "grantDate", "2025-01-01", "units", 100L, "strikePrice", 1000L, "currency", "INR"),
                List.of(m("vestDate", "2025-12-31", "vestUnits", 40L), m("vestDate", "2026-06-30", "vestUnits", 30L), m("vestDate", "2027-06-30", "vestUnits", 30L)));
        assertThrows(PlatformException.Invalid.class, () -> f.doc("EQEVENT", m("award", award.number(), "eventType", "EXERCISE", "eventDate", "2026-11-19", "units", 80L)), "only 70 have vested");
        assertThrows(PlatformException.Invalid.class, () -> f.doc("EQEVENT", m("award", award.number(), "eventType", "EXERCISE", "eventDate", "2024-12-01", "units", 1L)), "before the grant");
        assertThrows(PlatformException.Invalid.class, () -> f.doc("EQEVENT", m("award", award.number(), "eventType", "EXERCISE", "eventDate", "2026-12-01", "units", 1L)), "future");
        Doc ev = f.doc("EQEVENT", m("award", award.number(), "eventType", "EXERCISE", "eventDate", "2026-11-19", "units", 50L));
        assertEquals(anna.number(), Data.str(ev.data(), "employee"));
        assertThrows(PlatformException.Invalid.class, () -> f.doc("EQEVENT", m("award", award.number(), "eventType", "EXERCISE", "eventDate", "2026-11-19", "units", 30L)), "only 20 left");
        f.doc("EQEVENT", m("award", award.number(), "eventType", "CANCEL", "eventDate", "2026-11-19", "units", 20L));
        var v = f.e.rewards.vesting(anna.number(), LocalDate.parse("2026-11-19")).get(0);
        assertEquals(70L, v.get("vestedUnits"));
        assertEquals(70L, v.get("exercisedOrCancelledUnits"));
        assertEquals(0L, v.get("exercisableUnits"));
        Doc rsu = f.doc("EQUITY", m("employee", anna.number(), "awardType", "RSU", "grantDate", "2025-01-01", "units", 10L), List.of(m("vestDate", "2025-12-31", "vestUnits", 10L)));
        assertThrows(PlatformException.Invalid.class, () -> f.doc("EQEVENT", m("award", rsu.number(), "eventType", "EXERCISE", "eventDate", "2026-11-19", "units", 1L)), "RSUs are not exercised");
        assertFalse(f.e.scope.visible(f.only("stranger", "hcm.eqevent.read"), ev), "private to the person and HR");
        assertTrue(f.e.scope.visible(f.user("anna"), ev));
    }

    @Test void offerLetterPdfIsAWellFormedMultiPageDocument() {
        StringBuilder body = new StringBuilder("Dear Candidate (demo), caf\u00e9 \u20ac (parentheses) back\\slash.\n");
        for (int i = 0; i < 150; i++) body.append("Line ").append(i).append(" of the placeholder letter text that is long enough to be wrapped by the writer when it passes ninety characters.\n");
        byte[] pdf = PdfText.render("Offer of employment OF-1", body.toString());
        String s = new String(pdf, StandardCharsets.ISO_8859_1);
        assertTrue(s.startsWith("%PDF-1.4"));
        assertTrue(s.trim().endsWith("%%EOF"));
        assertTrue(Integer.parseInt(s.substring(s.indexOf("/Count") + 7).split(" ")[0]) >= 3, "several pages");
        int sx = Integer.parseInt(s.substring(s.lastIndexOf("startxref") + 10).trim().split("\\s")[0]);
        assertTrue(s.substring(sx).startsWith("xref"), "startxref points at the table");
        String[] rows = s.substring(sx).split("\n");
        int n = Integer.parseInt(rows[1].split(" ")[1]);
        for (int i = 1; i < n; i++) {
            int off = Integer.parseInt(rows[2 + i].substring(0, 10));
            assertTrue(s.substring(off).startsWith(i + " 0 obj"), "object " + i + " is at its offset");
        }
        assertTrue(s.contains("caf\u00e9") || s.contains("caf\\351") || s.contains("caf"), "text present");
        assertTrue(s.contains("\\(parentheses\\)"), "parentheses escaped");
    }

    /** A stand-in engine for the TEST only: fixed placeholder amounts, no statutory content. */
    static final class FakeEngine implements PayrollEngine {
        @Override public List<ResultLine> calculate(Request r) {
            return List.of(new ResultLine("EE-1", "CC-1", "GROSS", 100_000L), new ResultLine("EE-2", "CC-1", "GROSS", 50_000L));
        }
    }

    @Test void payrollIsStructureOnlyItRefusesWithoutASignedOffEngineAndPostsThroughFinance() {
        HcmFix f = new HcmFix();
        f.ref("PAY_GROUP", "PG1", m("name", "Monthly (demo)", "country", "ZZ", "currency", "INR", "companyCode", "1000", "frequency", "MONTHLY"));
        assertThrows(PlatformException.Invalid.class, () -> f.doc("PAYRUN", m("payGroup", "NOPE", "periodStart", "2026-11-01", "periodEnd", "2026-11-30", "runType", "REGULAR")), "unknown pay group");
        Doc run = f.doc("PAYRUN", m("payGroup", "PG1", "periodStart", "2026-11-01", "periodEnd", "2026-11-30", "runType", "REGULAR"));
        assertThrows(PlatformException.Invalid.class, () -> f.doc("PAYRUN", m("payGroup", "PG1", "periodStart", "2026-11-15", "periodEnd", "2026-12-14", "runType", "REGULAR")), "overlapping regular run");
        assertThrows(PlatformException.Invalid.class, () -> f.doc("PAYRUN", m("payGroup", "PG1", "periodStart", "2026-11-01", "periodEnd", "2026-11-30", "runType", "RETROACTIVE")), "retro needs a date");
        f.doc("PAYRUN", m("payGroup", "PG1", "periodStart", "2026-11-01", "periodEnd", "2026-11-30", "runType", "OFF_CYCLE"));
        f.doc("PAYRUN", m("payGroup", "PG1", "periodStart", "2026-11-01", "periodEnd", "2026-11-30", "runType", "RETROACTIVE", "retroFrom", "2026-09-01"));
        PlatformException e = assertThrows(PlatformException.Conflict.class, () -> f.act("PAYRUN", run, "calculate", f.e.user));
        assertTrue(e.getMessage().contains("No payroll engine is installed"), e.getMessage());
        // with an engine installed the run still needs a signed-off rule set
        PayrollService withEngine = new PayrollService(f.e.hcmCore, List.of(new FakeEngine()), f.e.posting, "prod");
        assertThrows(PlatformException.Conflict.class, () -> withEngine.act(run, "calculate", Map.of(), f.e.user), "no signed-off rule set");
        f.ref("PAY_RULESET", "ZZ-1", m("name", "Shell (test)", "country", "ZZ", "version", "0", "effectiveFrom", "2026-01-01", "kind", "STATUTORY"));
        assertThrows(PlatformException.Conflict.class, () -> withEngine.act(run, "calculate", Map.of(), f.e.user), "an unsigned shell does not count");
        f.ref("PAY_RULESET", "ZZ-2", m("name", "Signed shell (test)", "country", "ZZ", "version", "1", "effectiveFrom", "2026-01-01", "kind", "STATUTORY", "signedOffBy", "Test Professional", "signedOffOn", "2026-10-01"));
        Doc calc = withEngine.act(run, "calculate", Map.of(), f.e.user);
        assertEquals(2L, Data.lng(calc.data(), "resultCount"));
        assertThrows(PlatformException.Forbidden.class, () -> withEngine.act(calc, "approve", Map.of(), f.e.user), "the calculator cannot approve");
        Doc approved = withEngine.act(calc, "approve", Map.of(), f.e.approver);
        var req = withEngine.toPostingRequest(approved, "1000", "INR", castResults(approved), "test");
        assertEquals("PAYROLL_POSTING", req.businessEvent());
        assertEquals(1, req.items().size(), "amounts are summed per component");
        assertEquals(150_000L, req.items().get(0).amount());
        Doc posted = withEngine.act(approved, "post", Map.of(), f.e.approver);
        assertTrue(Data.str(posted.data(), "fiDocument") != null && !Data.str(posted.data(), "fiDocument").isBlank(), "the run keeps the Finance document number");
        assertEquals(150_000L, f.e.ledgerBalance.applyAsLong("520100"), "salary expense debited through the determination rules");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> castResults(Doc d) { return (List<Map<String, Object>>) (List<?>) d.data().get("results"); }
}
