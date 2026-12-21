package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.co.api.CostRateApi;
import com.alphaxine.alphavyne.hcm.api.LabourHoursApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.ps.api.PsA1;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * CO-048: utilisation, bench and billable analysis of consultants from the approved timesheets HCM publishes ({@link LabourHoursApi}). Read-only; nothing is booked. Each hour is classified by the customer's
 * utilisation rules (longest activity prefix); an hour that matches no rule is reported as unclassified and never counted as billable. Capacity is the configured hours per working day (Monday to Friday)
 * times the days of the range, only when it is configured. The people shown are those with approved hours in the range: the published hand-off carries no roster, so a person with no approved hour at all is not listed.
 * Costs use the cost rate of the grade on the day worked ({@link CostRateApi}); an hour without a grade or a rate is reported as unrated, never costed at zero. Unlogged capacity (bench by absence) is valued at the rate on the last day.
 */
@Service
public class UtilisationService {
    private final RecordStores stores;
    private final LabourHoursApi hours;
    private final CostRateApi rates;
    private final ConfigApi config;

    public UtilisationService(RecordStores stores, LabourHoursApi hours, CostRateApi rates, ConfigApi config) { this.stores = stores; this.hours = hours; this.rates = rates; this.config = config; }

    private static final class Acc {
        String grade; long billable, nonBillable, bench, unclassified, unratedMilli; final Map<String, Long> cost = new TreeMap<>(), benchCost = new TreeMap<>(), billableCost = new TreeMap<>();
        long total() { return billable + nonBillable + bench + unclassified; }
    }

    private List<Doc> rules() {
        List<Doc> l = new ArrayList<>(stores.of("ps").list(RecordStore.Query.of("ref." + PsA1.UTIL_CATEGORY).status("ACTIVE").limit(1000)));
        l.sort(Comparator.comparingInt((Doc d) -> Data.str(d.data(), "activityPrefix").length()).reversed());
        return l;
    }

    static long workingDays(LocalDate from, LocalDate to) {
        long n = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY) n++;
        return n;
    }

    public Map<String, Object> analyse(String company, LocalDate from, LocalDate to) {
        if (from == null || to == null || to.isBefore(from)) throw new PlatformException.Invalid("Give a period: from and to (to not before from).");
        long perDay = config.number(PsA1.CFG_HOURS_PER_DAY, "*");
        long capacityMilli = perDay > 0 ? workingDays(from, to) * perDay * 1000 : -1;
        List<Doc> rules = rules();
        Map<String, Acc> people = new TreeMap<>();
        for (LabourHoursApi.Entry e : hours.approvedHours(null, from, to)) {
            Acc a = people.computeIfAbsent(e.employee(), k -> new Acc());
            if (e.grade() != null && !e.grade().isBlank()) a.grade = e.grade();
            String cls = "UNCLASSIFIED";
            for (Doc r : rules) if (e.activity() != null && e.activity().startsWith(Data.str(r.data(), "activityPrefix"))) { cls = Data.str(r.data(), "utilClass"); break; }
            switch (cls) { case "BILLABLE" -> a.billable += e.hoursMilli(); case "NON_BILLABLE" -> a.nonBillable += e.hoursMilli(); case "BENCH" -> a.bench += e.hoursMilli(); default -> a.unclassified += e.hoursMilli(); }
            var rate = e.grade() == null || e.grade().isBlank() ? java.util.Optional.<CostRateApi.Rate>empty() : rates.rate(company, e.grade(), e.date());
            if (rate.isEmpty()) { a.unratedMilli += e.hoursMilli(); continue; }
            long c = CostRateApi.value(e.hoursMilli(), rate.get().costPerHourMinor());
            String cur = rate.get().currency();
            a.cost.merge(cur, c, Long::sum);
            if ("BENCH".equals(cls)) a.benchCost.merge(cur, c, Long::sum);
            if ("BILLABLE".equals(cls)) a.billableCost.merge(cur, c, Long::sum);
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, long[]> byGrade = new TreeMap<>();   // billable, nonBillable, bench, unclassified, unlogged, capacity
        long tB = 0, tN = 0, tBench = 0, tU = 0, tUnlogged = 0, tCap = 0, tUnrated = 0;
        Map<String, Long> benchCostTotal = new TreeMap<>();
        for (Map.Entry<String, Acc> en : people.entrySet()) {
            Acc a = en.getValue();
            long unlogged = capacityMilli < 0 ? 0 : Math.max(0, capacityMilli - a.total());
            Map<String, Long> bc = new TreeMap<>(a.benchCost);
            if (unlogged > 0 && a.grade != null) rates.rate(company, a.grade, to).ifPresent(r -> bc.merge(r.currency(), CostRateApi.value(unlogged, r.costPerHourMinor()), Long::sum));
            bc.forEach((k, v) -> benchCostTotal.merge(k, v, Long::sum));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("employee", en.getKey()); m.put("grade", a.grade);
            m.put("billableHoursMilli", a.billable); m.put("nonBillableHoursMilli", a.nonBillable); m.put("benchHoursMilli", a.bench); m.put("unclassifiedHoursMilli", a.unclassified);
            m.put("loggedHoursMilli", a.total()); m.put("unloggedHoursMilli", capacityMilli < 0 ? null : unlogged); m.put("capacityHoursMilli", capacityMilli < 0 ? null : capacityMilli);
            m.put("utilisationBp", capacityMilli <= 0 ? null : a.billable * 10000 / capacityMilli);
            m.put("billableShareBp", a.total() == 0 ? null : a.billable * 10000 / a.total());
            m.put("unratedHoursMilli", a.unratedMilli); m.put("costByCurrency", a.cost); m.put("benchCostByCurrency", bc);
            rows.add(m);
            String g = a.grade == null ? "(no grade)" : a.grade;
            long[] t = byGrade.computeIfAbsent(g, k -> new long[7]);
            t[0] += a.billable; t[1] += a.nonBillable; t[2] += a.bench; t[3] += a.unclassified; t[4] += unlogged; t[5] += capacityMilli < 0 ? 0 : capacityMilli; t[6]++;
            tB += a.billable; tN += a.nonBillable; tBench += a.bench; tU += a.unclassified; tUnlogged += unlogged; tCap += capacityMilli < 0 ? 0 : capacityMilli; tUnrated += a.unratedMilli;
        }
        List<Map<String, Object>> grades = new ArrayList<>();
        byGrade.forEach((g, t) -> grades.add(Data.mapOf("grade", g, "people", t[6], "billableHoursMilli", t[0], "nonBillableHoursMilli", t[1], "benchHoursMilli", t[2], "unclassifiedHoursMilli", t[3], "unloggedHoursMilli", t[4], "capacityHoursMilli", t[5],
                "utilisationBp", t[5] == 0 ? null : t[0] * 10000 / t[5])));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("from", from.toString()); out.put("to", to.toString()); out.put("hoursPerDay", perDay); out.put("capacityConfigured", capacityMilli >= 0);
        out.put("people", rows); out.put("byGrade", grades);
        out.put("totals", Data.mapOf("billableHoursMilli", tB, "nonBillableHoursMilli", tN, "benchHoursMilli", tBench, "unclassifiedHoursMilli", tU, "unloggedHoursMilli", tUnlogged, "capacityHoursMilli", tCap, "unratedHoursMilli", tUnrated,
                "utilisationBp", tCap == 0 ? null : tB * 10000 / tCap, "benchCostByCurrency", benchCostTotal));
        out.put("note", "Hours come from approved timesheets only. People with no approved hour in the range are not listed (the hand-off carries no roster). Capacity counts Monday to Friday and no holidays. Hours matching no utilisation rule are unclassified, never billable.");
        return out;
    }
}
