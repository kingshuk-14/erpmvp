package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Weighted questionnaires of sourcing events (SRC-001, SRC-005): templates with sections, questions and scoring rules; responses by suppliers; automatic scoring of
 * YES/NO, number and choice answers; manual scores for free text; knock-out questions; section and total scores in basis points.
 */
@Service
public class QuestionnaireService {
    private final SrcCore core;

    public QuestionnaireService(SrcCore core) { this.core = core; }

    // ---- templates ------------------------------------------------------------------------------------------------------------------

    /** A parsed scoring rule of one question. */
    record Rule(String type, String expected, String op, BigDecimal target, Map<String, Integer> choices) {}

    static Rule parse(Map<String, Object> q, List<String> errors, String where) {
        String type = Data.str(q, "qtype"), sc = Data.str(q, "scoring");
        switch (type == null ? "" : type) {
            case "YESNO" -> {
                if (sc == null || !(sc.equalsIgnoreCase("YES") || sc.equalsIgnoreCase("NO"))) { errors.add(where + "a YES/NO question needs the expected answer YES or NO as its scoring rule."); return null; }
                return new Rule(type, sc.toUpperCase(java.util.Locale.ROOT), null, null, null);
            }
            case "NUMBER" -> {
                if (sc == null || !(sc.startsWith(">=") || sc.startsWith("<="))) { errors.add(where + "a number question needs a scoring rule like >=95 or <=30."); return null; }
                try { return new Rule(type, null, sc.substring(0, 2), new BigDecimal(sc.substring(2).trim()), null); }
                catch (NumberFormatException e) { errors.add(where + "the number in the scoring rule '" + sc + "' is not valid."); return null; }
            }
            case "CHOICE" -> {
                Map<String, Integer> m = new LinkedHashMap<>();
                if (sc != null) for (String part : sc.split(";")) {
                    String[] kv = part.split("=");
                    if (kv.length != 2) continue;
                    try { int v = Integer.parseInt(kv[1].trim()); if (v < 0 || v > 100) throw new NumberFormatException(); m.put(kv[0].trim().toUpperCase(java.util.Locale.ROOT), v); }
                    catch (NumberFormatException e) { errors.add(where + "the score of option '" + kv[0].trim() + "' must be a whole number from 0 to 100."); }
                }
                if (m.size() < 2) { errors.add(where + "a choice question needs at least two options in its scoring rule, like A=100;B=50;C=0."); return null; }
                return new Rule(type, null, null, null, m);
            }
            case "TEXT" -> { return new Rule(type, null, null, null, null); }
            default -> { errors.add(where + "unknown answer type."); return null; }
        }
    }

    public Doc saveTemplate(Doc d) {
        List<String> errors = new ArrayList<>();
        long total = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            String where = "Question " + Data.lng(l, "lineNo") + ": ";
            long w = Data.lng(l, "weight");
            if (w < 0) errors.add(where + "the weight cannot be negative.");
            total += Math.max(w, 0);
            parse(l, errors, where);
            if (Data.bool(l, "knockout") && "TEXT".equals(Data.str(l, "qtype"))) errors.add(where + "a knock-out question must be scored automatically, not by hand.");
        }
        if (total <= 0) errors.add("At least one question needs a weight above zero.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    public Doc actTemplate(Doc d, String action) {
        if ("activate".equals(action) && Data.lines(d.data()).isEmpty()) throw new PlatformException.Invalid("A questionnaire without questions cannot be activated.");
        return d;
    }

    /** The questions of a template as they are copied into an event: numbered, with their rules. */
    public List<Map<String, Object>> snapshot(Doc template) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(template.data())) {
            out.add(Data.mapOf("qNo", Data.lng(l, "lineNo"), "section", Data.str(l, "section"), "question", Data.str(l, "question"), "qtype", Data.str(l, "qtype"), "weight", Data.lng(l, "weight"),
                    "mandatory", Data.bool(l, "mandatory"), "knockout", Data.bool(l, "knockout"), "scoring", Data.str(l, "scoring") == null ? "" : Data.str(l, "scoring")));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> questions(Doc event) { return event.data().get("questions") instanceof List<?> l ? (List<Map<String, Object>>) l : List.of(); }

    // ---- responses ------------------------------------------------------------------------------------------------------------------

    public Doc saveResponse(Doc d, boolean creating) {
        Doc rfq = core.store().find(SrcDocTypes.RFQ, Data.str(d.data(), "rfq")).orElseThrow();
        List<String> errors = new ArrayList<>();
        if (!"PUBLISHED".equals(rfq.status())) errors.add("Sourcing event " + rfq.number() + " is " + rfq.status() + " and does not accept responses.");
        String vendor = Data.str(d.data(), "vendor");
        if (!SourcingService.invitees(rfq).contains(vendor)) errors.add("Vendor " + vendor + " was not invited to " + rfq.number() + ".");
        if (questions(rfq).isEmpty()) errors.add("Event " + rfq.number() + " has no questionnaire.");
        java.util.Set<Long> known = new java.util.HashSet<>(), seen = new java.util.HashSet<>();
        for (Map<String, Object> q : questions(rfq)) known.add(Data.lng(q, "qNo"));
        for (Map<String, Object> l : Data.lines(d.data())) {
            long no = Data.lng(l, "qNo");
            if (!known.contains(no)) errors.add("The questionnaire has no question " + no + ".");
            if (!seen.add(no)) errors.add("Question " + no + " is answered twice.");
        }
        for (Doc o : core.byField(SrcDocTypes.RFXRESP, "rfq", rfq.number())) {
            if (!o.number().equals(d.number()) && vendor != null && vendor.equals(Data.str(o.data(), "vendor"))) errors.add("Vendor " + vendor + " already has response " + o.number() + " for this event.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return new Doc(d.id(), d.kind(), d.number(), rfq.companyCode(), d.status(), d.partnerId(), d.docDate(), d.currency(), d.amount(), put(d.data(), "companyCode", rfq.companyCode()), d.createdBy(), d.createdAt(), d.updatedBy(), d.updatedAt(), d.version());
    }

    private static Map<String, Object> put(Map<String, Object> m, String k, Object v) { Map<String, Object> c = new LinkedHashMap<>(m); c.put(k, v); return c; }

    private static Map<Long, String> answers(Doc resp) {
        Map<Long, String> a = new TreeMap<>();
        for (Map<String, Object> l : Data.lines(resp.data())) if (Data.str(l, "answer") != null) a.put(Data.lng(l, "qNo"), Data.str(l, "answer"));
        return a;
    }

    /** Auto score 0..100 of one answer, or null if it is scored by hand (free text) or unanswered. */
    static Integer autoScore(Map<String, Object> q, String answer, List<String> errors) {
        List<String> local = new ArrayList<>();
        Rule r = parse(q, local, "");
        if (r == null || answer == null) return null;
        long no = Data.lng(q, "qNo");
        switch (r.type()) {
            case "YESNO" -> {
                String a = answer.trim().toUpperCase(java.util.Locale.ROOT);
                if (!a.equals("YES") && !a.equals("NO")) { errors.add("Question " + no + ": answer YES or NO."); return null; }
                return a.equals(r.expected()) ? 100 : 0;
            }
            case "NUMBER" -> {
                try {
                    int c = new BigDecimal(answer.trim()).compareTo(r.target());
                    return (r.op().equals(">=") ? c >= 0 : c <= 0) ? 100 : 0;
                } catch (NumberFormatException e) { errors.add("Question " + no + ": answer with a number."); return null; }
            }
            case "CHOICE" -> {
                Integer v = r.choices().get(answer.trim().toUpperCase(java.util.Locale.ROOT));
                if (v == null) { errors.add("Question " + no + ": choose one of " + r.choices().keySet() + "."); return null; }
                return v;
            }
            default -> { return null; }
        }
    }

    @Transactional
    public Doc actResponse(Doc d, String action, Principal by) {
        Doc rfq = core.store().find(SrcDocTypes.RFQ, Data.str(d.data(), "rfq")).orElseThrow();
        switch (action) {
            case "submit" -> {
                if (!"PUBLISHED".equals(rfq.status())) throw new PlatformException.Conflict("Sourcing event " + rfq.number() + " is " + rfq.status() + "; responses can no longer be submitted.");
                if (SrcCore.date(Data.str(rfq.data(), "deadline")).isBefore(core.today())) throw new PlatformException.Invalid("The response deadline of " + rfq.number() + " has passed.");
                List<String> errors = new ArrayList<>();
                Map<Long, String> ans = answers(d);
                Map<String, Object> scores = new LinkedHashMap<>();
                List<Long> manual = new ArrayList<>();
                for (Map<String, Object> q : questions(rfq)) {
                    long no = Data.lng(q, "qNo");
                    String a = ans.get(no);
                    if (a == null && Data.bool(q, "mandatory")) errors.add("Question " + no + " (" + Data.str(q, "question") + ") must be answered.");
                    Integer s = autoScore(q, a, errors);
                    if (s != null) scores.put(String.valueOf(no), s);
                    else if ("TEXT".equals(Data.str(q, "qtype")) && a != null) manual.add(no);
                    else if (a == null) scores.put(String.valueOf(no), 0);
                }
                if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
                return d.put("autoScores", scores).put("pendingManual", manual).put("submittedAt", core.now().toString());
            }
            case "score" -> {
                @SuppressWarnings("unchecked") Map<String, Object> scores = new LinkedHashMap<>(d.data().get("autoScores") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of());
                @SuppressWarnings("unchecked") Map<String, Object> manual = d.data().get("manualScores") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
                List<String> open = new ArrayList<>();
                @SuppressWarnings("unchecked") List<Object> pending = d.data().get("pendingManual") instanceof List<?> l ? (List<Object>) l : List.of();
                for (Object p : pending) if (!manual.containsKey(String.valueOf(p))) open.add(String.valueOf(p));
                if (!open.isEmpty()) throw new PlatformException.Invalid("Score the free-text questions " + open + " first.");
                scores.putAll(manual);
                long sumW = 0, sumWS = 0;
                Map<String, long[]> sections = new LinkedHashMap<>();
                List<Long> knocked = new ArrayList<>();
                for (Map<String, Object> q : questions(rfq)) {
                    long w = Data.lng(q, "weight"), no = Data.lng(q, "qNo");
                    long s = scores.get(String.valueOf(no)) == null ? 0 : Data.lng(scores, String.valueOf(no));
                    sumW += w; sumWS += w * s;
                    long[] sec = sections.computeIfAbsent(Data.str(q, "section"), k -> new long[2]);
                    sec[0] += w; sec[1] += w * s;
                    if (Data.bool(q, "knockout") && s == 0) knocked.add(no);
                }
                long total = sumW == 0 ? 0 : (sumWS * 100 + sumW / 2) / sumW;
                Map<String, Object> secOut = new LinkedHashMap<>();
                sections.forEach((k, v) -> secOut.put(k, v[0] == 0 ? 0L : (v[1] * 100 + v[0] / 2) / v[0]));
                return d.put("scores", scores).put("scoreBp", total).put("sectionScoresBp", secOut).put("knockedOut", knocked).put("disqualified", !knocked.isEmpty()).put("evaluatedBy", by.username());
            }
            case "reopen" -> {
                if (!"PUBLISHED".equals(rfq.status())) throw new PlatformException.Conflict("Sourcing event " + rfq.number() + " is " + rfq.status() + "; the response can no longer be reopened.");
                return d;
            }
            default -> { return d; }
        }
    }

    /** Evaluator's scores for the free-text answers. */
    @Transactional
    public Doc enterScores(String responseNumber, Map<Long, Integer> scores, Principal by) {
        Doc d = core.store().findForUpdate(SrcDocTypes.RFXRESP, responseNumber).orElseThrow(() -> new PlatformException.NotFound("Response " + responseNumber + " not found."));
        if (!"SUBMITTED".equals(d.status())) throw new PlatformException.Conflict("Response " + responseNumber + " is " + d.status() + "; scores can only be entered while it is submitted.");
        Doc rfq = core.store().find(SrcDocTypes.RFQ, Data.str(d.data(), "rfq")).orElseThrow();
        @SuppressWarnings("unchecked") List<Object> pending = d.data().get("pendingManual") instanceof List<?> l ? (List<Object>) l : List.of();
        Map<String, Object> manual = new LinkedHashMap<>();
        @SuppressWarnings("unchecked") Map<String, Object> have = d.data().get("manualScores") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        manual.putAll(have);
        List<String> errors = new ArrayList<>();
        for (Map.Entry<Long, Integer> e : scores.entrySet()) {
            boolean isManual = pending.stream().anyMatch(p -> String.valueOf(p).equals(String.valueOf(e.getKey())));
            if (!isManual) errors.add("Question " + e.getKey() + " is scored automatically (or was not answered) and cannot be scored by hand.");
            else if (e.getValue() == null || e.getValue() < 0 || e.getValue() > 100) errors.add("Question " + e.getKey() + ": a score is a whole number from 0 to 100.");
            else manual.put(String.valueOf(e.getKey()), e.getValue());
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        core.audit(by.username(), "RFXRESP_SCORED_BY_HAND", SrcDocTypes.RFXRESP, d.number(), "questions " + scores.keySet() + " of " + rfq.number());
        return core.save(d.put("manualScores", manual), by.username());
    }

    /** The finished evaluation of a vendor's response to an event, if any. */
    public Optional<Doc> scored(String rfq, String vendor) {
        for (Doc r : core.byField(SrcDocTypes.RFXRESP, "rfq", rfq)) if ("SCORED".equals(r.status()) && vendor.equals(Data.str(r.data(), "vendor"))) return Optional.of(r);
        return Optional.empty();
    }

    /** What an evaluator sees for one question of an event with the answers and scores of every response. */
    public Map<String, Object> evaluationView(Doc rfq) {
        List<Map<String, Object>> responses = new ArrayList<>();
        for (Doc r : core.byField(SrcDocTypes.RFXRESP, "rfq", rfq.number())) {
            responses.add(Data.mapOf("response", r.number(), "vendor", Data.str(r.data(), "vendor"), "status", r.status(), "scoreBp", r.data().get("scoreBp"), "sectionScoresBp", r.data().get("sectionScoresBp"),
                    "disqualified", Data.bool(r.data(), "disqualified"), "knockedOut", r.data().get("knockedOut"), "pendingManual", r.data().get("pendingManual"), "answers", answers(r), "scores", r.data().get("scores")));
        }
        return Data.mapOf("event", rfq.number(), "questions", questions(rfq), "responses", responses);
    }
}
