package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmB1Kinds.*;
import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.hcm.internal.config.HcmB1Config;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/** Wave B1 talent: HCM-083 training requests, 082 learning plans, 092 mentoring, 075 360 feedback, 078 improvement plans, 077 project feedback, 060 referrals. Thresholds and amounts are configuration (A-21). */
@Service
public class B1TalentService implements KindService {
    private static final Set<String> OWN = Set.of(TRAINREQ, LEARNPLAN, MENTORSHIP, FB360, FB360RESP, PIP, PROJFEEDBACK, REFERRAL);
    private final HcmCore core;
    private final ScopeService scope;

    public B1TalentService(HcmCore core, ScopeService scope) { this.core = core; this.scope = scope; }

    @Override public Set<String> kinds() { return OWN; }

    private boolean self(Principal by, String employee) { return scope.isSelf(by, employee); }

    /** The person themselves, their manager side, or HR. */
    private void ownTeamOrHr(Principal by, String employee, String what) {
        if (core.isAll(by) || self(by, employee) || scope.canSeeEmployee(by, employee)) return;
        throw new PlatformException.Forbidden("You can " + what + " for yourself or your team; HR for anyone.");
    }

    private void decide(Doc d, Principal by) {
        String emp = Data.str(d.data(), "employee");
        if (self(by, emp)) throw new PlatformException.Forbidden("You cannot decide your own request.");
        if (!core.isAll(by) && !core.teamFor(by, "hcm." + d.kind()).contains(emp)) throw new PlatformException.Forbidden("You decide only for your own team.");
    }

    @Override public Doc save(Doc d, Principal by, boolean creating) {
        B1Gate.require(core, d.kind());
        return switch (d.kind()) {
            case TRAINREQ -> trainSave(d, by, creating);
            case LEARNPLAN -> { core.activeEmployee(Data.str(d.data(), "employee")); refOk(R_CURRICULUM, Data.str(d.data(), "curriculum")); if (creating) ownTeamOrHr(by, Data.str(d.data(), "employee"), "plan learning"); yield d; }
            case MENTORSHIP -> mentorSave(d);
            case FB360 -> fbSave(d, by);
            case FB360RESP -> respSave(d, by, creating);
            case PIP -> pipSave(d, by, creating);
            case PROJFEEDBACK -> pfSave(d, by, creating);
            default -> referralSave(d, by, creating);
        };
    }

    @Override public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        B1Gate.require(core, d.kind());
        return switch (d.kind()) {
            case TRAINREQ -> trainAct(d, action, p, by);
            case MENTORSHIP -> mentorAct(d, action, p);
            case REFERRAL -> referralAct(d, action);
            case PIP -> { String emp = Data.str(d.data(), "employee"); if (self(by, emp)) throw new PlatformException.Forbidden("You cannot close your own plan."); ownTeamOrHr(by, emp, "close a plan"); yield d.put("outcome", Data.str(p, "outcome")); }
            default -> d;
        };
    }

    private void refOk(String kind, String code) { if (code != null && core.ref(kind, code).isEmpty()) throw new PlatformException.Invalid(kind + " " + code + " does not exist."); }

    // ---- training (HCM-083) ----
    private Doc trainSave(Doc d, Principal by, boolean creating) {
        core.activeEmployee(Data.str(d.data(), "employee"));
        refOk(R_TRAINING_VENDOR, Data.str(d.data(), "vendor")); refOk(R_TRAINING_BUDGET, Data.str(d.data(), "budget"));
        if (creating) ownTeamOrHr(by, Data.str(d.data(), "employee"), "request training");
        if (Data.str(d.data(), "startDate") != null && Data.str(d.data(), "endDate") != null && LocalDate.parse(Data.str(d.data(), "endDate")).isBefore(LocalDate.parse(Data.str(d.data(), "startDate")))) throw new PlatformException.Invalid("The end date is before the start date.");
        if (d.data().get("costMinor") != null && Data.lng(d.data(), "costMinor") < 0) throw new PlatformException.Invalid("The cost cannot be negative.");
        return d;
    }

    private Doc trainAct(Doc d, String action, Map<String, Object> p, Principal by) {
        if ("cancel".equals(action)) { ownTeamOrHr(by, Data.str(d.data(), "employee"), "cancel"); return d; }
        decideOrComplete(d, action, by);
        if ("reject".equals(action)) return d;
        if ("complete".equals(action)) return d.put("completedOn", Data.str(p, "completedOn"));
        String budget = Data.str(d.data(), "budget");
        if (budget != null && core.config().bool(HcmB1Config.TRAIN_BUDGET_CHECK, null)) {
            long cap = Data.lng(core.ref(R_TRAINING_BUDGET, budget).orElseThrow().data(), "amountMinor");
            long used = budgetUsed(budget, d.number()) + Data.lng(d.data(), "costMinor");
            if (used > cap) throw new PlatformException.Conflict("Budget " + budget + " would be exceeded: " + used + " of " + cap + " (minor units). An authorised person raises the budget first.");
        }
        return d;
    }

    private void decideOrComplete(Doc d, String action, Principal by) { if (!"complete".equals(action)) decide(d, by); else if (!core.isAll(by) && !by.has("hcm.trainreq.complete")) throw new PlatformException.Forbidden("Not allowed."); }

    private long budgetUsed(String budget, String except) {
        long n = 0;
        for (Doc t : core.byField(TRAINREQ, "budget", budget)) if (!t.number().equals(except) && List.of("APPROVED", "COMPLETED").contains(t.status())) n += t.data().get("costMinor") == null ? 0 : Data.lng(t.data(), "costMinor");
        return n;
    }

    public List<Map<String, Object>> trainingReport() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc b : core.refs(R_TRAINING_BUDGET)) {
            long cap = Data.lng(b.data(), "amountMinor"), used = budgetUsed(b.number(), "");
            rows.add(Data.mapOf("budget", b.number(), "name", Data.str(b.data(), "name"), "year", Data.lng(b.data(), "year"), "budgetMinor", cap, "committedMinor", used, "remainingMinor", cap - used));
        }
        return rows;
    }

    // ---- mentoring (HCM-092) ----
    private Doc mentorSave(Doc d) {
        String mentor = Data.str(d.data(), "mentor"), mentee = Data.str(d.data(), "mentee");
        core.activeEmployee(mentor); core.activeEmployee(mentee);
        if (mentor.equals(mentee)) throw new PlatformException.Invalid("A person cannot mentor themselves.");
        if (mentee.equals(Data.str(core.employee(mentor).data(), "manager"))) throw new PlatformException.Invalid("A mentor cannot be the mentee's report; choose someone else.");
        return d;
    }

    private Doc mentorAct(Doc d, String action, Map<String, Object> p) {
        if ("activate".equals(action)) {
            String mentor = Data.str(d.data(), "mentor");
            long active = core.byField(MENTORSHIP, "mentor", mentor).stream().filter(m -> "ACTIVE".equals(m.status()) && !m.number().equals(d.number())).count();
            if (active >= capacity(mentor)) throw new PlatformException.Conflict("Mentor " + mentor + " already has " + active + " mentee(s), the most allowed.");
            return d.put("startDate", Data.str(p, "startDate"));
        }
        return d.put("endDate", Data.str(p, "endDate"));
    }

    private long capacity(String mentor) {
        Doc prof = core.ref(R_MENTOR_PROFILE, mentor).orElse(null);
        if (prof != null && prof.data().get("maxMentees") != null) return Data.lng(prof.data(), "maxMentees");
        long c = core.config().number(HcmB1Config.MENTOR_MAX, null);
        return c > 0 ? c : 2;
    }

    /** Mentors whose areas include the wanted one and who have room, fewest mentees first. */
    public List<Map<String, Object>> mentorMatch(String area, String mentee) {
        B1Gate.require(core, MENTORSHIP);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc p : core.refs(R_MENTOR_PROFILE)) {
            String m = p.number();
            if (m.equals(mentee) || !HcmCore.csv(Data.str(p.data(), "areas").toLowerCase()).contains(area.toLowerCase().trim())) continue;
            Doc e = core.store().find(EMPLOYEE, m).orElse(null);
            if (e == null || !"ACTIVE".equals(e.status()) || m.equals(Data.str(core.employee(mentee).data(), "manager"))) continue;
            long active = core.byField(MENTORSHIP, "mentor", m).stream().filter(x -> "ACTIVE".equals(x.status())).count();
            if (active < capacity(m)) out.add(Data.mapOf("mentor", m, "name", Data.str(e.data(), "name"), "activeMentees", active, "capacity", capacity(m)));
        }
        out.sort(Comparator.comparing((Map<String, Object> r) -> Data.lng(r, "activeMentees")).thenComparing(r -> String.valueOf(r.get("mentor"))));
        return out;
    }

    // ---- 360 feedback (HCM-075) ----
    private Doc fbSave(Doc d, Principal by) {
        String subject = Data.str(d.data(), "employee");
        core.activeEmployee(subject);
        List<String> raters = HcmCore.csv(Data.str(d.data(), "raters"));
        if (raters.contains(subject)) throw new PlatformException.Invalid("The person being reviewed cannot rate themselves in a 360 round.");
        for (String r : raters) core.activeEmployee(r);
        long min = core.config().number(HcmB1Config.FB360_MIN_RATERS, null);
        if (raters.size() < Math.max(min, 1)) throw new PlatformException.Invalid("At least " + Math.max(min, 1) + " raters are needed so that answers stay anonymous (hcm.feedback360.min_raters).");
        return d;
    }

    private Doc respSave(Doc d, Principal by, boolean creating) {
        if (!creating) throw new PlatformException.Invalid("An answer cannot be changed after it is given.");
        Doc round = core.store().find(FB360, Data.str(d.data(), "feedback")).orElseThrow(() -> new PlatformException.Invalid("Round does not exist."));
        if (!"OPEN".equals(round.status())) throw new PlatformException.Conflict("The round is closed.");
        Doc me = core.employeeOf(by).orElseThrow(() -> new PlatformException.Forbidden("Only a rater with an employee record can answer."));
        if (!HcmCore.csv(Data.str(round.data(), "raters")).contains(me.number())) throw new PlatformException.Forbidden("You are not a rater of this round.");
        for (Doc o : core.byField(FB360RESP, "feedback", round.number())) if (me.number().equals(Data.str(o.data(), "rater"))) throw new PlatformException.Conflict("You have already answered this round.");
        long score = Data.lng(d.data(), "score");
        if (score < 1 || score > 5) throw new PlatformException.Invalid("The score is 1 to 5.");
        return d.put("rater", me.number());
    }

    /** Average score and comments without rater identity; refused while fewer than hcm.feedback360.min_raters answered. */
    public Map<String, Object> fbResults(String round) {
        Doc r = core.store().find(FB360, round).orElseThrow(() -> new PlatformException.Invalid("Round " + round + " does not exist."));
        List<Doc> answers = core.byField(FB360RESP, "feedback", round);
        long min = Math.max(1, core.config().number(HcmB1Config.FB360_MIN_RATERS, null));
        if (answers.size() < min) throw new PlatformException.Conflict("Only " + answers.size() + " answer(s) so far; results are shown from " + min + " so that nobody can be identified.");
        double avg = answers.stream().mapToLong(a -> Data.lng(a.data(), "score")).average().orElse(0);
        List<String> comments = answers.stream().map(a -> Data.str(a.data(), "comment")).filter(c -> c != null && !c.isBlank()).sorted().toList();   // sorted so the order does not reveal who answered first
        return Data.mapOf("round", round, "employee", Data.str(r.data(), "employee"), "answers", (long) answers.size(), "averageScore", Math.round(avg * 100) / 100.0, "comments", comments);
    }

    // ---- improvement plan (HCM-078) ----
    private Doc pipSave(Doc d, Principal by, boolean creating) {
        String emp = Data.str(d.data(), "employee");
        core.activeEmployee(emp);
        if (creating) { if (self(by, emp)) throw new PlatformException.Forbidden("You cannot open a plan for yourself."); ownTeamOrHr(by, emp, "open a plan"); }
        if (LocalDate.parse(Data.str(d.data(), "endDate")).isBefore(LocalDate.parse(Data.str(d.data(), "startDate")))) throw new PlatformException.Invalid("The review date is before the start date.");
        if (creating) for (Doc o : core.byField(PIP, "employee", emp)) if ("ACTIVE".equals(o.status())) throw new PlatformException.Conflict("An improvement plan (" + o.number() + ") is already active for " + emp + ".");
        return d;
    }

    // ---- project feedback (HCM-077) ----
    private Doc pfSave(Doc d, Principal by, boolean creating) {
        if (!creating) throw new PlatformException.Invalid("Project feedback cannot be changed after it is given.");
        String emp = Data.str(d.data(), "employee");
        core.activeEmployee(emp);
        Doc me = core.employeeOf(by).orElseThrow(() -> new PlatformException.Forbidden("Only an employee can give project feedback."));
        if (me.number().equals(emp)) throw new PlatformException.Invalid("You cannot rate yourself.");
        long r = Data.lng(d.data(), "rating");
        if (r < 1 || r > 5) throw new PlatformException.Invalid("The rating is 1 to 5.");
        return d.put("author", me.number());
    }

    /** Inputs for a performance review: average project rating and count in the last 12 months, plus completed trainings and an open improvement plan, for the people the caller may see. */
    public List<Map<String, Object>> performanceInputs(Principal by) {
        LocalDate since = core.today().minusMonths(12);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc e : core.all(EMPLOYEE, "ACTIVE")) {
            if (!scope.canSeeEmployee(by, e.number())) continue;
            List<Doc> fb = core.byField(PROJFEEDBACK, "employee", e.number()).stream().filter(f -> !LocalDate.parse(Data.str(f.data(), "periodEnd")).isBefore(since)).toList();
            long trainings = core.byField(TRAINREQ, "employee", e.number()).stream().filter(t -> "COMPLETED".equals(t.status())).count();
            boolean pip = core.byField(PIP, "employee", e.number()).stream().anyMatch(x -> "ACTIVE".equals(x.status()));
            rows.add(Data.mapOf("employee", e.number(), "name", Data.str(e.data(), "name"), "projectFeedbackCount", (long) fb.size(), "projectRatingAverage", fb.isEmpty() ? null : Math.round(fb.stream().mapToLong(f -> Data.lng(f.data(), "rating")).average().orElse(0) * 100) / 100.0, "trainingsCompleted", trainings, "improvementPlanOpen", pip));
        }
        return rows;
    }

    // ---- referrals (HCM-060) ----
    private Doc referralSave(Doc d, Principal by, boolean creating) {
        String ref = Data.str(d.data(), "referrer");
        core.activeEmployee(ref);
        refOk(R_AGENCY, Data.str(d.data(), "agency"));
        if (creating && !core.isAll(by) && !self(by, ref)) throw new PlatformException.Forbidden("You refer people yourself; HR enters one for anyone.");
        String email = Data.str(d.data(), "candidateEmail").trim().toLowerCase();
        if (!email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) throw new PlatformException.Invalid("The candidate email is not valid.");
        if (creating) for (Doc o : core.all(REFERRAL)) if (!o.number().equals(d.number()) && !"NOT_HIRED".equals(o.status()) && email.equals(Data.str(o.data(), "candidateEmail").trim().toLowerCase()))
            throw new PlatformException.Conflict("This candidate was already referred (" + o.number() + ").");
        return d;
    }

    private Doc referralAct(Doc d, String action) {
        if (!"hire".equals(action)) return d;
        long bonus = core.config().number(HcmB1Config.REFERRAL_BONUS, null), after = core.config().number(HcmB1Config.REFERRAL_AFTER_DAYS, null);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        if (bonus > 0) { m.put("bonusMinor", String.valueOf(bonus)); m.put("bonusDueOn", core.today().plusDays(after).toString()); }
        return d.withData(m);
    }

    public Map<String, Object> referralReport() {
        Map<String, Long> byStatus = new TreeMap<>(); List<Map<String, Object>> due = new ArrayList<>();
        String today = core.today().toString();
        for (Doc r : core.all(REFERRAL)) {
            byStatus.merge(r.status(), 1L, Long::sum);
            if ("HIRED".equals(r.status()) && Data.str(r.data(), "bonusDueOn") != null && Data.str(r.data(), "bonusDueOn").compareTo(today) <= 0 && core.store().find(EMPLOYEE, Data.str(r.data(), "referrer")).map(e -> "ACTIVE".equals(e.status())).orElse(false))
                due.add(Data.mapOf("referral", r.number(), "referrer", Data.str(r.data(), "referrer"), "bonusMinor", Data.str(r.data(), "bonusMinor")));
        }
        return Data.mapOf("byStatus", byStatus, "bonusPayable", due);
    }
}
