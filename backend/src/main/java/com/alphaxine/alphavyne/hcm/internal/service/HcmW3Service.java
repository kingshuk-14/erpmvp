package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmB1Kinds.*;
import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.hcm.api.HcmW3Types;
import com.alphaxine.alphavyne.hcm.internal.config.HcmW3Config;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * HCM gap wave 3: HCM-040 comp-off expiry, HCM-063 pre-boarding link, HCM-062 nurturing campaigns with opt-out, HCM-011 country data report. Every feature has its own switch
 * (HcmW3Config), off by default and fail closed; no policy value (days, gaps, wording) ships.
 */
@Service
public class HcmW3Service {
    public static final String PREBOARDTOKEN = "PREBOARDTOKEN", NURTURETOKEN = "NURTURETOKEN", NURTURELOG = "NURTURELOG";
    private static final Principal PORTAL = new Principal("preboard-link", "preboard-link", "New hire (pre-boarding link)", Set.of("hcm.task.complete", "hcm.task.update", "hcm.task.read", HcmCore.ALL_PERMISSION), Map.of("COMPANY_CODE", Set.of("*")));
    private final HcmCore core;
    private final PeopleService people;
    private final ScopeService scope;
    private final DocEngine engine;
    private final com.alphaxine.alphavyne.platform.documents.api.OutputArchiveApi archive;
    private final SecureRandom random = new SecureRandom();

    public HcmW3Service(HcmCore core, PeopleService people, ScopeService scope, DocEngine engine, com.alphaxine.alphavyne.platform.documents.api.OutputArchiveApi archive) { this.core = core; this.people = people; this.scope = scope; this.engine = engine; this.archive = archive; }

    private boolean on(String key) { return core.config().bool(key, null); }
    private void require(String key, String what) { if (!on(key)) throw new PlatformException.Conflict(what + " is switched off (" + key + ")."); }

    // ---- HCM-040: compensatory time that passed its use-by date --------------------------------------------------------------------

    /** Takes expired, still unused compensatory time off the balance (a CORRECTION_SUBTRACT adjustment per claim, oldest use-by date first). Unused = grants minus leave taken or waiting in the grant year. Idempotent: a claim is settled once. */
    @Transactional
    public Map<String, Object> expireCompOff(String actor, boolean dryRun) {
        require(HcmW3Config.COMPOFF_EXPIRE, "Comp-off expiry");
        B1Gate.require(core, COMPOFF);
        List<Doc> due = new ArrayList<>();
        for (Doc c : core.all(COMPOFF, "APPROVED")) {
            String exp = Data.str(c.data(), "expiresOn");
            if (exp == null || exp.isBlank() || Data.bool(c.data(), "expirySettled") || !HcmCore.date(exp).isBefore(core.today()) || Data.str(c.data(), "adjustment") == null) continue;
            due.add(c);
        }
        due.sort(Comparator.comparing((Doc c) -> Data.str(c.data(), "expiresOn")).thenComparing(Doc::number));
        List<Map<String, Object>> rows = new ArrayList<>();
        long removedHalf = 0;
        Map<String, Long> planned = new java.util.HashMap<>();   // what this run already takes per person, type and year (a dry run changes nothing, so it must count it itself)
        for (Doc c : due) {
            Doc adj = core.store().find(LEAVE_ADJUSTMENT, Data.str(c.data(), "adjustment")).orElse(null);
            if (adj == null || !"APPLIED".equals(adj.status())) continue;   // grant reversed or missing: nothing to take back
            String emp = Data.str(c.data(), "employee"), type = Data.str(adj.data(), "leaveType");
            int year = (int) Data.lng(adj.data(), "year");
            long[] u = people.usage(emp, type, year, null);
            String bucket = emp + "|" + type + "|" + year;
            long unused = Math.max(0, u[2] - u[0] - u[1] - (dryRun ? planned.getOrDefault(bucket, 0L) : 0L));
            long grantHalf = Data.lng(adj.data(), "halfDays");
            long take = Math.min(grantHalf, unused);
            planned.merge(bucket, take, Long::sum);
            removedHalf += take;
            Map<String, Object> row = Data.mapOf("claim", c.number(), "employee", emp, "expiredOn", Data.str(c.data(), "expiresOn"), "grantedHalfDays", grantHalf, "expiredHalfDays", take);
            if (!dryRun) {
                String made = null;
                if (take > 0) {
                    Doc fix = core.insert(LEAVE_ADJUSTMENT, "APPLIED", null, Data.mapOf("employee", emp, "leaveType", type, "year", (long) year, "adjustmentType", "CORRECTION_SUBTRACT", "days", take % 2 == 0 ? String.valueOf(take / 2) : (take / 2) + ".5",
                            "halfDays", -take, "reason", "Compensatory time expired (" + c.number() + ", use-by " + Data.str(c.data(), "expiresOn") + ")", "appliedBy", actor), actor);
                    made = fix.number();
                }
                core.save(c.put("expirySettled", true).put("expiredHalfDays", take).put("expiryAdjustment", made == null ? "" : made), actor);
                core.audit(actor, "COMPOFF_EXPIRED", COMPOFF, c.number(), emp + " " + take + " half-day(s) of " + grantHalf);
            }
            rows.add(row);
        }
        return Data.mapOf("dryRun", dryRun, "claims", rows.size(), "expiredHalfDays", removedHalf, "rows", rows);
    }

    // ---- tokens -------------------------------------------------------------------------------------------------------------------------

    private static String sha(String s) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8))); } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private static String tokenNumber(String token) { return sha(token).substring(0, 40); }

    private String newToken() { byte[] b = new byte[32]; random.nextBytes(b); return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }

    private Doc putToken(String kind, String token, String status, Map<String, Object> data, String actor) {
        var at = core.now();
        return core.store().insert(new Doc(0, kind, tokenNumber(token), null, status, null, null, null, 0, data, actor, at, actor, at, 0));
    }

    private Doc openToken(String kind, String token, String flag) {
        if (!on(flag) || token == null || token.length() < 20 || token.length() > 100) throw new PlatformException.NotFound("This link is not valid.");
        Doc t = core.store().find(kind, tokenNumber(token)).orElseThrow(() -> new PlatformException.NotFound("This link is not valid."));
        if (!"OPEN".equals(t.status()) || HcmCore.date(Data.str(t.data(), "expiresOn")).isBefore(core.today())) throw new PlatformException.NotFound("This link is not valid or has expired.");
        return t;
    }

    // ---- HCM-063: pre-boarding without a login ---------------------------------------------------------------------------------------

    /** HR creates the link for an onboarding case in pre-boarding. Shown once; only its hash is stored; valid for the configured days and never beyond the start date. */
    @Transactional
    public Map<String, Object> preboardLink(String onboarding, Principal by) {
        require(HcmW3Config.PREBOARD_LINK, "The pre-boarding link");
        Doc o = core.store().find(ONBOARDING, onboarding).orElseThrow(() -> new PlatformException.NotFound("Onboarding case " + onboarding + " not found."));
        if (!"PREBOARDING".equals(o.status())) throw new PlatformException.Conflict("Only a case in pre-boarding can get a link (it is " + o.status() + ").");
        Doc emp = core.employee(Data.str(o.data(), "employee"));
        LocalDate start = HcmCore.date(Data.str(emp.data(), "joiningDate"));
        LocalDate exp = core.today().plusDays(Math.max(1, core.config().number(HcmW3Config.PREBOARD_DAYS, null)));
        if (start.isBefore(exp)) exp = start;
        if (exp.isBefore(core.today())) throw new PlatformException.Conflict("The start date has passed.");
        for (Doc old : core.store().list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PREBOARDTOKEN).status("OPEN").data("onboarding", onboarding).limit(100))) core.save(old.withStatus("REPLACED"), by.username());
        String token = newToken();
        putToken(PREBOARDTOKEN, token, "OPEN", Data.mapOf("onboarding", onboarding, "employee", emp.number(), "expiresOn", exp.toString()), by.username());
        core.audit(by.username(), "PREBOARD_LINK_CREATED", ONBOARDING, onboarding, "valid to " + exp);
        return Data.mapOf("onboarding", onboarding, "token", token, "path", "/preboarding/" + token, "validTo", exp.toString());
    }

    @Transactional
    public Map<String, Object> preboardRevoke(String onboarding, Principal by) {
        long n = 0;
        for (Doc old : core.store().list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PREBOARDTOKEN).status("OPEN").data("onboarding", onboarding).limit(100))) { core.save(old.withStatus("REVOKED"), by.username()); n++; }
        core.audit(by.username(), "PREBOARD_LINK_REVOKED", ONBOARDING, onboarding, n + " link(s)");
        return Data.mapOf("onboarding", onboarding, "revoked", n);
    }

    private List<Doc> portalTasks(Doc t) {
        Set<String> kinds = Set.copyOf(core.config().stringList(HcmW3Config.PREBOARD_KINDS, null));
        List<Doc> out = new ArrayList<>();
        for (Doc k : core.byField(TASK, "onboarding", Data.str(t.data(), "onboarding")))
            if ("PRE_BOARDING".equals(Data.str(k.data(), "phase")) && !"CANCELLED".equals(k.status()) && kinds.contains(String.valueOf(Data.str(k.data(), "kind")))) out.add(k);
        out.sort(Comparator.comparing(Doc::number));
        return out;
    }

    /** What the new hire sees: first name, start date and the pre-boarding tasks of the configured kinds. Nothing about other people or about pay. */
    @Transactional(readOnly = true)
    public Map<String, Object> preboardView(String token) {
        Doc t = openToken(PREBOARDTOKEN, token, HcmW3Config.PREBOARD_LINK);
        Doc emp = core.employee(Data.str(t.data(), "employee"));
        String name = String.valueOf(Data.str(emp.data(), "name")), first = name.contains(" ") ? name.substring(0, name.indexOf(' ')) : name;
        List<Map<String, Object>> tasks = new ArrayList<>();
        for (Doc k : portalTasks(t)) tasks.add(Data.mapOf("task", k.number(), "title", Data.str(k.data(), "title"), "kind", Data.str(k.data(), "kind"), "dueDate", Data.str(k.data(), "dueDate"), "done", "DONE".equals(k.status()), "note", Data.str(k.data(), "portalNote")));
        return Data.mapOf("firstName", first, "startDate", Data.str(emp.data(), "joiningDate"), "validTo", Data.str(t.data(), "expiresOn"), "tasks", tasks);
    }

    /** The new hire marks one of the listed tasks done, with an optional note (for example where a document was handed in). Only the listed tasks can be touched. */
    @Transactional
    public Map<String, Object> preboardComplete(String token, String task, String note) {
        Doc t = openToken(PREBOARDTOKEN, token, HcmW3Config.PREBOARD_LINK);
        Doc k = portalTasks(t).stream().filter(x -> x.number().equals(task)).findFirst().orElseThrow(() -> new PlatformException.NotFound("That task is not on your list."));
        if (note != null && note.length() > 500) throw new PlatformException.Invalid("The note is limited to 500 characters.");
        if ("OPEN".equals(k.status())) {
            engine.transition("hcm", TASK, k.number(), "complete", Map.of(), PORTAL);
            if (note != null && !note.isBlank()) core.save(core.store().find(TASK, k.number()).orElseThrow().put("portalNote", note.trim()), "preboard-link");
            core.audit("preboard-link", "PREBOARD_TASK_DONE", TASK, k.number(), Data.str(t.data(), "onboarding"));
        }
        return preboardView(token);
    }

    // ---- HCM-062: nurturing campaigns --------------------------------------------------------------------------------------------------

    /** Sends every due step of every running campaign once per candidate: consent given, no opt-out, minimum gap respected. Each hand-off is an OUTBOUND document and a log row; the shipped adapter transmits nothing (A-601). */
    @Transactional
    public Map<String, Object> runCampaigns(String actor) {
        require(HcmW3Config.NURTURE_CAMPAIGNS, "Nurturing campaigns");
        long gap = core.config().number(HcmW3Config.NURTURE_GAP, null), days = Math.max(1, core.config().number(HcmW3Config.NURTURE_OPTOUT_DAYS, null));
        long sent = 0, noConsent = 0, optOut = 0, tooSoon = 0;
        int cap = com.alphaxine.alphavyne.platform.common.jobs.JobParameters.bounded("max_messages", Integer.MAX_VALUE, 1, 100000);   // job variant (PLATFORM-062): most messages handed over in one run
        for (Doc camp : core.all(HcmW3Types.NURTURECAMP, "RUNNING")) {
            LocalDate start = HcmCore.date(Data.str(camp.data(), "startDate"));
            List<Map<String, Object>> steps = Data.lines(camp.data());
            for (int i = 0; i < steps.size(); i++) {
                Map<String, Object> s = steps.get(i);
                if (start.plusDays(Data.lng(s, "dayOffset")).isAfter(core.today())) continue;
                for (Doc c : core.byField(CANDIDATE, "pool", Data.str(camp.data(), "pool"))) {
                    if (!Set.of("POOL", "ACTIVE").contains(c.status())) continue;
                    String key = "NL-" + camp.number() + "-" + (i + 1) + "-" + c.number();
                    if (sent >= cap) continue;
                    if (core.store().find(NURTURELOG, key).isPresent()) continue;
                    if (Data.bool(c.data(), "nurtureOptOut")) { optOut++; continue; }
                    if (!Data.bool(c.data(), "nurtureConsent")) { noConsent++; continue; }
                    if (gap > 0 && lastSent(c.number()).map(l -> l.plusDays(gap).isAfter(core.today())).orElse(false)) { tooSoon++; continue; }
                    String token = newToken();
                    putToken(NURTURETOKEN, token, "OPEN", Data.mapOf("candidate", c.number(), "expiresOn", core.today().plusDays(days).toString()), actor);
                    String body = Data.str(s, "body").replace("{name}", String.valueOf(Data.str(c.data(), "name"))).replace("{optout}", "/nurture/optout/" + token);
                    Doc out = core.dispatch("EMAIL", Data.str(s, "subject"), body, Data.str(c.data(), "email"), CANDIDATE, c.number(), actor);
                    var at = core.now();
                    core.store().insert(new Doc(0, NURTURELOG, key, null, "LOGGED", null, null, null, 0, Data.mapOf("campaign", camp.number(), "step", (long) (i + 1), "candidate", c.number(), "sentOn", core.today().toString(), "delivery", Data.str(out.data(), "delivery")), actor, at, actor, at, 0));
                    sent++;
                }
            }
        }
        if (sent + noConsent + optOut + tooSoon > 0) core.audit(actor, "NURTURE_CAMPAIGNS_RUN", HcmW3Types.NURTURECAMP, "*", sent + " handed over, " + noConsent + " without consent, " + optOut + " opted out, " + tooSoon + " held back by the gap");
        return Data.mapOf("handedOver", sent, "skippedNoConsent", noConsent, "skippedOptOut", optOut, "skippedGap", tooSoon);
    }

    private java.util.Optional<LocalDate> lastSent(String candidate) {
        return core.byField(NURTURELOG, "candidate", candidate).stream().map(l -> HcmCore.date(Data.str(l.data(), "sentOn"))).max(Comparator.naturalOrder());
    }

    /** One click from the message: the candidate stops receiving career news. The link stays usable until it expires, so a second click is harmless. */
    @Transactional
    public Map<String, Object> optOut(String token) {
        Doc t = openToken(NURTURETOKEN, token, HcmW3Config.NURTURE_CAMPAIGNS);
        Doc c = core.store().find(CANDIDATE, Data.str(t.data(), "candidate")).orElseThrow(() -> new PlatformException.NotFound("This link is not valid."));
        if (!Data.bool(c.data(), "nurtureOptOut")) {
            core.save(c.put("nurtureOptOut", true), "nurture-optout");
            core.audit("nurture-optout", "NURTURE_OPT_OUT", CANDIDATE, c.number(), "by link");
        }
        return Data.mapOf("result", "OPTED_OUT");
    }

    /** Per campaign: handed over per step, and how many candidates are in the pool with and without consent. */
    public List<Map<String, Object>> campaignReport() {
        require(HcmW3Config.NURTURE_CAMPAIGNS, "Nurturing campaigns");
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc camp : core.all(HcmW3Types.NURTURECAMP)) {
            Map<Long, Long> perStep = new java.util.TreeMap<>();
            long notSent = 0;
            for (Doc l : core.byField(NURTURELOG, "campaign", camp.number())) { perStep.merge(Data.lng(l.data(), "step"), 1L, Long::sum); if (!"SENT".equals(Data.str(l.data(), "delivery"))) notSent++; }
            long consented = 0, total = 0;
            for (Doc c : core.byField(CANDIDATE, "pool", Data.str(camp.data(), "pool"))) { total++; if (Data.bool(c.data(), "nurtureConsent") && !Data.bool(c.data(), "nurtureOptOut")) consented++; }
            out.add(Data.mapOf("campaign", camp.number(), "name", Data.str(camp.data(), "name"), "status", camp.status(), "poolCandidates", total, "reachable", consented, "handedOverPerStep", perStep, "notTransmitted", notSent));
        }
        return out;
    }

    // ---- HCM-011: country data completeness ------------------------------------------------------------------------------------------------

    /** Active employees of a country whose country-specific data breaks the rules entered for it (missing required value, bad format, not allowed). The values themselves are not returned. */
    public Map<String, Object> countryDataGaps(String country, Principal by) {
        require(HcmW3Config.COUNTRY_REPORT, "The country data report");
        if (!core.isAll(by)) throw new PlatformException.Forbidden("The report is for HR with all-scope access.");
        long checked = 0;
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc e : core.all(EMPLOYEE, "ACTIVE")) {
            if (country != null && !country.isBlank() && !country.equalsIgnoreCase(Data.str(e.data(), "workCountry"))) continue;
            if (Data.str(e.data(), "workCountry") == null) continue;
            checked++;
            List<String> p = CountryData.problems(core, e);
            if (!p.isEmpty()) rows.add(Data.mapOf("employee", e.number(), "name", Data.str(e.data(), "name"), "country", Data.str(e.data(), "workCountry"), "problems", p));
        }
        scope.logRead(EMPLOYEE, "*", "PERSONAL", "hcm.countrydata.report", by);
        core.audit(by.username(), "COUNTRY_DATA_REPORT", EMPLOYEE, country == null ? "*" : country, rows.size() + " of " + checked);
        return Data.mapOf("checked", checked, "withProblems", (long) rows.size(), "rows", rows);
    }

    // ---- HCM-017, HCM-071: letter as PDF ---------------------------------------------------------------------------------------------

    /** The letter text as a PDF (A4, plain text; no signature image, no letterhead until A-1201 decides layouts). HR with all-scope, or the person it is for once it is issued. */
    public byte[] letterPdf(String number, Principal by) {
        require(HcmW3Config.LETTERS, "Letters");
        Doc l = core.store().find(HcmW3Types.HRLETTER, number).orElseThrow(() -> new PlatformException.NotFound("Letter " + number + " not found."));
        boolean own = "ISSUED".equals(l.status()) && core.employeeOf(by).map(e -> e.number().equals(Data.str(l.data(), "employee"))).orElse(false);
        if (!core.isAll(by) && !own) throw new PlatformException.Forbidden("Letters are shown to HR and, once issued, to the person they are for.");
        if ("CANCELLED".equals(l.status())) throw new PlatformException.Conflict("The letter was cancelled.");
        scope.logRead(HcmW3Types.HRLETTER, number, "PERSONAL", "hcm.hrletter.pdf", by);
        boolean keep = archive != null && archive.enabled() && "ISSUED".equals(l.status());
        if (keep) {   // PLATFORM-057: an issued letter is served from the archive, so a later layout change does not alter what was issued
            var kept = archive.latest("HRLETTER", number);
            if (kept.isPresent()) return archive.content(kept.get().number());
        }
        byte[] pdf = PdfText.render(Data.str(l.data(), "subject"), Data.str(l.data(), "body"));
        if (keep) archive.archive("HRLETTER", number, "letter-" + number + ".pdf", "application/pdf", pdf, by.username());
        return pdf;
    }

    // ---- HCM-114: what is past its retention period -----------------------------------------------------------------------------------

    /** Numbers only (no names): former employees whose retention period after exit has passed, and unsuccessful candidates older than their retention months. The report deletes nothing; erasure stays the audited DSAR action (HCM-115). */
    public Map<String, Object> retentionReport(Principal by) {
        require(HcmW3Config.HR_RETENTION_REPORT, "The retention report");
        if (!core.isAll(by)) throw new PlatformException.Forbidden("The report is for HR with all-scope access.");
        long years = core.config().number(com.alphaxine.alphavyne.platform.privacy.api.PrivacyRetention.EMPLOYEE_RECORD_YEARS_AFTER_EXIT, null), months = core.config().number(com.alphaxine.alphavyne.platform.privacy.api.PrivacyRetention.APPLICANT_UNSUCCESSFUL_MONTHS, null);
        List<String> employees = new ArrayList<>(), candidates = new ArrayList<>();
        if (years > 0) for (Doc e : core.all(EMPLOYEE, "TERMINATED")) {
            String last = Data.str(e.data(), "lastDay");
            if (last != null && !last.isBlank() && Data.str(e.data(), "erasedOn") == null && !HcmCore.date(last).plusYears(years).isAfter(core.today())) employees.add(e.number());
        }
        if (months > 0) for (String st : new String[] {"REJECTED", "WITHDRAWN"}) for (Doc c : core.all(CANDIDATE, st))
            if (c.updatedAt() != null && !c.updatedAt().atZone(java.time.ZoneOffset.UTC).toLocalDate().plusMonths(months).isAfter(core.today()) && Data.str(c.data(), "erasedOn") == null) candidates.add(c.number());
        core.audit(by.username(), "RETENTION_REPORT_READ", EMPLOYEE, "*", employees.size() + " employees, " + candidates.size() + " candidates due");
        return Data.mapOf("employeeRetentionYears", years, "applicantRetentionMonths", months, "employeesDue", employees, "candidatesDue", candidates,
                "note", years <= 0 || months <= 0 ? "A period that is not set (0) reports nothing for that class. Periods are policy values, see docs/PRIVACY_RETENTION.md. Nothing was deleted." : "Nothing was deleted: erase a former employee through the data subject erasure action, which re-checks holds and requests.");
    }

    // ---- HCM-001: employee master completeness ----------------------------------------------------------------------------------------

    /** Active people missing a value in the configured required fields. Field names only; the values are not returned. */
    public Map<String, Object> masterGaps(Principal by) {
        require(HcmW3Config.MASTER_REPORT, "The completeness report");
        if (!core.isAll(by)) throw new PlatformException.Forbidden("The report is for HR with all-scope access.");
        List<String> required = core.config().stringList(HcmW3Config.MASTER_FIELDS, null);
        if (required.isEmpty()) throw new PlatformException.Conflict("No required fields are configured (" + HcmW3Config.MASTER_FIELDS + ").");
        long checked = 0;
        Map<String, Long> byField = new LinkedHashMap<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc e : core.all(EMPLOYEE, "ACTIVE")) {
            checked++;
            List<String> miss = new ArrayList<>();
            for (String f : required) { Object v = e.data().get(f); if (v == null || String.valueOf(v).isBlank()) { miss.add(f); byField.merge(f, 1L, Long::sum); } }
            if (!miss.isEmpty()) rows.add(Data.mapOf("employee", e.number(), "name", Data.str(e.data(), "name"), "missing", miss));
        }
        scope.logRead(EMPLOYEE, "*", "PERSONAL", "hcm.employeemaster.gaps", by);
        return Data.mapOf("checked", checked, "incomplete", (long) rows.size(), "missingPerField", byField, "rows", rows);
    }

    // ---- PLATFORM-119: calendar invitations beyond interviews ---------------------------------------------------------------------------

    /** Invitation for a course session (all days of the session, with the location or link). A cancelled session has no invitation. */
    public Map<String, Object> sessionIcs(String number) {
        Doc s = core.store().find(SESSION, number).orElseThrow(() -> new PlatformException.NotFound("Course session " + number + " not found."));
        if ("CANCELLED".equals(s.status())) throw new PlatformException.Conflict("Course session " + number + " is cancelled.");
        String course = Data.str(s.data(), "course");
        String body = com.alphaxine.alphavyne.platform.common.calendar.Ics.events("HCM", "Course " + course,
                List.of(new com.alphaxine.alphavyne.platform.common.calendar.Ics.Span(s.number() + "@alphavyne", HcmCore.date(Data.str(s.data(), "startDate")), HcmCore.date(Data.str(s.data(), "endDate")), "Training: " + course,
                        "Session " + s.number() + (Data.str(s.data(), "instructor") == null ? "" : ", instructor " + Data.str(s.data(), "instructor")), Data.str(s.data(), "location"))),
                List.of(), java.time.Instant.now(core.clock()));
        return Data.mapOf("filename", s.number() + ".ics", "mediaType", "text/calendar", "content", body);
    }

    /** The caller's own approved leave in a date range as a calendar file (a person may only export their own). */
    public Map<String, Object> myLeaveIcs(Principal by, java.time.LocalDate from, java.time.LocalDate to) {
        if (to.isBefore(from) || java.time.temporal.ChronoUnit.DAYS.between(from, to) > 400) throw new PlatformException.Invalid("Give a range of at most 400 days, the end not before the start.");
        Doc me = core.employeeOf(by).orElseThrow(() -> new PlatformException.Forbidden("Your login is not linked to an employee record."));
        List<com.alphaxine.alphavyne.platform.common.calendar.Ics.Span> spans = new ArrayList<>();
        for (Doc l : core.byField(LEAVE, "employee", me.number())) {
            if (!"APPROVED".equals(l.status())) continue;
            java.time.LocalDate a = HcmCore.date(Data.str(l.data(), "fromDate")), b = HcmCore.date(Data.str(l.data(), "toDate"));
            if (b.isBefore(from) || a.isAfter(to)) continue;
            spans.add(new com.alphaxine.alphavyne.platform.common.calendar.Ics.Span(l.number() + "@alphavyne", a, b, "Leave: " + Data.str(l.data(), "leaveType"), null, null));
        }
        spans.sort(java.util.Comparator.comparing(com.alphaxine.alphavyne.platform.common.calendar.Ics.Span::first).thenComparing(com.alphaxine.alphavyne.platform.common.calendar.Ics.Span::uid));
        String body = com.alphaxine.alphavyne.platform.common.calendar.Ics.events("HCM", "My leave", spans, List.of(), java.time.Instant.now(core.clock()));
        return Data.mapOf("filename", "my-leave.ics", "mediaType", "text/calendar", "content", body, "events", (long) spans.size());
    }
}
