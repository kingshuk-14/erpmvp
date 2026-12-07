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
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/** Pulse surveys (HCM-029), shift rosters with certification checks (HCM-023), workforce analytics (HCM-026), workforce planning (HCM-027) and contingent-worker reports (HCM-028). */
@Service
public class WorkforceService implements KindService, com.alphaxine.alphavyne.hcm.api.WorkforceSupplyApi {
    private final HcmCore core;
    private final OrgDirectory org;
    private final LearningService learning;
    private final TalentService talent;

    public WorkforceService(HcmCore core, OrgDirectory org, LearningService learning, TalentService talent) { this.core = core; this.org = org; this.learning = learning; this.talent = talent; }

    @Override public Set<String> kinds() { return Set.of(SURVEY, SURVEYRESP, ROSTER, DEMAND); }

    @Override public Doc save(Doc d, Principal by, boolean creating) {
        return switch (d.kind()) {
            case SURVEY -> survey(d);
            case SURVEYRESP -> throw new PlatformException.Invalid("Responses are submitted through the survey's respond function, which keeps anonymous surveys anonymous.");
            case DEMAND -> demand(d);
            default -> roster(d);
        };
    }

    @Override public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        if (SURVEY.equals(d.kind()) && "open".equals(action)) return d.put("openedOn", core.today().toString());
        return d;
    }

    // ---- surveys --------------------------------------------------------------------------------------------------------------------------------

    private Doc survey(Doc d) {
        if (Data.str(d.data(), "closeDate") != null && HcmCore.date(Data.str(d.data(), "closeDate")).isBefore(core.today())) throw new PlatformException.Invalid("The closing date is in the past.");
        return d;
    }

    /** Records one person's answers. The answers are stored without the user name when the survey is anonymous; the survey keeps only the list of who took part (to stop double answers). */
    public Doc respond(String surveyNumber, List<Map<String, Object>> answers, Principal by) {
        Doc s = core.store().find(SURVEY, surveyNumber).orElseThrow(() -> new PlatformException.NotFound("Survey " + surveyNumber + " not found."));
        if (!"OPEN".equals(s.status())) throw new PlatformException.Conflict("Survey " + surveyNumber + " is " + s.status() + ".");
        if (Data.str(s.data(), "closeDate") != null && HcmCore.date(Data.str(s.data(), "closeDate")).isBefore(core.today())) throw new PlatformException.Conflict("Survey " + surveyNumber + " closed on " + Data.str(s.data(), "closeDate") + ".");
        Doc me = core.employeeOf(by).orElseThrow(() -> new PlatformException.Forbidden("Your login is not linked to an active employee record."));
        List<Object> done = new ArrayList<>(s.data().get("respondents") instanceof List<?> l ? l : List.of());
        if (done.contains(me.number())) throw new PlatformException.Conflict("You have already answered this survey.");
        List<Map<String, Object>> qs = Data.lines(s.data());
        List<Map<String, Object>> lines = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        for (Map<String, Object> a : answers == null ? List.<Map<String, Object>>of() : answers) {
            long q = Data.lng(a, "question");
            if (q < 1 || q > qs.size()) { errors.add("There is no question " + q + "."); continue; }
            Map<String, Object> l = Data.mapOf("lineNo", (long) lines.size() + 1, "question", q);
            if ("RATING".equals(Data.str(qs.get((int) q - 1), "qtype"))) {
                long r = Data.lng(a, "rating");
                if (r < 1 || r > 5) errors.add("Question " + q + ": the rating is from 1 to 5.");
                l.put("rating", r);
            } else if (Data.str(a, "text") != null) l.put("text", Data.str(a, "text"));
            lines.add(l);
        }
        if (lines.isEmpty() && errors.isEmpty()) errors.add("Answer at least one question.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        boolean anon = Data.bool(s.data(), "anonymous");
        Map<String, Object> data = Data.mapOf("survey", surveyNumber, "lines", lines);
        if (!anon) data.put("employee", me.number());
        Doc r = core.insert(SURVEYRESP, "RECEIVED", null, data, anon ? "anonymous" : by.username());
        done.add(me.number());
        Map<String, Object> m = new LinkedHashMap<>(s.data());
        m.put("respondents", done);
        core.save(s.withData(m), "system");
        return r;
    }

    /** Results per question. Suppressed below the minimum group size. Text answers are only counted by a simple keyword lexicon (not a language model). */
    public Map<String, Object> results(String surveyNumber) {
        Doc s = core.store().find(SURVEY, surveyNumber).orElseThrow(() -> new PlatformException.NotFound("Survey " + surveyNumber + " not found."));
        long min = core.config().number(HcmModuleConfig.Keys.MIN_GROUP, null);
        List<Doc> resp = core.byField(SURVEYRESP, "survey", surveyNumber);
        long eligible = core.all(EMPLOYEE, "ACTIVE").size();
        Map<String, Object> out = Data.mapOf("survey", surveyNumber, "title", Data.str(s.data(), "title"), "status", s.status(), "responses", (long) resp.size(), "participationPct", HcmCore.pct(resp.size(), eligible), "minGroupSize", min);
        if (resp.size() < min) {
            out.put("suppressed", true);
            out.put("message", "Fewer than " + min + " responses: results are hidden to protect privacy.");
            return out;
        }
        Set<String> pos = words(HcmModuleConfig.Keys.POS_WORDS), neg = words(HcmModuleConfig.Keys.NEG_WORDS);
        List<Object> rows = new ArrayList<>();
        List<Map<String, Object>> qs = Data.lines(s.data());
        for (int i = 0; i < qs.size(); i++) {
            long q = i + 1;
            Map<String, Object> row = Data.mapOf("question", q, "text", Data.str(qs.get(i), "question"), "type", Data.str(qs.get(i), "qtype"));
            if ("RATING".equals(Data.str(qs.get(i), "qtype"))) {
                long n = 0, sum = 0, fav = 0;
                long[] dist = new long[5];
                for (Doc r : resp) for (Map<String, Object> l : Data.lines(r.data())) if (Data.lng(l, "question") == q && l.get("rating") != null) { long v = Data.lng(l, "rating"); n++; sum += v; if (v >= 4) fav++; dist[(int) v - 1]++; }
                row.put("answers", n); row.put("average", n == 0 ? null : BigDecimal.valueOf(sum).divide(BigDecimal.valueOf(n), 2, RoundingMode.HALF_UP).toPlainString()); row.put("favourablePct", HcmCore.pct(fav, n)); row.put("distribution", Arrays.stream(dist).boxed().toList());
            } else {
                long p = 0, ng = 0, nu = 0;
                for (Doc r : resp) for (Map<String, Object> l : Data.lines(r.data())) if (Data.lng(l, "question") == q && Data.str(l, "text") != null) {
                    Set<String> w = new HashSet<>(Arrays.asList(Data.str(l, "text").toLowerCase().split("[^a-z']+")));
                    boolean hasPos = w.stream().anyMatch(pos::contains), hasNeg = w.stream().anyMatch(neg::contains);
                    if (hasPos && !hasNeg) p++; else if (hasNeg && !hasPos) ng++; else nu++;
                }
                row.put("answers", p + ng + nu); row.put("positive", p); row.put("negative", ng); row.put("neutral", nu); row.put("method", "keyword lexicon (configuration " + HcmModuleConfig.Keys.POS_WORDS + ", " + HcmModuleConfig.Keys.NEG_WORDS + "), not a language model");
            }
            rows.add(row);
        }
        out.put("suppressed", false);
        out.put("questions", rows);
        return out;
    }

    private Set<String> words(String key) { return Arrays.stream(HcmCore.nz(core.config().string(key, null)).toLowerCase().split(",")).map(String::trim).filter(x -> !x.isEmpty()).collect(java.util.stream.Collectors.toSet()); }

    // ---- demand -------------------------------------------------------------------------------------------------------------------------------------

    private Doc demand(Doc d) {
        List<String> errors = new ArrayList<>();
        Doc pos = core.store().find(POSITION, Data.str(d.data(), "positionCode")).orElse(null);
        if (pos == null || !"ACTIVE".equals(pos.status())) errors.add("Position " + Data.str(d.data(), "positionCode") + " is not an active position.");
        else if (!Data.str(d.data(), "companyCode").equals(pos.companyCode())) errors.add("The position belongs to company code " + pos.companyCode() + ".");
        if (HcmCore.date(Data.str(d.data(), "toDate")).isBefore(HcmCore.date(Data.str(d.data(), "fromDate")))) errors.add("The period ends before it starts.");
        if (Data.lng(d.data(), "headcount") < 0) errors.add("Headcount cannot be negative.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    /** Headcount demanded for the position at a date: the sum of ACTIVE demand entries whose period covers it. */
    long demandAt(String company, String position, LocalDate day) {
        long sum = 0;
        for (Doc x : core.byField(DEMAND, "positionCode", position)) {
            if (!"ACTIVE".equals(x.status()) || !company.equals(x.companyCode())) continue;
            if (!LocalDate.parse(Data.str(x.data(), "fromDate")).isAfter(day) && !LocalDate.parse(Data.str(x.data(), "toDate")).isBefore(day)) sum += Data.lng(x.data(), "headcount");
        }
        return sum;
    }

    @Override public List<PositionSupply> supply(String company) {
        List<PositionSupply> out = new ArrayList<>();
        for (Object o : (List<?>) planning(company).get("positions")) {
            @SuppressWarnings("unchecked") Map<String, Object> r = (Map<String, Object>) o;
            out.add(new PositionSupply((String) r.get("position"), (String) r.get("title"), Data.lng(r, "approvedHeadcount"), Data.lng(r, "filled"), Data.lng(r, "inRecruitment"), (String) r.get("projectedLeavers"), Data.lng(r, "demandHeadcount")));
        }
        return out;
    }

    // ---- roster -------------------------------------------------------------------------------------------------------------------------------------------

    private Doc roster(Doc d) {
        List<String> errors = new ArrayList<>();
        if (!org.costCentreExists(Data.str(d.data(), "costCentre"))) errors.add("Cost centre " + Data.str(d.data(), "costCentre") + " does not exist in the organisation structure.");
        LocalDate week = HcmCore.date(Data.str(d.data(), "weekStart"));
        if (week.getDayOfWeek() != DayOfWeek.MONDAY) errors.add("A roster week starts on a Monday.");
        Set<String> seen = new HashSet<>();
        int i = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            i++;
            LocalDate day = HcmCore.date(Data.str(l, "date"));
            String emp = Data.str(l, "employee"), shift = Data.str(l, "shift");
            if (day.isBefore(week) || day.isAfter(week.plusDays(6))) errors.add("Line " + i + ": " + day + " is outside the week.");
            Doc e = core.employee(emp);
            if (!"ACTIVE".equals(e.status())) errors.add("Line " + i + ": " + emp + " has left the company.");
            else if (!Data.str(d.data(), "companyCode").equals(Data.str(e.data(), "companyCode"))) errors.add("Line " + i + ": " + emp + " belongs to another company code.");
            if (!seen.add(emp + "|" + day)) errors.add("Line " + i + ": " + emp + " already has a shift on " + day + ".");
            for (Doc lv : core.byField(LEAVE, "employee", emp)) if ("APPROVED".equals(lv.status()) && !day.isBefore(LocalDate.parse(Data.str(lv.data(), "fromDate"))) && !day.isAfter(LocalDate.parse(Data.str(lv.data(), "toDate")))) errors.add("Line " + i + ": " + emp + " is on approved leave on " + day + ".");
            Doc sh = core.ref(R_SHIFT, shift).orElse(null);
            if (sh != null && Data.str(sh.data(), "requiredCourse") != null && !learning.validOn(emp, Data.str(sh.data(), "requiredCourse"), day)) errors.add("Line " + i + ": " + emp + " has no valid completion of " + Data.str(sh.data(), "requiredCourse") + " on " + day + " (needed for shift " + shift + ").");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    // ---- analytics ----------------------------------------------------------------------------------------------------------------------------------------

    private static Map<String, Long> count(List<Doc> l, java.util.function.Function<Doc, String> f) {
        Map<String, Long> m = new TreeMap<>();
        l.forEach(e -> m.merge(f.apply(e), 1L, Long::sum));
        return m;
    }

    private static List<Object> rows(Map<String, Long> m, String key) {
        List<Object> out = new ArrayList<>();
        m.forEach((k, v) -> out.add(Data.mapOf(key, k, "headcount", v)));
        return out;
    }

    private boolean joinedBy(Doc e, LocalDate day) { return !LocalDate.parse(Data.str(e.data(), "joiningDate")).isAfter(day); }

    private boolean presentOn(Doc e, LocalDate day) {
        if (!joinedBy(e, day)) return false;
        String last = Data.str(e.data(), "lastDay");
        return last == null || LocalDate.parse(last).isAfter(day);
    }

    /** Headcount, attrition, hires, span of control and tenure; the sensitive parts (diversity, pay by group) only when asked for. */
    public Map<String, Object> workforce(String company, boolean sensitive) {
        LocalDate today = core.today(), from = today.minusMonths(12);
        List<Doc> everyone = core.all(EMPLOYEE).stream().filter(e -> company.equals(Data.str(e.data(), "companyCode"))).toList();
        List<Doc> active = everyone.stream().filter(e -> "ACTIVE".equals(e.status())).toList();
        long leavers = everyone.stream().filter(e -> "TERMINATED".equals(e.status()) && Data.str(e.data(), "lastDay") != null && !LocalDate.parse(Data.str(e.data(), "lastDay")).isBefore(from) && !LocalDate.parse(Data.str(e.data(), "lastDay")).isAfter(today)).count();
        long hires = everyone.stream().filter(e -> !LocalDate.parse(Data.str(e.data(), "joiningDate")).isBefore(from) && !LocalDate.parse(Data.str(e.data(), "joiningDate")).isAfter(today)).count();
        long start = everyone.stream().filter(e -> presentOn(e, from)).count(), end = active.size();
        Map<String, Long> reports = new TreeMap<>();
        active.forEach(e -> { String m = Data.str(e.data(), "manager"); if (m != null) reports.merge(m, 1L, Long::sum); });
        long totalReports = reports.values().stream().mapToLong(Long::longValue).sum(), maxSpan = reports.values().stream().mapToLong(Long::longValue).max().orElse(0);
        Map<String, Long> tenure = new LinkedHashMap<>();
        for (String b : new String[] {"under 1 year", "1 to 3 years", "3 to 5 years", "5 years and more"}) tenure.put(b, 0L);
        for (Doc e : active) {
            long y = ChronoUnit.YEARS.between(LocalDate.parse(Data.str(e.data(), "joiningDate")), today);
            tenure.merge(y < 1 ? "under 1 year" : y < 3 ? "1 to 3 years" : y < 5 ? "3 to 5 years" : "5 years and more", 1L, Long::sum);
        }
        Map<String, Object> out = Data.mapOf("company", company, "asOf", today.toString(), "headcount", (long) active.size(), "byEmploymentType", rows(count(active, e -> Data.str(e.data(), "employmentType")), "employmentType"),
                "byCountry", rows(count(active, e -> HcmCore.s(e.data(), "workCountry") == null ? "UNSPECIFIED" : Data.str(e.data(), "workCountry")), "country"), "byCostCentre", rows(count(active, e -> Data.str(e.data(), "costCentre")), "costCentre"),
                "leaversLast12Months", leavers, "hiresLast12Months", hires, "headcountAYearAgo", start, "attritionPct", HcmCore.pct(leavers * 2, start + end),
                "managers", (long) reports.size(), "averageSpanOfControl", reports.isEmpty() ? "n/a" : BigDecimal.valueOf(totalReports).divide(BigDecimal.valueOf(reports.size()), 1, RoundingMode.HALF_UP).toPlainString(), "maxSpanOfControl", maxSpan, "tenure", rows(tenure, "band"));
        if (!sensitive) return out;
        long min = core.config().number(HcmModuleConfig.Keys.MIN_GROUP, null);
        Map<String, Long> g = count(active, e -> HcmCore.s(e.data(), "gender") == null ? "NOT_DISCLOSED" : Data.str(e.data(), "gender"));
        List<Object> div = new ArrayList<>();
        g.forEach((k, v) -> div.add(v < min ? Data.mapOf("gender", k, "headcount", "<" + min) : Data.mapOf("gender", k, "headcount", v, "sharePct", HcmCore.pct(v, active.size()))));
        out.put("diversityByGender", div);
        // pay equity: average base per pay grade and gender, groups under the minimum are not shown; the gap needs both groups
        Map<String, Map<String, long[]>> pay = new TreeMap<>();
        for (Doc e : active) {
            Doc sal = core.byField(SALARY, "employee", e.number()).stream().filter(x -> "ACTIVE".equals(x.status())).findFirst().orElse(null);
            if (sal == null) continue;
            String grade = Data.str(sal.data(), "payGrade") == null ? "UNGRADED" : Data.str(sal.data(), "payGrade") + " " + sal.currency();
            String gen = HcmCore.s(e.data(), "gender") == null ? "NOT_DISCLOSED" : Data.str(e.data(), "gender");
            long[] a = pay.computeIfAbsent(grade, k -> new TreeMap<>()).computeIfAbsent(gen, k -> new long[2]);
            a[0]++; a[1] += sal.amount();
        }
        List<Object> eq = new ArrayList<>();
        pay.forEach((grade, byGen) -> {
            Map<String, Object> row = Data.mapOf("payGrade", grade);
            List<Object> groups = new ArrayList<>();
            byGen.forEach((gen, a) -> groups.add(a[0] < min ? Data.mapOf("gender", gen, "employees", "<" + min) : Data.mapOf("gender", gen, "employees", a[0], "averageBase", a[1] / a[0])));
            row.put("groups", groups);
            long[] f = byGen.get("FEMALE"), m = byGen.get("MALE");
            if (f != null && m != null && f[0] >= min && m[0] >= min) row.put("unadjustedGapPct", BigDecimal.valueOf((m[1] / m[0] - f[1] / f[0]) * 100).divide(BigDecimal.valueOf(m[1] / m[0]), 1, RoundingMode.HALF_UP).toPlainString());
            eq.add(row);
        });
        out.put("payByGradeAndGender", eq);
        out.put("note", "Groups smaller than " + min + " are hidden. The pay gap shown is the unadjusted gap in average base pay within a pay grade; how a legally defined pay-equity analysis is done depends on jurisdiction (approval A-23).");
        return out;
    }

    /** Headcount planning per position: approved headcount, filled, recruiting, vacancy and projected leavers at the current attrition rate, plus competency gaps. Demand comes from workforce demand entries. */
    public Map<String, Object> planning(String company) {
        Map<String, Object> w = workforce(company, false);
        long horizon = core.config().number(HcmModuleConfig.Keys.ATTRITION_MONTHS, null);
        BigDecimal rate = "n/a".equals(w.get("attritionPct")) ? BigDecimal.ZERO : new BigDecimal((String) w.get("attritionPct")).divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
        List<Object> rows = new ArrayList<>();
        long totalVac = 0;
        for (Doc p : core.all(POSITION, "ACTIVE")) {
            if (!company.equals(p.companyCode())) continue;
            long filled = core.incumbents(p.number(), null), head = Data.lng(p.data(), "headcount"), recruiting = 0;
            for (Doc r : core.byField(REQUISITION, "positionCode", p.number())) if (List.of("APPROVED", "OPEN").contains(r.status())) recruiting += Math.max(0, Data.lng(r.data(), "openings") - core.byField(APPLICATION, "requisition", r.number()).stream().filter(a -> "HIRED".equals(a.status())).count());
            BigDecimal leavers = BigDecimal.valueOf(filled).multiply(rate).multiply(BigDecimal.valueOf(horizon)).divide(BigDecimal.valueOf(12), 1, RoundingMode.HALF_UP);
            long vacancy = Math.max(0, head - filled);
            totalVac += vacancy;
            long demand = demandAt(company, p.number(), core.today().plusMonths(horizon));
            Map<String, Object> row = Data.mapOf("position", p.number(), "title", Data.str(p.data(), "title"), "approvedHeadcount", head, "filled", filled, "vacancy", vacancy, "inRecruitment", recruiting, "projectedLeavers", leavers.toPlainString(),
                    "expectedGap", BigDecimal.valueOf(vacancy - recruiting).add(leavers).toPlainString(), "demandHeadcount", demand);
            BigDecimal supplyAtHorizon = BigDecimal.valueOf(filled + recruiting).subtract(leavers);
            row.put("supplyAtHorizon", supplyAtHorizon.toPlainString());
            row.put("demandGap", demand == 0 ? null : BigDecimal.valueOf(demand).subtract(supplyAtHorizon).toPlainString());
            rows.add(row);
        }
        Map<String, Long> skills = new TreeMap<>();
        for (Doc e : core.all(EMPLOYEE, "ACTIVE")) {
            if (!company.equals(Data.str(e.data(), "companyCode")) || Data.str(e.data(), "positionCode") == null) continue;
            for (Map<String, Object> g : talent.gaps(e.number(), null)) if (((Number) g.get("gap")).longValue() > 0) skills.merge((String) g.get("competency"), 1L, Long::sum);
        }
        List<Object> sk = new ArrayList<>();
        skills.forEach((k, v) -> sk.add(Data.mapOf("competency", k, "employeesWithGap", v)));
        return Data.mapOf("company", company, "horizonMonths", horizon, "attritionPctUsed", w.get("attritionPct"), "positions", rows, "openVacancies", totalVac, "skillGaps", sk,
                "note", "Demand is what people enter as workforce demand entries (manual, or copied from an order book or project plan by hand); there is no automatic order-book or project feed and no statistical or ML forecast (A-345, A-607). Supply is published for PS/PP through WorkforceSupplyApi.");
    }

    /** Contract and contingent workers whose contract ends within the given number of days (or already has), with the site access that must be withdrawn. */
    public List<Map<String, Object>> contractExpiry(int days) {
        List<Map<String, Object>> out = new ArrayList<>();
        LocalDate limit = core.today().plusDays(days);
        for (Doc e : core.all(EMPLOYEE, "ACTIVE")) {
            String end = Data.str(e.data(), "contractEnd");
            if ("PERMANENT".equals(Data.str(e.data(), "employmentType")) || end == null || LocalDate.parse(end).isAfter(limit)) continue;
            boolean over = LocalDate.parse(end).isBefore(core.today());
            String access = Data.str(e.data(), "siteAccess") == null ? "NOT_REQUIRED" : Data.str(e.data(), "siteAccess");
            out.add(Data.mapOf("employee", e.number(), "name", Data.str(e.data(), "name"), "employmentType", Data.str(e.data(), "employmentType"), "agency", Data.str(e.data(), "agency"), "contractEnd", end,
                    "daysLeft", ChronoUnit.DAYS.between(core.today(), LocalDate.parse(end)), "siteAccess", access, "accessRevocationDue", over && List.of("GRANTED", "REQUESTED").contains(access)));
        }
        out.sort(java.util.Comparator.comparing((Map<String, Object> m) -> (String) m.get("contractEnd")));
        return out;
    }

    /** Sets site access to REVOKED for contract and contingent workers whose contract has ended and hands the request to the access-control channel (a record only until an adapter is connected, A-25, A-602). */
    public List<Map<String, Object>> revokeExpiredAccess(Principal by) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : contractExpiry(0)) {
            if (!Boolean.TRUE.equals(r.get("accessRevocationDue"))) continue;
            Doc e = core.employee((String) r.get("employee"));
            Doc out1 = core.dispatch("ACCESS_CONTROL", "Revoke site access of " + e.number(), "Contract of " + Data.str(e.data(), "name") + " ended on " + Data.str(e.data(), "contractEnd") + "; agency " + HcmCore.nz(Data.str(e.data(), "agency")), "site access", EMPLOYEE, e.number(), by.username());
            core.save(e.put("siteAccess", "REVOKED"), by.username());
            out.add(Data.mapOf("employee", e.number(), "contractEnd", Data.str(e.data(), "contractEnd"), "request", out1.number(), "delivery", Data.str(out1.data(), "delivery")));
        }
        return out;
    }
}
