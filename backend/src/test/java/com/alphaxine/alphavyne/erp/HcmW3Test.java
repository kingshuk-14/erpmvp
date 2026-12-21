package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.hcm.api.HcmB1Kinds;
import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.hcm.api.HcmW3Types;
import com.alphaxine.alphavyne.hcm.internal.config.HcmB1Config;
import com.alphaxine.alphavyne.hcm.internal.config.HcmW3Config;
import com.alphaxine.alphavyne.hcm.internal.service.HcmW3Service;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** HCM gap wave 3 over the real services with in-memory stores: every switch is off by default, then each feature is turned on. Demo-labelled data only. */
public class HcmW3Test {
    private static HcmW3Service svc(ErpEnv env) {
        for (var k : new HcmW3Config().keys()) env.p.config().values.putIfAbsent(k.key(), k.defaultValue());
        return new HcmW3Service(env.hcmCore, env.people, env.scope, env.engine, null);
    }

    private static void on(ErpEnv env, String... keys) { for (String k : keys) env.p.config().values.put(k, true); }

    @Test
    public void compOffExpiry() {
        HcmFix f = new HcmFix();
        HcmW3Service s = svc(f.e);
        Doc boss = f.emp("Dev Boss", "CC-1", null, "dev.boss", Map.of());
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", Map.of());
        Principal bossU = f.user("dev.boss"), annaU = f.user("anna");
        f.ref(HcmDocTypes.LEAVE_TYPE, "COMP", HcmFix.m("name", "Compensatory time (test)"));
        assertThrows(PlatformException.Conflict.class, () -> s.expireCompOff("t", true), "off by default");
        on(f.e, "hcm.compoff.enabled", HcmW3Config.COMPOFF_EXPIRE);
        f.e.p.config().values.put(HcmB1Config.COMPOFF_FULL_HOURS, 8L);
        f.e.p.config().values.put(HcmB1Config.COMPOFF_HALF_HOURS, 4L);
        f.e.p.config().values.put(HcmB1Config.COMPOFF_LEAVE_TYPE, "COMP");
        f.e.p.config().values.put(HcmB1Config.COMPOFF_EXPIRY_DAYS, 30L);
        Doc c1 = f.e.engine.create("hcm", HcmB1Kinds.COMPOFF, HcmFix.m("employee", anna.number(), "workDate", "2026-11-14", "hours", 8, "reason", "release weekend"), null, annaU);
        c1 = f.act(HcmB1Kinds.COMPOFF, c1, "approve", bossU);
        Doc c2 = f.e.engine.create("hcm", HcmB1Kinds.COMPOFF, HcmFix.m("employee", anna.number(), "workDate", "2026-11-07", "hours", 8, "reason", "earlier weekend"), null, annaU);
        c2 = f.act(HcmB1Kinds.COMPOFF, c2, "approve", bossU);
        assertEquals(0L, Data.lng(s.expireCompOff("t", true), "claims"), "nothing is past its date yet");
        // both claims are now past their use-by date; one day was used
        for (Doc c : List.of(c1, c2)) f.e.hcmCore.save(f.e.hcmCore.store().find(HcmB1Kinds.COMPOFF, c.number()).orElseThrow().put("expiresOn", "2026-11-10"), "t");
        Doc lr = f.doc(HcmDocTypes.LEAVE, HcmFix.m("employee", anna.number(), "leaveType", "COMP", "fromDate", "2026-11-16", "toDate", "2026-11-16"));
        f.act(HcmDocTypes.LEAVE, lr, "submit", annaU);
        f.act(HcmDocTypes.LEAVE, lr, "approve", bossU);
        Map<String, Object> dry = s.expireCompOff("t", true);
        assertEquals(2L, Data.lng(dry, "claims"));
        assertEquals(2L, Data.lng(dry, "expiredHalfDays") , "4 half days granted, 2 used: 2 half days (1 day) expire");
        assertEquals(0, f.all(HcmDocTypes.LEAVE_ADJUSTMENT).stream().filter(a -> "CORRECTION_SUBTRACT".equals(Data.str(a.data(), "adjustmentType"))).count(), "a dry run changes nothing");
        Map<String, Object> run = s.expireCompOff("t", false);
        assertEquals(2L, Data.lng(run, "expiredHalfDays"));
        assertEquals(0L, Data.lng(s.expireCompOff("t", false), "claims"), "a claim is settled once");
        Map<String, Object> row = HcmFix.row(f.e.people.leaveBalance(anna.number(), 2026), "COMP");
        assertEquals("1", String.valueOf(row.get("taken")), "the used day stays");
        assertEquals("1", String.valueOf(row.get("adjusted")), "2 days granted by the claims, then 1 unused day expired: net adjustment is 1 day");
    }

    @Test
    public void preboardingLink() {
        HcmFix f = new HcmFix();
        HcmW3Service s = svc(f.e);
        f.ref(HcmDocTypes.R_ONBOARDING_TASK, "T1", HcmFix.m("name", "Hand in ID copies (demo)", "phase", "PRE_BOARDING", "offsetDays", -5L, "owner", "NEW_HIRE", "kind", "DOCUMENT", "mandatory", true));
        f.ref(HcmDocTypes.R_ONBOARDING_TASK, "T2", HcmFix.m("name", "Laptop ready (demo)", "phase", "PRE_BOARDING", "offsetDays", -2L, "owner", "FIXED", "assignee", "it.desk", "kind", "EQUIPMENT", "mandatory", false));
        Doc hire = f.emp("Nia Newhire", "CC-1", null, "nia", Map.of("joiningDate", "2026-12-30"));
        Doc ob = f.doc(HcmDocTypes.ONBOARDING, HcmFix.m("employee", hire.number()));
        assertThrows(PlatformException.Conflict.class, () -> s.preboardLink(ob.number(), f.e.user), "off by default");
        assertThrows(PlatformException.NotFound.class, () -> s.preboardView("x".repeat(30)), "off: no link is valid");
        on(f.e, HcmW3Config.PREBOARD_LINK);
        Map<String, Object> link = s.preboardLink(ob.number(), f.e.user);
        String token = (String) link.get("token");
        Map<String, Object> v = s.preboardView(token);
        assertEquals("Nia", v.get("firstName"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> tasks = (List<Map<String, Object>>) v.get("tasks");
        assertEquals(1, tasks.size(), "only the kinds shown to the new hire");
        assertThrows(PlatformException.NotFound.class, () -> s.preboardComplete(token, f.all(HcmDocTypes.TASK).stream().filter(t -> "EQUIPMENT".equals(Data.str(t.data(), "kind"))).findFirst().orElseThrow().number(), null), "a task that is not on the list cannot be touched");
        assertThrows(PlatformException.Invalid.class, () -> s.preboardComplete(token, (String) tasks.get(0).get("task"), "x".repeat(501)));
        Map<String, Object> after = s.preboardComplete(token, (String) tasks.get(0).get("task"), "Handed to HR desk");
        assertEquals(Boolean.TRUE, ((Map<?, ?>) ((List<?>) after.get("tasks")).get(0)).get("done"));
        assertThrows(PlatformException.NotFound.class, () -> s.preboardView("not-a-token-not-a-token-not-a-token"));
        s.preboardRevoke(ob.number(), f.e.user);
        assertThrows(PlatformException.NotFound.class, () -> s.preboardView(token), "revoked");
        assertThrows(PlatformException.Conflict.class, () -> { f.act(HcmDocTypes.ONBOARDING, ob, "start", f.e.user); s.preboardLink(ob.number(), f.e.user); }, "only a case in pre-boarding");
    }

    @Test
    public void nurtureCampaign() {
        HcmFix f = new HcmFix();
        HcmW3Service s = svc(f.e);
        f.ref(HcmDocTypes.R_TALENT_POOL, "ENG", HcmFix.m("name", "Engineering (demo)", "scope", "CANDIDATES"));
        assertThrows(PlatformException.Conflict.class, () -> f.doc(HcmW3Types.NURTURECAMP, HcmFix.m("name", "x", "pool", "ENG", "startDate", "2026-11-01"), List.of(HcmFix.m("dayOffset", 0L, "subject", "s", "body", "b"))), "off by default");
        on(f.e, HcmW3Config.NURTURE_CAMPAIGNS);
        Principal author = f.only("author", "hcm.nurturecamp.create", "hcm.nurturecamp.read", "hcm.nurturecamp.update"), approver = f.only("boss", "hcm.nurturecamp.approve", "hcm.nurturecamp.run", "hcm.nurturecamp.read");
        Doc ok = f.doc("CANDIDATE", HcmFix.m("name", "Cand Ok (demo)", "email", "ok@example.invalid", "phone", "+91 90000 00001", "source", "OTHER", "pool", "ENG", "nurtureConsent", true));
        f.doc("CANDIDATE", HcmFix.m("name", "Cand NoConsent (demo)", "email", "nc@example.invalid", "phone", "+91 90000 00002", "source", "OTHER", "pool", "ENG"));
        f.doc("CANDIDATE", HcmFix.m("name", "Cand OptOut (demo)", "email", "oo@example.invalid", "phone", "+91 90000 00003", "source", "OTHER", "pool", "ENG", "nurtureConsent", true, "nurtureOptOut", true));
        assertThrows(PlatformException.Invalid.class, () -> f.doc(HcmW3Types.NURTURECAMP, HcmFix.m("name", "empty", "pool", "ENG", "startDate", "2026-11-01"), List.of()), "needs a step");
        Doc camp = f.e.engine.create("hcm", HcmW3Types.NURTURECAMP, HcmFix.m("name", "Welcome series (demo)", "pool", "ENG", "startDate", "2026-11-01"),
                List.of(HcmFix.m("dayOffset", 0L, "subject", "Hello", "body", "Hi {name}. Stop: {optout}"), HcmFix.m("dayOffset", 60L, "subject", "Later", "body", "Still here {name}")), author);
        assertThrows(PlatformException.Forbidden.class, () -> f.e.engine.transition("hcm", HcmW3Types.NURTURECAMP, camp.number(), "approve", Map.of(), f.only("author", "hcm.nurturecamp.approve", "hcm.nurturecamp.read")), "not by the author");
        f.e.engine.transition("hcm", HcmW3Types.NURTURECAMP, camp.number(), "approve", Map.of(), approver);
        f.e.engine.transition("hcm", HcmW3Types.NURTURECAMP, camp.number(), "start", Map.of(), approver);
        Map<String, Object> r = s.runCampaigns("t");
        assertEquals(1L, Data.lng(r, "handedOver"), "step 1 is due; step 2 is 60 days out");
        assertEquals(1L, Data.lng(r, "skippedNoConsent"));
        assertEquals(1L, Data.lng(r, "skippedOptOut"));
        assertEquals(0L, Data.lng(s.runCampaigns("t"), "handedOver"), "once per candidate and step");
        Doc out = f.all(HcmDocTypes.OUTBOUND).stream().filter(o -> "Hello".equals(Data.str(o.data(), "subject"))).findFirst().orElseThrow();
        Matcher m = Pattern.compile("/nurture/optout/(\\S+)").matcher(Data.str(out.data(), "body"));
        assertTrue(m.find());
        assertTrue(Data.str(out.data(), "body").startsWith("Hi Cand Ok (demo)."));
        assertEquals("OPTED_OUT", s.optOut(m.group(1)).get("result"));
        assertEquals("OPTED_OUT", s.optOut(m.group(1)).get("result"), "a second click is harmless");
        assertEquals(Boolean.TRUE, f.e.hcmCore.store().find(HcmDocTypes.CANDIDATE, ok.number()).orElseThrow().data().get("nurtureOptOut"));
        assertThrows(PlatformException.NotFound.class, () -> s.optOut("nonsense-nonsense-nonsense-nonsense"));
        List<Map<String, Object>> rep = s.campaignReport();
        assertEquals(1, rep.size());
        assertEquals(0L, Data.lng(rep.get(0), "reachable"), "the only consenting candidate has opted out");
    }

    @Test
    public void nurtureGap() {
        HcmFix f = new HcmFix();
        HcmW3Service s = svc(f.e);
        on(f.e, HcmW3Config.NURTURE_CAMPAIGNS);
        f.e.p.config().values.put(HcmW3Config.NURTURE_GAP, 90L);
        f.ref(HcmDocTypes.R_TALENT_POOL, "ENG", HcmFix.m("name", "Engineering (demo)", "scope", "CANDIDATES"));
        f.doc("CANDIDATE", HcmFix.m("name", "Cand Ok (demo)", "email", "ok@example.invalid", "phone", "+91 90000 00001", "source", "OTHER", "pool", "ENG", "nurtureConsent", true));
        Principal p = f.e.user;
        Doc camp = f.e.engine.create("hcm", HcmW3Types.NURTURECAMP, HcmFix.m("name", "Two steps (demo)", "pool", "ENG", "startDate", "2026-11-01"),
                List.of(HcmFix.m("dayOffset", 0L, "subject", "A", "body", "a"), HcmFix.m("dayOffset", 10L, "subject", "B", "body", "b")), p);
        f.e.engine.transition("hcm", HcmW3Types.NURTURECAMP, camp.number(), "approve", Map.of(), f.only("other", "hcm.nurturecamp.approve", "hcm.nurturecamp.read"));
        f.e.engine.transition("hcm", HcmW3Types.NURTURECAMP, camp.number(), "start", Map.of(), p);
        Map<String, Object> r = s.runCampaigns("t");
        assertEquals(1L, Data.lng(r, "handedOver"));
        assertEquals(1L, Data.lng(r, "skippedGap"), "the second step is held back by the minimum gap");
    }

    @Test
    public void countryDataRules() {
        HcmFix f = new HcmFix();
        HcmW3Service s = svc(f.e);
        assertThrows(PlatformException.Conflict.class, () -> s.countryDataGaps("XX", f.e.user), "off by default");
        on(f.e, HcmW3Config.COUNTRY_REPORT);
        f.ref(HcmDocTypes.R_COUNTRY_FIELD, "XX-TAXNO", HcmFix.m("country", "XX", "key", "TAXNO", "label", "Tax number (test)", "required", true, "minLength", 5L, "allowedValues", ""));
        f.ref(HcmDocTypes.R_COUNTRY_FIELD, "XX-GRP", HcmFix.m("country", "XX", "key", "GRP", "label", "Group (test)", "allowedValues", "A, B"));
        Doc anna = f.emp("Anna", "CC-1", null, "anna", Map.of("workCountry", "XX", "countryData", "TAXNO=12345\nGRP=A"));
        assertThrows(PlatformException.Invalid.class, () -> f.emp("Bad", "CC-1", null, "bad", Map.of("workCountry", "XX", "countryData", "TAXNO=123")), "too short");
        assertThrows(PlatformException.Invalid.class, () -> f.emp("Bad2", "CC-1", null, "bad2", Map.of("workCountry", "XX", "countryData", "TAXNO=12345\nGRP=C")), "not an allowed value");
        Map<String, Object> clean = s.countryDataGaps("XX", f.e.user);
        assertEquals(0L, Data.lng(clean, "withProblems"));
        // a rule added later makes an existing record incomplete: the report shows it, without the values
        f.ref(HcmDocTypes.R_COUNTRY_FIELD, "XX-REG", HcmFix.m("country", "XX", "key", "REG", "label", "Registration (test)", "required", true));
        Map<String, Object> gaps = s.countryDataGaps("XX", f.e.user);
        assertEquals(1L, Data.lng(gaps, "withProblems"));
        assertFalse(gaps.toString().contains("12345"));
        assertThrows(PlatformException.Forbidden.class, () -> s.countryDataGaps("XX", f.user("anna")));
        assertNotNull(anna);
    }

    @Test
    public void letters() {
        HcmFix f = new HcmFix();
        HcmW3Service s = svc(f.e);
        Doc boss = f.emp("Dev Boss", "CC-1", null, "dev.boss", Map.of());
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", Map.of());
        f.ref(HcmW3Types.R_LETTER_TEMPLATE, "APPT", HcmFix.m("name", "Appointment (test)", "letterType", "APPOINTMENT", "subject", "Appointment of {name}", "body", "Dear {name}, you join as {position} on {joiningDate}, reporting to {manager}. {signatory}"));
        f.ref(HcmW3Types.R_LETTER_TEMPLATE, "REL", HcmFix.m("name", "Relieving (test)", "letterType", "RELIEVING", "subject", "Relieving", "body", "{name} left on {lastDay}."));
        f.ref(HcmW3Types.R_LETTER_TEMPLATE, "BAD", HcmFix.m("name", "Bad (test)", "letterType", "OTHER", "subject", "x", "body", "Salary is {annualBase}"));
        assertThrows(PlatformException.Conflict.class, () -> f.doc(HcmW3Types.HRLETTER, HcmFix.m("employee", anna.number(), "template", "APPT")), "off by default");
        on(f.e, HcmW3Config.LETTERS);
        Doc l = f.doc(HcmW3Types.HRLETTER, HcmFix.m("employee", anna.number(), "template", "APPT", "signatory", "HR Head (test)"));
        assertEquals("Appointment of Anna (demo)", Data.str(l.data(), "subject"));
        assertTrue(Data.str(l.data(), "body").contains("reporting to Dev Boss (demo). HR Head (test)"), Data.str(l.data(), "body"));
        assertThrows(PlatformException.Invalid.class, () -> f.doc(HcmW3Types.HRLETTER, HcmFix.m("employee", anna.number(), "template", "BAD")), "pay is not a merge field");
        assertThrows(PlatformException.Conflict.class, () -> f.doc(HcmW3Types.HRLETTER, HcmFix.m("employee", anna.number(), "template", "REL")), "a relieving letter needs a person who has left");
        Doc issued = f.act(HcmW3Types.HRLETTER, l, "issue", f.e.user);
        assertEquals("ISSUED", issued.status());
        byte[] pdf = s.letterPdf(l.number(), f.e.user);
        assertEquals("%PDF", new String(pdf, 0, 4, java.nio.charset.StandardCharsets.US_ASCII));
        assertEquals("%PDF", new String(s.letterPdf(l.number(), f.user("anna")), 0, 4, java.nio.charset.StandardCharsets.US_ASCII), "the person can fetch their issued letter");
        assertThrows(PlatformException.Forbidden.class, () -> s.letterPdf(l.number(), f.user("dev.boss")), "not the manager");
    }

    @Test
    public void specialLeaveRules() {
        HcmFix f = new HcmFix();
        Doc boss = f.emp("Dev Boss", "CC-1", null, "dev.boss", Map.of());
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", Map.of("gender", "FEMALE", "joiningDate", "2026-10-01"));
        Doc raj = f.emp("Raj", "CC-1", boss.number(), "raj", Map.of("gender", "MALE", "joiningDate", "2020-01-01"));
        f.ref(HcmDocTypes.LEAVE_TYPE, "SPEC", HcmFix.m("name", "Special (test)", "eligibleGender", "FEMALE", "minServiceDays", 90L, "maxTimesInCareer", 1L, "maxDaysPerRequest", 3L));
        Principal annaU = f.user("anna"), rajU = f.user("raj");
        Doc r1 = f.doc(HcmDocTypes.LEAVE, HcmFix.m("employee", anna.number(), "leaveType", "SPEC", "fromDate", "2026-11-03", "toDate", "2026-11-12"));
        f.act(HcmDocTypes.LEAVE, r1, "submit", annaU);   // rules are off by default: no limit applies
        on(f.e, HcmW3Config.SPECIAL_LEAVE);
        Doc r2 = f.doc(HcmDocTypes.LEAVE, HcmFix.m("employee", raj.number(), "leaveType", "SPEC", "fromDate", "2026-12-01", "toDate", "2026-12-01"));
        assertThrows(PlatformException.Invalid.class, () -> f.act(HcmDocTypes.LEAVE, r2, "submit", rajU), "gender rule");
        Doc r3 = f.doc(HcmDocTypes.LEAVE, HcmFix.m("employee", anna.number(), "leaveType", "SPEC", "fromDate", "2026-12-01", "toDate", "2026-12-08"));
        PlatformException.Invalid e = assertThrows(PlatformException.Invalid.class, () -> f.act(HcmDocTypes.LEAVE, r3, "submit", annaU));
        assertTrue(e.errors().stream().anyMatch(x -> x.contains("at most 3 days")) && e.errors().stream().anyMatch(x -> x.contains("1 time(s) in a career")));
    }

    @Test
    public void retentionAndMaster() {
        HcmFix f = new HcmFix();
        HcmW3Service s = svc(f.e);
        Doc old = f.emp("Old Timer", "CC-1", null, "old", Map.of());
        f.e.hcmCore.save(f.e.hcmCore.store().find(HcmDocTypes.EMPLOYEE, old.number()).orElseThrow().put("lastDay", "2015-01-31").withStatus("TERMINATED"), "t");
        Doc fresh = f.emp("Fresh", "CC-1", null, "fresh", Map.of());
        assertThrows(PlatformException.Conflict.class, () -> s.retentionReport(f.e.user), "off by default");
        on(f.e, HcmW3Config.HR_RETENTION_REPORT);
        assertTrue(((List<?>) s.retentionReport(f.e.user).get("employeesDue")).isEmpty(), "no period set: nothing reported");
        f.e.p.config().values.put(com.alphaxine.alphavyne.platform.privacy.api.PrivacyRetention.EMPLOYEE_RECORD_YEARS_AFTER_EXIT, 7L);
        Map<String, Object> r = s.retentionReport(f.e.user);
        assertEquals(List.of(old.number()), r.get("employeesDue"));
        assertThrows(PlatformException.Forbidden.class, () -> s.retentionReport(f.user("fresh")));
        on(f.e, HcmW3Config.MASTER_REPORT);
        assertThrows(PlatformException.Conflict.class, () -> s.masterGaps(f.e.user), "no field configured");
        f.e.p.config().values.put(HcmW3Config.MASTER_FIELDS, List.of("email", "department"));
        Map<String, Object> g = s.masterGaps(f.e.user);
        assertEquals(1L, Data.lng(g, "checked"), "only active people");
        assertEquals(1L, Data.lng(g, "incomplete"));
        assertNotNull(fresh);
    }

    @Test
    public void invitationsForSessionsAndOwnLeave() {
        HcmFix f = new HcmFix();
        HcmW3Service s = svc(f.e);
        Doc boss = f.emp("Dev Boss", "CC-1", null, "dev.boss", Map.of());
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", Map.of());
        Doc raj = f.emp("Raj", "CC-1", boss.number(), "raj", Map.of());
        f.ref(HcmDocTypes.LEAVE_TYPE, "ANNUAL", HcmFix.m("name", "Annual (test)"));
        f.ref("COURSE", "SAP101", HcmFix.m("name", "SAP basics (test)", "delivery", "INSTRUCTOR_LED"));
        Doc session = f.doc("SESSION", HcmFix.m("course", "SAP101", "startDate", "2026-12-07", "endDate", "2026-12-08", "capacity", 5L, "location", "Room 1, Kolkata"));
        String ics = (String) s.sessionIcs(session.number()).get("content");
        assertTrue(ics.contains("BEGIN:VCALENDAR") && ics.contains("DTSTART;VALUE=DATE:20261207") && ics.contains("DTEND;VALUE=DATE:20261209") && ics.contains("LOCATION:Room 1\\, Kolkata"), ics);
        assertTrue(ics.endsWith("END:VCALENDAR\r\n"));
        f.act("SESSION", session, "cancel", f.e.user);
        assertThrows(PlatformException.Conflict.class, () -> s.sessionIcs(session.number()), "no invitation for a cancelled session");

        Principal annaU = f.user("anna"), bossU = f.user("dev.boss");
        Doc a = f.doc(HcmDocTypes.LEAVE, HcmFix.m("employee", anna.number(), "leaveType", "ANNUAL", "fromDate", "2026-12-21", "toDate", "2026-12-23"));
        f.act(HcmDocTypes.LEAVE, a, "submit", annaU); f.act(HcmDocTypes.LEAVE, a, "approve", bossU);
        Doc draft = f.doc(HcmDocTypes.LEAVE, HcmFix.m("employee", anna.number(), "leaveType", "ANNUAL", "fromDate", "2026-12-28", "toDate", "2026-12-28"));
        Doc other = f.doc(HcmDocTypes.LEAVE, HcmFix.m("employee", raj.number(), "leaveType", "ANNUAL", "fromDate", "2026-12-22", "toDate", "2026-12-22"));
        f.act(HcmDocTypes.LEAVE, other, "submit", f.user("raj")); f.act(HcmDocTypes.LEAVE, other, "approve", bossU);
        Map<String, Object> mine = s.myLeaveIcs(annaU, java.time.LocalDate.parse("2026-12-01"), java.time.LocalDate.parse("2026-12-31"));
        assertEquals(1L, mine.get("events"), "only own approved leave: not a draft, not a colleague's");
        String c = (String) mine.get("content");
        assertTrue(c.contains("DTSTART;VALUE=DATE:20261221") && c.contains("DTEND;VALUE=DATE:20261224") && c.contains("SUMMARY:Leave: ANNUAL") && !c.contains("20261222T"), c);
        assertEquals(0L, s.myLeaveIcs(annaU, java.time.LocalDate.parse("2027-02-01"), java.time.LocalDate.parse("2027-02-28")).get("events"));
        assertThrows(PlatformException.Invalid.class, () -> s.myLeaveIcs(annaU, java.time.LocalDate.parse("2026-12-31"), java.time.LocalDate.parse("2026-12-01")));
    }

    @Test
    public void issuedLetterIsServedFromTheArchive() throws Exception {
        HcmFix f = new HcmFix();
        var blobs = new com.alphaxine.alphavyne.platform.documents.internal.ObjectBlobStore(new com.alphaxine.alphavyne.platform.storage.internal.LocalDiskObjectStore(java.nio.file.Files.createTempDirectory("w3arch")), 100000);
        var archive = new com.alphaxine.alphavyne.platform.documents.internal.OutputArchive(f.e.p.records(), blobs, f.e.p.config(), f.e.p.audit(), f.e.p.clock());
        for (var k : new HcmW3Config().keys()) f.e.p.config().values.putIfAbsent(k.key(), k.defaultValue());
        HcmW3Service s = new HcmW3Service(f.e.hcmCore, f.e.people, f.e.scope, f.e.engine, archive);
        Doc boss = f.emp("Dev Boss", "CC-1", null, "dev.boss", Map.of());
        Doc anna = f.emp("Anna", "CC-1", boss.number(), "anna", Map.of());
        f.ref(HcmW3Types.R_LETTER_TEMPLATE, "APPT", HcmFix.m("name", "Appointment (test)", "letterType", "APPOINTMENT", "subject", "Appointment of {name}", "body", "Dear {name}."));
        on(f.e, HcmW3Config.LETTERS);
        Doc l = f.doc(HcmW3Types.HRLETTER, HcmFix.m("employee", anna.number(), "template", "APPT", "signatory", "HR Head (test)"));
        f.act(HcmW3Types.HRLETTER, l, "issue", f.e.user);
        byte[] plain = s.letterPdf(l.number(), f.e.user);
        assertEquals(0, archive.list("HRLETTER", l.number()).size(), "archive is off by default: nothing stored");
        assertThrows(PlatformException.Conflict.class, () -> archive.archive("HRLETTER", l.number(), "x.pdf", "application/pdf", plain, "hr"));
        on(f.e, "documents.archive.enabled");
        byte[] first = s.letterPdf(l.number(), f.e.user);
        assertEquals(1, archive.list("HRLETTER", l.number()).size());
        assertEquals(1L, archive.latest("HRLETTER", l.number()).orElseThrow().version());
        assertTrue(java.util.Arrays.equals(first, s.letterPdf(l.number(), f.user("anna"))), "same bytes for the employee");
        assertEquals(1, archive.list("HRLETTER", l.number()).size(), "the same bytes are not stored twice");
        var v2 = archive.archive("HRLETTER", l.number(), "corrected.pdf", "application/pdf", "%PDF-1.4 corrected".getBytes(java.nio.charset.StandardCharsets.US_ASCII), "hr");
        assertEquals(2L, v2.version());
        assertEquals("%PDF-1.4 corrected", new String(archive.content(v2.number()), java.nio.charset.StandardCharsets.US_ASCII));
        assertTrue(archive.verify(v2.number()));
        assertEquals(2, archive.recent("HRLETTER", 10).size());
        assertThrows(PlatformException.Invalid.class, () -> archive.archive("bad type", "r", "x.pdf", "application/pdf", new byte[] {1}, "hr"));
        assertThrows(PlatformException.NotFound.class, () -> archive.content("HRLETTER/none#1"));
        assertTrue(archive.verify(archive.latest("HRLETTER", l.number()).orElseThrow().number()));
    }
}
