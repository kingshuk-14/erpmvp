package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW1;
import com.alphaxine.alphavyne.ps.internal.config.PsModuleConfig;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Gap wave 1 Project System reads: the budget of a project by fiscal year against the actual cost of each year (PS-013) and the export of the project structure to Microsoft Project (PS-056). Read only;
 * nothing is booked or changed.
 */
@Service
public class PsW1Service {
    private final RecordStores stores;
    private final ConfigApi config;

    public PsW1Service(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

    private RecordStore store() { return stores.of("ps"); }

    private Doc project(String number) { return store().find(PsDocTypes.PROJECT, number).orElseThrow(() -> new PlatformException.NotFound("Project " + number + " does not exist.")); }

    /** The fiscal year (the calendar year it starts in) of a date, for a year that starts in {@code startMonth}. */
    static int fiscalYear(LocalDate d, int startMonth) { return d.getMonthValue() >= startMonth ? d.getYear() : d.getYear() - 1; }

    static String label(int fy, int startMonth) { return startMonth == 1 ? String.valueOf(fy) : fy + "-" + String.format("%02d", (fy + 1) % 100); }

    /**
     * Per leaf element: the budget, the budget set aside for each fiscal year, the actual cost booked in each year, what is available in the year, and the part of the budget not yet given to a year. Actual cost of
     * a year with no budget is shown too (planned 0). Needs ps.budget.year_split_enabled and the fiscal year start month; refuses otherwise.
     */
    public Map<String, Object> budgetByYear(String number) {
        if (!config.bool(PsW1.CFG_BUDGET_YEARS, null)) throw new PlatformException.Invalid("The budget by fiscal year is switched off (" + PsW1.CFG_BUDGET_YEARS + ").");
        long sm = config.number(PsW1.CFG_FY_START_MONTH, null);
        if (sm < 1 || sm > 12) throw new PlatformException.Invalid("Set the month in which the fiscal year starts (" + PsW1.CFG_FY_START_MONTH + ", 1 to 12) first.");
        int start = (int) sm;
        Doc prj = project(number);
        Map<String, TreeMap<Integer, long[]>> byEl = new LinkedHashMap<>();   // wbs -> fy -> {planned, actual}
        Map<String, Long> budget = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(prj.data())) if (Data.bool(l, "leaf")) { budget.put(Data.str(l, "wbs"), l.get("budget") == null ? 0L : Data.lng(l, "budget")); byEl.put(Data.str(l, "wbs"), new TreeMap<>()); }
        for (Doc y : store().list(RecordStore.Query.of("ref." + PsW1.BUDGET_YEAR).status("ACTIVE").limit(20000))) {
            if (!number.equals(Data.str(y.data(), "project")) || !byEl.containsKey(Data.str(y.data(), "wbs"))) continue;
            byEl.get(Data.str(y.data(), "wbs")).computeIfAbsent((int) Data.lng(y.data(), "fiscalYear"), k -> new long[2])[0] += Data.lng(y.data(), "amount");
        }
        long unassignedCost = 0;
        for (Doc c : store().list(RecordStore.Query.of(PsDocTypes.COST).data("project", number).status("POSTED").limit(200_000))) {
            TreeMap<Integer, long[]> years = byEl.get(Data.str(c.data(), "wbs"));
            if (years == null || c.docDate() == null) { unassignedCost += c.amount(); continue; }
            years.computeIfAbsent(fiscalYear(c.docDate(), start), k -> new long[2])[1] += c.amount();
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        long totBudget = 0, totSet = 0, totActual = 0;
        int over = 0;
        for (var e : byEl.entrySet()) {
            long set = 0, actual = 0;
            List<Map<String, Object>> ys = new ArrayList<>();
            for (var y : e.getValue().entrySet()) {
                long planned = y.getValue()[0], act = y.getValue()[1];
                boolean ov = act > planned;
                if (ov) over++;
                set += planned; actual += act;
                ys.add(Data.mapOf("fiscalYear", (long) y.getKey(), "label", label(y.getKey(), start), "planned", planned, "actual", act, "available", planned - act, "overBudget", ov));
            }
            long b = budget.get(e.getKey());
            totBudget += b; totSet += set; totActual += actual;
            rows.add(Data.mapOf("wbs", e.getKey(), "budget", b, "assignedToYears", set, "notAssignedToAYear", b - set, "actual", actual, "years", ys));
        }
        return Data.mapOf("project", number, "currency", prj.currency(), "fiscalYearStartMonth", (long) start, "rows", rows, "totalBudget", totBudget, "totalAssignedToYears", totSet, "totalActual", totActual,
                "yearsOverBudget", (long) over, "costOutsideLeafElements", unassignedCost,
                "note", "Cost is split by the posting date of the cost document. A year with more cost than budget is flagged; nothing is blocked by this report.");
    }

    // ---- PS-056 export to Microsoft Project --------------------------------------------------------------------------------------

    private static long workingDays(LocalDate from, LocalDate to) {
        long n = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY) n++;
        return n;
    }

    /**
     * The structure of a project as Microsoft Project XML: one task per leaf WBS element with its name, the WBS element in the Text1 field (as the schedule import expects), the start as a start-no-earlier-than
     * constraint and the working days between its start and finish as duration. Elements without dates are listed with a zero duration and named in the warnings. Money, progress and baselines do not travel.
     */
    public Map<String, Object> mspExport(String number) {
        Doc prj = project(number);
        List<Map<String, Object>> lines = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(prj.data())) {
            if (!Data.bool(l, "leaf")) continue;
            String w = Data.str(l, "wbs"), s = Data.str(l, "start") != null ? Data.str(l, "start") : Data.str(prj.data(), "startDate"), f = Data.str(l, "finish") != null ? Data.str(l, "finish") : Data.str(prj.data(), "endDate");
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("id", w); t.put("name", Data.str(l, "name") == null ? w : Data.str(l, "name")); t.put("wbs", w);
            if (s == null || f == null) { t.put("duration", 0L); warnings.add("Element " + w + " has no start or finish date; it is exported as a milestone."); }
            else {
                LocalDate sd = LocalDate.parse(s), fd = LocalDate.parse(f);
                if (fd.isBefore(sd)) { t.put("duration", 0L); warnings.add("Element " + w + " finishes before it starts; it is exported as a milestone."); }
                else t.put("duration", workingDays(sd, fd));
                t.put("notBefore", s);
            }
            lines.add(t);
        }
        if (lines.isEmpty()) throw new PlatformException.Invalid("Project " + number + " has no leaf WBS element to export.");
        int hpd = (int) config.number(PsModuleConfig.Keys.HOURS_PER_DAY, null);
        String content = ScheduleExchange.export("MSPXML", Data.str(prj.data(), "name") == null ? number : Data.str(prj.data(), "name"), lines, hpd <= 0 ? 8 : hpd);
        return Data.mapOf("format", "MSPXML", "filename", number + ".xml", "content", content, "tasks", (long) lines.size(), "warnings", warnings);
    }
}
