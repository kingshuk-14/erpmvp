package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Recruiting (HCM-005 to HCM-008): requisitions with approval, candidates and talent pools, applications through a pipeline, interviews with
 * double-booking checks, structured scorecards and offers with approval, letter text and acceptance. Posting to career sites and job boards
 * is recorded only; nothing is transmitted outside the system (docs/APPROVALS_REQUIRED.md A-22).
 */
@Service
public class RecruitingService implements KindService {
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
    private static final Pattern TIME = Pattern.compile("([01]\\d|2[0-3]):[0-5]\\d");
    private final HcmCore core;
    private final OrgDirectory org;
    private final PeopleService people;
    private final OnboardingService onboarding;
    private final RewardsService rewards;
    private final RulesService rules;

    public RecruitingService(HcmCore core, OrgDirectory org, PeopleService people, OnboardingService onboarding, RewardsService rewards, RulesService rules) {
        this.core = core;
        this.org = org;
        this.people = people;
        this.onboarding = onboarding;
        this.rewards = rewards;
        this.rules = rules;
    }

    @Override public Set<String> kinds() { return Set.of(REQUISITION, CANDIDATE, APPLICATION, INTERVIEW, SCORECARD, OFFER); }

    @Override public Doc save(Doc d, Principal by, boolean creating) {
        return switch (d.kind()) {
            case REQUISITION -> requisition(d);
            case CANDIDATE -> candidate(d);
            case APPLICATION -> application(d, creating);
            case INTERVIEW -> interview(d);
            case SCORECARD -> scorecard(d, by);
            default -> offer(d, creating);
        };
    }

    @Override public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        return switch (d.kind()) {
            case REQUISITION -> requisitionAct(d, action, p, by);
            case CANDIDATE -> candidateAct(d);
            case APPLICATION -> applicationAct(d, action, p, by);
            case INTERVIEW -> d;
            case SCORECARD -> d.put("submittedOn", core.today().toString()).put("submittedBy", by.username());
            default -> offerAct(d, action, p, by);
        };
    }

    // ---- requisition -----------------------------------------------------------------------------------------------------------------------

    private Doc requisition(Doc d) {
        List<String> errors = new ArrayList<>();
        if (Data.lng(d.data(), "openings") < 1) errors.add("There is at least one opening.");
        if (!org.costCentreExists(Data.str(d.data(), "costCentre"))) errors.add("Cost centre " + Data.str(d.data(), "costCentre") + " does not exist in the organisation structure.");
        if (!"ACTIVE".equals(core.employee(Data.str(d.data(), "hiringManager")).status())) errors.add("The hiring manager has left the company.");
        String pos = Data.str(d.data(), "positionCode");
        if (pos != null && !core.store().find(POSITION, pos).filter(x -> "ACTIVE".equals(x.status())).isPresent()) errors.add("Position " + pos + " is not an active position.");
        if (Data.str(d.data(), "targetDate") != null) HcmCore.date(Data.str(d.data(), "targetDate"));
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    long hires(String requisition) { return core.byField(APPLICATION, "requisition", requisition).stream().filter(a -> "HIRED".equals(a.status())).count(); }

    @SuppressWarnings("unchecked")
    private Doc requisitionAct(Doc d, String action, Map<String, Object> p, Principal by) {
        switch (action) {
            case "approve": {
                if (by.username().equals(d.createdBy())) throw new PlatformException.Forbidden("The requester cannot approve their own requisition.");
                String pos = Data.str(d.data(), "positionCode");
                if (pos != null) {
                    Doc position = core.store().find(POSITION, pos).orElseThrow();
                    long committed = core.incumbents(pos, null);
                    for (Doc o : core.byField(REQUISITION, "positionCode", pos)) if (!o.number().equals(d.number()) && List.of("APPROVED", "OPEN").contains(o.status())) committed += Math.max(0, Data.lng(o.data(), "openings") - hires(o.number()));
                    long free = Data.lng(position.data(), "headcount") - committed;
                    if (Data.lng(d.data(), "openings") > free) throw new PlatformException.Invalid("Position " + pos + " has " + Math.max(free, 0) + " vacancy(ies) after employees and other approved requisitions; this requisition asks for " + Data.lng(d.data(), "openings") + ".");
                }
                return d.put("approvedBy", by.username());
            }
            case "reject": return d.put("rejectionReason", Data.str(p, "reason"));
            case "post": {
                List<String> ch = new ArrayList<>();
                for (String[] c : new String[][] {{"internal", "INTERNAL"}, {"careerSite", "CAREER_SITE"}, {"jobBoard", "JOB_BOARD"}, {"social", "SOCIAL"}}) if (Data.bool(p, c[0])) ch.add(c[1]);
                if (ch.isEmpty()) throw new PlatformException.Invalid("Choose at least one channel.");
                boolean external = ch.stream().anyMatch(c -> !c.equals("INTERNAL"));
                List<String> sent = new ArrayList<>(), kept = new ArrayList<>();
                for (String c : ch) {
                    if (!c.equals("JOB_BOARD") && !c.equals("SOCIAL")) continue;
                    String desc = Data.str(d.data(), "publicDescription");
                    Doc out = core.dispatch(c, "Job posting " + d.number() + ": " + Data.str(d.data(), "title"), "Title: " + Data.str(d.data(), "title") + "\nEmployment type: " + Data.str(d.data(), "employmentType") + "\nOpenings: " + Data.lng(d.data(), "openings") + (desc == null ? "" : "\n" + desc), c.toLowerCase(), REQUISITION, d.number(), by.username());
                    (("SENT".equals(Data.str(out.data(), "delivery"))) ? sent : kept).add(c + " " + out.number());
                }
                String ext = !external ? "NOT_APPLICABLE" : !kept.isEmpty() ? "NOT_TRANSMITTED (" + String.join(", ", kept) + " recorded as outbound requests; no job-board or social integration, approvals A-22 and A-600)"
                        : !sent.isEmpty() ? "SENT (" + String.join(", ", sent) + ")" : "NOT_TRANSMITTED (no job-board or social channel chosen; the hosted career site shows the job once the site is published; approval A-22)";
                return d.put("channels", String.join(", ", ch)).put("postedOn", core.today().toString()).put("externalPublishing", ext);
            }
            case "recordposting": {
                String url = Data.str(p, "url");
                if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) throw new PlatformException.Invalid("The posting URL must start with http:// or https://.");
                long cost = p.get("cost") == null ? 0 : Data.lng(p, "cost");
                if (cost < 0) throw new PlatformException.Invalid("The posting cost cannot be negative.");
                List<Object> all = new ArrayList<>();
                Object prev = d.data().get("manualPostings");
                if (prev instanceof List<?> l) all.addAll(l);
                all.add(Data.mapOf("board", Data.str(p, "board"), "url", url, "cost", cost, "postedOn", Data.str(p, "postedOn") == null ? core.today().toString() : Data.str(p, "postedOn"), "recordedBy", by.username()));
                long total = 0;
                for (Object o : all) total += Data.lng((Map<String, Object>) o, "cost");
                return d.put("manualPostings", all).put("manualPostingCost", total);
            }
            default: return d;
        }
    }

    // ---- candidates ---------------------------------------------------------------------------------------------------------------------------

    private Doc candidate(Doc d) {
        List<String> errors = new ArrayList<>();
        String email = Data.str(d.data(), "email");
        if (!EMAIL.matcher(email).matches()) errors.add("The email address is not valid.");
        else for (Doc o : core.all(CANDIDATE)) if (!o.number().equals(d.number()) && email.equalsIgnoreCase(Data.str(o.data(), "email"))) errors.add("Candidate " + o.number() + " already has this email address.");
        LocalDate last = null;
        List<Map<String, Object>> lines = Data.lines(d.data());
        for (int i = 0; i < lines.size(); i++) {
            LocalDate c = HcmCore.date(Data.str(lines.get(i), "contactDate"));
            if (c.isAfter(core.today())) errors.add("Contact " + (i + 1) + " is dated in the future.");
            if (last == null || c.isAfter(last)) last = c;
        }
        if (!errors.isEmpty()) {
            boolean dup = errors.stream().anyMatch(e -> e.contains("already has this email"));
            if (dup && errors.size() == 1) throw new PlatformException.Conflict(errors.get(0));
            throw new PlatformException.Invalid(errors);
        }
        return last == null ? d : d.put("lastContact", last.toString());
    }

    private Doc candidateAct(Doc d) {
        for (Doc a : core.byField(APPLICATION, "candidate", d.number())) if (List.of("APPLIED", "SCREENING", "INTERVIEW", "OFFER").contains(a.status())) throw new PlatformException.Conflict("Application " + a.number() + " is still in progress; reject or withdraw it first.");
        return d;
    }

    // ---- applications ---------------------------------------------------------------------------------------------------------------------------

    private Doc application(Doc d, boolean creating) {
        if (!creating) return d;
        Doc cand = core.store().find(CANDIDATE, Data.str(d.data(), "candidate")).orElseThrow();
        Doc req = core.store().find(REQUISITION, Data.str(d.data(), "requisition")).orElseThrow();
        if (!List.of("POOL", "ACTIVE").contains(cand.status())) throw new PlatformException.Invalid("Candidate " + cand.number() + " is " + cand.status() + " and cannot apply.");
        if (!"OPEN".equals(req.status())) throw new PlatformException.Invalid("Requisition " + req.number() + " is " + req.status() + "; applications are taken only while it is OPEN.");
        for (Doc o : core.byField(APPLICATION, "candidate", cand.number())) if (req.number().equals(Data.str(o.data(), "requisition"))) throw new PlatformException.Conflict("Candidate " + cand.number() + " already applied to " + req.number() + " (" + o.number() + ").");
        HcmCore.date(Data.str(d.data(), "appliedOn"));
        if ("POOL".equals(cand.status())) core.save(cand.withStatus("ACTIVE"), "system");
        return d;
    }

    private List<Doc> scorecardsOf(String application, String status) {
        List<Doc> out = new ArrayList<>();
        for (Doc i : core.byField(INTERVIEW, "application", application)) for (Doc s : core.byField(SCORECARD, "interview", i.number())) if (status == null || status.equals(s.status())) out.add(s);
        return out;
    }

    private Doc applicationAct(Doc d, String action, Map<String, Object> p, Principal by) {
        switch (action) {
            case "offerstage": {
                long need = core.config().number(HcmModuleConfig.Keys.MIN_SCORECARDS, null), have = scorecardsOf(d.number(), "SUBMITTED").size();
                if (have < need) throw new PlatformException.Invalid("The offer stage needs " + need + " submitted interview scorecard(s); there are " + have + ".");
                return d;
            }
            case "hire": return hire(d, p, by);
            case "reject": return d.put("rejectionReason", Data.str(p, "reason"));
            default: return d;
        }
    }

    private Doc hire(Doc app, Map<String, Object> p, Principal by) {
        Doc offer = core.byField(OFFER, "application", app.number()).stream().filter(o -> "ACCEPTED".equals(o.status())).findFirst().orElseThrow(() -> new PlatformException.Invalid("There is no accepted offer for this application."));
        Doc req = core.store().find(REQUISITION, Data.str(app.data(), "requisition")).orElseThrow();
        Doc cand = core.store().find(CANDIDATE, Data.str(app.data(), "candidate")).orElseThrow();
        if (!"OPEN".equals(req.status())) throw new PlatformException.Invalid("Requisition " + req.number() + " is " + req.status() + ".");
        if (hires(req.number()) >= Data.lng(req.data(), "openings")) throw new PlatformException.Conflict("All " + Data.lng(req.data(), "openings") + " opening(s) of " + req.number() + " are filled.");
        Map<String, Object> e = Data.mapOf("name", Data.str(cand.data(), "name"), "companyCode", Data.str(req.data(), "companyCode"), "costCentre", Data.str(p, "costCentre") != null ? Data.str(p, "costCentre") : Data.str(req.data(), "costCentre"),
                "position", Data.str(offer.data(), "jobTitle"), "employmentType", Data.str(offer.data(), "employmentType"), "joiningDate", Data.str(offer.data(), "startDate"), "manager", Data.str(req.data(), "hiringManager"), "email", Data.str(cand.data(), "email"),
                "sourceApplication", app.number());
        if (Data.str(req.data(), "positionCode") != null) e.put("positionCode", Data.str(req.data(), "positionCode"));
        if (Data.str(cand.data(), "phone") != null) e.put("phone", Data.str(cand.data(), "phone"));
        if (Data.str(offer.data(), "contractEnd") != null) e.put("contractEnd", Data.str(offer.data(), "contractEnd"));
        Doc probe = new Doc(0, EMPLOYEE, "?", Data.str(e, "companyCode"), "ACTIVE", null, null, null, 0, e, by.username(), core.now(), by.username(), core.now(), 0);
        people.employeeValidate(probe, true);
        Doc emp = core.insert(EMPLOYEE, "ACTIVE", Data.str(e, "companyCode"), e, by.username());
        Doc ruled = rules.onSave(emp, by);
        if (ruled != emp) emp = core.save(ruled, by.username());
        people.history(emp.number(), Data.str(offer.data(), "startDate"), "HIRE", "Hired from application " + app.number() + " as " + Data.str(offer.data(), "jobTitle"), by.username());
        rewards.recordSalary(emp.number(), Data.str(offer.data(), "startDate"), Data.str(offer.data(), "payGrade"), offer.amount(), Data.str(offer.data(), "currency"), "HIRE", by.username());
        Doc onb = core.insert(ONBOARDING, "PREBOARDING", null, Data.mapOf("employee", emp.number()), by.username());
        Doc onbFull = onboarding.save(onb, by, true);
        core.save(onbFull, by.username());
        if ("POOL".equals(cand.status()) || "ACTIVE".equals(cand.status())) core.save(core.store().find(CANDIDATE, cand.number()).orElseThrow().withStatus("HIRED"), by.username());
        if (hires(req.number()) + 1 >= Data.lng(req.data(), "openings")) core.save(core.store().find(REQUISITION, req.number()).orElseThrow().withStatus("FILLED"), by.username());
        return app.put("employee", emp.number()).put("onboarding", onb.number()).put("hiredOn", core.today().toString());
    }

    // ---- interviews and scorecards -----------------------------------------------------------------------------------------------------------

    private static int minutes(String hhmm) { LocalTime t = LocalTime.parse(hhmm); return t.getHour() * 60 + t.getMinute(); }

    private Doc interview(Doc d) {
        List<String> errors = new ArrayList<>();
        Doc app = core.store().find(APPLICATION, Data.str(d.data(), "application")).orElseThrow();
        if (!List.of("SCREENING", "INTERVIEW").contains(app.status())) errors.add("Application " + app.number() + " is " + app.status() + "; interviews are scheduled while it is in screening or interviews.");
        Doc who = core.employee(Data.str(d.data(), "interviewer"));
        if (!"ACTIVE".equals(who.status())) errors.add("The interviewer has left the company.");
        LocalDate day = HcmCore.date(Data.str(d.data(), "scheduledDate"));
        String time = Data.str(d.data(), "startTime");
        long dur = Data.lng(d.data(), "durationMinutes");
        if (!TIME.matcher(time).matches()) errors.add("The start time looks like 09:30.");
        if (dur < 15 || dur > 480) errors.add("The duration is between 15 and 480 minutes.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        int start = minutes(time), end = start + (int) dur;
        for (Doc o : core.all(INTERVIEW, "SCHEDULED")) {
            if (o.number().equals(d.number()) || !day.toString().equals(Data.str(o.data(), "scheduledDate"))) continue;
            int os = minutes(Data.str(o.data(), "startTime")), oe = os + (int) Data.lng(o.data(), "durationMinutes");
            if (start < oe && os < end) {
                if (Data.str(d.data(), "interviewer").equals(Data.str(o.data(), "interviewer"))) throw new PlatformException.Conflict("The interviewer is already booked in " + o.number() + " at " + Data.str(o.data(), "startTime") + ".");
                if (Data.str(d.data(), "application").equals(Data.str(o.data(), "application"))) throw new PlatformException.Conflict("The candidate already has " + o.number() + " at that time.");
            }
        }
        for (Doc l : core.byField(LEAVEREQUEST_KIND, "employee", who.number()))
            if ("APPROVED".equals(l.status()) && !day.isBefore(LocalDate.parse(Data.str(l.data(), "fromDate"))) && !day.isAfter(LocalDate.parse(Data.str(l.data(), "toDate")))) throw new PlatformException.Conflict("The interviewer is on approved leave on " + day + " (" + l.number() + ").");
        return d;
    }

    private static final String LEAVEREQUEST_KIND = LEAVE;

    private Doc scorecard(Doc d, Principal by) {
        List<String> errors = new ArrayList<>();
        Doc iv = core.store().find(INTERVIEW, Data.str(d.data(), "interview")).orElseThrow();
        if ("CANCELLED".equals(iv.status())) errors.add("The interview was cancelled.");
        String who = Data.str(iv.data(), "interviewer");
        Doc me = core.employeeOf(by).orElse(null);
        if ((me == null || !me.number().equals(who)) && !core.isAll(by)) throw new PlatformException.Forbidden("Only the interviewer (" + who + ") fills in this scorecard.");
        for (Doc o : core.byField(SCORECARD, "interview", iv.number())) if (!o.number().equals(d.number())) throw new PlatformException.Conflict("Scorecard " + o.number() + " already exists for this interview.");
        BigDecimal sum = BigDecimal.ZERO;
        int n = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            n++;
            long r = Data.lng(l, "rating");
            if (r < 1 || r > 5) errors.add("Line " + n + ": the rating is from 1 to 5.");
            sum = sum.add(BigDecimal.valueOf(r));
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.put("interviewer", who).put("average", sum.divide(BigDecimal.valueOf(n), 2, RoundingMode.HALF_UP).toPlainString());
    }

    /** The hiring team's view of one application. Other interviewers' scorecards stay hidden until the caller has submitted their own (HR sees all). */
    public Map<String, Object> summary(String applicationNumber, Principal by) {
        Doc app = core.store().find(APPLICATION, applicationNumber).orElseThrow(() -> new PlatformException.NotFound("Application " + applicationNumber + " not found."));
        Doc me = core.employeeOf(by).orElse(null);
        List<Doc> cards = scorecardsOf(applicationNumber, null);
        boolean mineDone = me != null && cards.stream().anyMatch(c -> "SUBMITTED".equals(c.status()) && me.number().equals(Data.str(c.data(), "interviewer")));
        List<Object> rows = new ArrayList<>();
        BigDecimal sum = BigDecimal.ZERO;
        long counted = 0;
        Map<String, Long> recs = new LinkedHashMap<>();
        for (Doc c : cards) {
            boolean own = me != null && me.number().equals(Data.str(c.data(), "interviewer"));
            boolean show = own || core.isAll(by) || mineDone;
            if ("SUBMITTED".equals(c.status()) && (show)) { sum = sum.add(new BigDecimal(Data.str(c.data(), "average"))); counted++; recs.merge(Data.str(c.data(), "recommendation"), 1L, Long::sum); }
            rows.add(show ? Data.mapOf("scorecard", c.number(), "interview", Data.str(c.data(), "interview"), "interviewer", Data.str(c.data(), "interviewer"), "status", c.status(), "recommendation", Data.str(c.data(), "recommendation"), "average", Data.str(c.data(), "average"))
                    : Data.mapOf("scorecard", c.number(), "interview", Data.str(c.data(), "interview"), "status", c.status(), "hidden", true));
        }
        return Data.mapOf("application", applicationNumber, "stage", app.status(), "candidate", Data.str(app.data(), "candidate"), "requisition", Data.str(app.data(), "requisition"), "interviews", core.byField(INTERVIEW, "application", applicationNumber).size(),
                "scorecards", rows, "averageRating", counted == 0 ? null : sum.divide(BigDecimal.valueOf(counted), 2, RoundingMode.HALF_UP).toPlainString(), "recommendations", recs, "othersHiddenUntilYouSubmit", !mineDone && !core.isAll(by));
    }

    // ---- offers ------------------------------------------------------------------------------------------------------------------------------------

    private Doc offer(Doc d, boolean creating) {
        List<String> errors = new ArrayList<>();
        Doc app = core.store().find(APPLICATION, Data.str(d.data(), "application")).orElseThrow();
        if (!"OFFER".equals(app.status())) errors.add("Application " + app.number() + " is " + app.status() + "; offers are made at the offer stage.");
        for (Doc o : core.byField(OFFER, "application", app.number())) if (!o.number().equals(d.number()) && List.of("DRAFT", "SUBMITTED", "APPROVED", "SENT", "ACCEPTED").contains(o.status())) errors.add("Offer " + o.number() + " is still " + o.status() + "; withdraw it first.");
        String grade = Data.str(d.data(), "payGrade");
        long base = d.amount() != 0 ? d.amount() : Data.lng(d.data(), "annualBase");
        if (grade != null) {
            Doc g = core.ref(R_PAY_GRADE, grade).orElseThrow();
            if (!Data.str(g.data(), "currency").equals(Data.str(d.data(), "currency"))) errors.add("Pay grade " + grade + " is in " + Data.str(g.data(), "currency") + ".");
            else if (base < Data.lng(g.data(), "minSalary") || base > Data.lng(g.data(), "maxSalary")) errors.add("The base salary is outside the range of pay grade " + grade + ".");
        }
        LocalDate expiry = HcmCore.date(Data.str(d.data(), "expiryDate")), start = HcmCore.date(Data.str(d.data(), "startDate"));
        if (creating && expiry.isBefore(core.today())) errors.add("The offer expiry date is in the past.");
        if (start.isBefore(core.today().minusDays(0)) && creating) errors.add("The start date is in the past.");
        if (!"PERMANENT".equals(Data.str(d.data(), "employmentType")) && Data.str(d.data(), "contractEnd") == null) errors.add("Contract and contingent offers need a contract end date.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    private Doc offerAct(Doc d, String action, Map<String, Object> p, Principal by) {
        switch (action) {
            case "approve":
                if (by.username().equals(d.createdBy())) throw new PlatformException.Forbidden("The person who prepared the offer cannot approve it.");
                return d.put("approvedBy", by.username());
            case "reject": return d.put("sendBackReason", Data.str(p, "reason"));
            case "send": {
                String text = letter(d);
                if (!core.channelLive("EMAIL")) return d.put("letter", text).put("letterSha256", sha256(text)).put("sentOn", core.today().toString());   // channel off: the letter is generated and handed over by hand, as before
                Doc app = core.store().find(APPLICATION, Data.str(d.data(), "application")).orElseThrow(), cand = core.store().find(CANDIDATE, Data.str(app.data(), "candidate")).orElseThrow();
                String email = Data.str(cand.data(), "email");
                if (email == null || email.isBlank()) throw new PlatformException.Invalid("The candidate has no e-mail address; add it before sending the offer.");
                Doc out = core.dispatch("EMAIL", "Offer of employment " + d.number(), text, email, OFFER, d.number(), by.username());
                if (!"SENT".equals(Data.str(out.data(), "delivery")))
                    throw new PlatformException.Conflict("The offer was not e-mailed (" + Data.str(out.data(), "result") + "). It stays Approved. The failure is in the mail delivery log (Admin Console); send again once it is fixed.");
                return d.put("letter", text).put("letterSha256", sha256(text)).put("sentOn", core.today().toString()).put("emailedTo", email);
            }
            case "accept": {
                LocalDate on = HcmCore.date(Data.str(p, "acceptedOn"));
                if (on.isAfter(LocalDate.parse(Data.str(d.data(), "expiryDate")))) throw new PlatformException.Conflict("The offer expired on " + Data.str(d.data(), "expiryDate") + ".");
                String signed = Data.str(p, "signedName") == null ? "" : Data.str(p, "signedName").trim();
                if (signed.isEmpty()) throw new PlatformException.Invalid(List.of("Click to sign needs the typed name of the candidate."));
                String letterText = Data.str(d.data(), "letter") == null ? letter(d) : Data.str(d.data(), "letter");
                Map<String, Object> ev = Data.mapOf("method", "CLICK_TO_SIGN", "signedName", signed, "recordedBy", by.username(), "recordedAt", java.time.Instant.now().toString(),
                        "letterSha256", sha256(letterText), "label", ACCEPTANCE_LABEL);
                return d.put("acceptedOn", on.toString()).put("acceptance", ev);
            }
            case "decline": return d.put("declineReason", Data.str(p, "reason") == null ? "" : Data.str(p, "reason"));
            default: return d;
        }
    }

    public static final String ACCEPTANCE_LABEL = "Click-to-sign acceptance recorded as evidence: typed name, signed-in user, time and SHA-256 of the letter text. Not a qualified electronic signature; Legal confirms enforceability and stamp duty (A-602, A-26, Q-LGL-03).";

    static String sha256(String text) {
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (byte x : h) b.append(String.format("%02x", x));
            return b.toString();
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    /** Re-checks the stored acceptance evidence: the letter kept on the offer still hashes to the digest recorded when it was accepted. */
    public Map<String, Object> verifyAcceptance(String number) {
        Doc o = core.store().find("OFFER", number).orElseThrow(() -> new PlatformException.NotFound("Offer " + number + " not found."));
        Object ev = o.data().get("acceptance");
        if (!(ev instanceof Map<?, ?> m)) return Data.mapOf("offer", number, "status", o.status(), "evidence", false, "label", ACCEPTANCE_LABEL);
        String letterText = Data.str(o.data(), "letter");
        String now = letterText == null ? null : sha256(letterText);
        boolean ok = now != null && now.equals(String.valueOf(m.get("letterSha256")));
        return Data.mapOf("offer", number, "status", o.status(), "evidence", true, "signedName", m.get("signedName"), "recordedBy", m.get("recordedBy"), "recordedAt", m.get("recordedAt"),
                "recordedDigest", m.get("letterSha256"), "currentDigest", now, "digestMatches", ok, "label", ACCEPTANCE_LABEL);
    }

    /** Text of the offer letter from the configured template (placeholder wording by default). No PDF, no e-signature (A-22). */
    public String letter(Doc offer) {
        Doc app = core.store().find(APPLICATION, Data.str(offer.data(), "application")).orElseThrow();
        Doc cand = core.store().find(CANDIDATE, Data.str(app.data(), "candidate")).orElseThrow();
        Doc req = core.store().find(REQUISITION, Data.str(app.data(), "requisition")).orElseThrow();
        String t = core.config().string(HcmModuleConfig.Keys.OFFER_TEMPLATE, null);
        return t.replace("{candidate}", Data.str(cand.data(), "name")).replace("{title}", Data.str(offer.data(), "jobTitle")).replace("{salary}", BigDecimal.valueOf(Data.lng(offer.data(), "annualBase"), 2).toPlainString())
                .replace("{currency}", Data.str(offer.data(), "currency")).replace("{startDate}", Data.str(offer.data(), "startDate")).replace("{expiry}", Data.str(offer.data(), "expiryDate")).replace("{company}", Data.str(req.data(), "companyCode"));
    }

    /** Applications that came through a career site (HCM-009): totals by status and by job, and the share that reached an offer or a hire. Counts only what the pipeline holds; page views are not tracked. */
    public Map<String, Object> careerSiteFunnel(String siteNumber) {
        core.store().find(CAREERSITE, siteNumber).orElseThrow(() -> new PlatformException.NotFound("Career site " + siteNumber + " not found."));
        Map<String, Long> byStatus = new java.util.TreeMap<>(), byJob = new java.util.TreeMap<>();
        long total = 0, offered = 0, hired = 0;
        for (Doc a : core.byField(APPLICATION, "careerSite", siteNumber)) {
            total++;
            byStatus.merge(a.status(), 1L, Long::sum);
            byJob.merge(Data.str(a.data(), "requisition"), 1L, Long::sum);
            if ("OFFER".equals(a.status())) offered++;
            if ("HIRED".equals(a.status())) hired++;
        }
        List<Object> st = new ArrayList<>(), jb = new ArrayList<>();
        byStatus.forEach((k, v) -> st.add(Data.mapOf("status", k, "applications", v)));
        byJob.forEach((k, v) -> jb.add(Data.mapOf("requisition", k, "applications", v)));
        return Data.mapOf("site", siteNumber, "applications", total, "byStatus", st, "byRequisition", jb, "atOfferStage", offered, "hired", hired, "hireRatePct", HcmCore.pct(hired, total), "note", "Page views are not tracked (no analytics script or cookie is used).");
    }
}
