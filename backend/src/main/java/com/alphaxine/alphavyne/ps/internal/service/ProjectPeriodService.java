package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsB1;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsRevenue;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Period-end closing cockpit and due list of the Project System (PS-036, PS-057) and the period run that books the labour of a month (PS-057). The cockpit lists the closing steps in their order with a status for the
 * company and period: DONE, OPEN, NOT_ENABLED (the feature is switched off, so the step does not apply) or INFO. It is a read-only sequence: it never blocks a posting (with {@code ps.closing.require_sequence}
 * it adds a NOT_READY verdict while a step before the results analysis is open). The due list shows what needs doing today: overdue milestones, projects past their end, blocked bookings, draft allocations,
 * projects without a current forecast. Every item names its document. The run books approved labour hours of each released project of the company for the month through {@link LabourCostService}.
 */
@Service
public class ProjectPeriodService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final LabourCostService labour;
    private final Clock clock;

    public ProjectPeriodService(RecordStores stores, ConfigApi config, LabourCostService labour, Clock clock) { this.stores = stores; this.config = config; this.labour = labour; this.clock = clock; }

    private RecordStore store() { return stores.of("ps"); }

    private List<Doc> activeProjects(String company) { return store().list(RecordStore.Query.of(PsDocTypes.PROJECT).company(company).status("ACTIVE").limit(10000)); }

    private static Map<String, Object> step(int no, String code, String title, String status, String detail, List<String> items) {
        return Data.mapOf("no", (long) no, "step", code, "title", title, "status", status, "detail", detail, "items", items.size() > 50 ? items.subList(0, 50) : items, "itemCount", (long) items.size());
    }

    public Map<String, Object> cockpit(String company, String period) {
        YearMonth ym;
        try { ym = YearMonth.parse(period); } catch (Exception e) { throw new PlatformException.Invalid("The period looks like 2026-11."); }
        LocalDate from = ym.atDay(1), to = ym.atEndOfMonth();
        List<Doc> projects = activeProjects(company);
        List<Map<String, Object>> steps = new ArrayList<>();
        // 1 labour cost
        if (!config.bool(com.alphaxine.alphavyne.ps.internal.config.PsModuleConfig.Keys.LABOUR_COST_ENABLED, company)) steps.add(step(1, "LABOUR", "Book approved timesheet hours as project cost", "NOT_ENABLED", "ps.labour_cost.enabled is off.", List.of()));
        else {
            List<String> open = new ArrayList<>();
            for (Doc p : projects) { Object n = labour.preview(p.number(), from, to).get("bookableCost"); if (n instanceof Number x && x.longValue() > 0) open.add(p.number()); }
            steps.add(step(1, "LABOUR", "Book approved timesheet hours as project cost", open.isEmpty() ? "DONE" : "OPEN", open.isEmpty() ? "No bookable labour left." : open.size() + " project(s) have approved hours not yet booked.", open));
        }
        // 2 allocations
        if (!config.bool(PsB1.CFG_ALLOC, company)) steps.add(step(2, "ALLOCATION", "Allocate activity and overhead to projects", "NOT_ENABLED", "ps.alloc.enabled is off.", List.of()));
        else {
            List<String> draft = new ArrayList<>(); int done = 0;
            for (Doc a : store().list(RecordStore.Query.of(PsB1.ALLOC).company(company).limit(10000))) {
                if (!period.equals(Data.str(a.data(), "period"))) continue;
                if ("DRAFT".equals(a.status())) draft.add(a.number()); else if ("EXECUTED".equals(a.status())) done++;
            }
            steps.add(step(2, "ALLOCATION", "Allocate activity and overhead to projects", !draft.isEmpty() ? "OPEN" : done > 0 ? "DONE" : "INFO", !draft.isEmpty() ? draft.size() + " allocation(s) still in draft." : done > 0 ? done + " allocation(s) executed." : "No allocation exists for the period.", draft));
        }
        // 3 billing
        if (!config.bool(PsRevenue.CFG_BILLING_RUN, company)) steps.add(step(3, "BILLING", "Run billing (draft service invoices)", "NOT_ENABLED", "ps.billing_run.enabled is off.", List.of()));
        else {
            boolean ran = false;
            for (Doc r : store().list(RecordStore.Query.of(PsRevenue.BILLRUN).company(company).status("EXECUTED").limit(10000))) if (Data.str(r.data(), "periodTo") != null && !LocalDate.parse(Data.str(r.data(), "periodTo")).isBefore(to)) ran = true;
            steps.add(step(3, "BILLING", "Run billing (draft service invoices)", ran ? "DONE" : "OPEN", ran ? "A billing run covers the period end." : "No executed billing run reaches " + to + ".", List.of()));
        }
        // 4 forecast
        long maxAge = config.number(PsB1.CFG_FORECAST_MAX_AGE, company);
        if (maxAge <= 0) steps.add(step(4, "FORECAST", "Update the project forecasts", "NOT_ENABLED", "ps.forecast.max_age_days is 0.", List.of()));
        else {
            List<String> stale = new ArrayList<>();
            for (Doc p : projects) {
                Doc fc = store().list(RecordStore.Query.of(PsB1.FORECAST).data("project", p.number()).status("ACTIVE").limit(5)).stream().findFirst().orElse(null);
                if (fc == null || ChronoUnit.DAYS.between(LocalDate.parse(Data.str(fc.data(), "asOf")), to) > maxAge) stale.add(p.number());
            }
            steps.add(step(4, "FORECAST", "Update the project forecasts", stale.isEmpty() ? "DONE" : "OPEN", stale.isEmpty() ? "Every released project has a current forecast." : stale.size() + " project(s) have no forecast or an old one.", stale));
        }
        // 5 results analysis
        if (!config.bool("fi.revenue.recognition.enabled", company)) steps.add(step(5, "RESULTS_ANALYSIS", "Post results analysis (revenue recognition)", "NOT_ENABLED", "fi.revenue.recognition.enabled is off.", List.of()));
        else {
            boolean posted = false;
            for (Doc r : store().list(RecordStore.Query.of(PsRevenue.RARUN).company(company).status("POSTED").limit(10000))) if (to.toString().equals(Data.str(r.data(), "periodEnd"))) posted = true;
            steps.add(step(5, "RESULTS_ANALYSIS", "Post results analysis (revenue recognition)", posted ? "DONE" : "OPEN", posted ? "A run is posted at " + to + "." : "No posted run at " + to + ".", List.of()));
        }
        // 6 reconciliation
        List<String> unrecon = new ArrayList<>();
        for (Doc p : projects) {
            boolean signed = false;
            for (Doc r : store().list(RecordStore.Query.of(com.alphaxine.alphavyne.ps.api.PsA1Types.RECON).data("project", p.number()).status("SIGNED_OFF").limit(500))) if (Data.str(r.data(), "runDate") != null && Data.str(r.data(), "runDate").startsWith(period)) signed = true;
            if (!signed) unrecon.add(p.number());
        }
        steps.add(step(6, "RECONCILIATION", "Reconcile project actuals with the ledger and sign off", unrecon.isEmpty() ? "DONE" : "OPEN", unrecon.isEmpty() ? "Every released project is signed off." : unrecon.size() + " project(s) not signed off for the period.", unrecon));
        boolean notReady = false;
        if (config.bool(PsB1.CFG_CLOSING_REQUIRE, company)) for (Map<String, Object> s : steps) if ("OPEN".equals(s.get("status")) && ((Number) s.get("no")).intValue() < 5) notReady = true;
        return Data.mapOf("company", company, "period", period, "steps", steps, "projects", (long) projects.size(), "verdict", config.bool(PsB1.CFG_CLOSING_REQUIRE, company) ? (notReady ? "NOT_READY" : "READY") : null,
                "note", "Read only; nothing here blocks a posting. NOT_ENABLED steps are switched off by configuration and do not count.");
    }

    public Map<String, Object> dueList(String company) {
        LocalDate today = LocalDate.now(clock);
        List<Map<String, Object>> items = new ArrayList<>();
        for (Doc p : activeProjects(company)) {
            if (Data.str(p.data(), "endDate") != null && LocalDate.parse(Data.str(p.data(), "endDate")).isBefore(today)) items.add(Data.mapOf("type", "PROJECT_PAST_END", "document", p.number(), "date", Data.str(p.data(), "endDate"), "text", "Released project is past its end date."));
        }
        for (Doc p : activeProjects(company))
            for (Doc b : store().list(RecordStore.Query.of(PsDocTypes.BILLPLAN).data("project", p.number()).status("ACTIVE").limit(50)))
                for (Map<String, Object> l : Data.lines(b.data()))
                    if (!Boolean.TRUE.equals(l.get("achieved")) && Data.str(l, "dueDate") != null && !LocalDate.parse(Data.str(l, "dueDate")).isAfter(today))
                        items.add(Data.mapOf("type", "MILESTONE_DUE", "document", b.number(), "date", Data.str(l, "dueDate"), "text", "Milestone " + Data.str(l, "name") + " of project " + p.number() + " is due and not achieved."));
        for (Doc c : store().list(RecordStore.Query.of(PsDocTypes.COST).company(company).status("BLOCKED").limit(5000))) items.add(Data.mapOf("type", "COST_BLOCKED", "document", c.number(), "date", c.docDate().toString(), "text", "Cost booking waits for a budget override."));
        for (Doc a : store().list(RecordStore.Query.of(PsB1.ALLOC).company(company).status("DRAFT").limit(5000))) items.add(Data.mapOf("type", "ALLOCATION_DRAFT", "document", a.number(), "date", Data.str(a.data(), "postingDate"), "text", "Allocation is still a draft."));
        long maxAge = config.number(PsB1.CFG_FORECAST_MAX_AGE, company);
        if (maxAge > 0) for (Doc p : activeProjects(company)) {
            Doc fc = store().list(RecordStore.Query.of(PsB1.FORECAST).data("project", p.number()).status("ACTIVE").limit(5)).stream().findFirst().orElse(null);
            if (fc == null) items.add(Data.mapOf("type", "FORECAST_MISSING", "document", p.number(), "date", null, "text", "Released project has no active forecast."));
            else if (ChronoUnit.DAYS.between(LocalDate.parse(Data.str(fc.data(), "asOf")), today) > maxAge) items.add(Data.mapOf("type", "FORECAST_OLD", "document", p.number(), "date", Data.str(fc.data(), "asOf"), "text", "The active forecast is older than " + maxAge + " days."));
        }
        return Data.mapOf("company", company, "asOf", today.toString(), "items", items, "count", (long) items.size());
    }

    /** Books the approved labour of every released project of the company for the month (flags ps.labour_cost.enabled and ps.jobs.labour_booking_enabled for the job; the manual run needs only the first). */
    public Map<String, Object> runLabour(String company, String period, Principal by) {
        YearMonth ym;
        try { ym = YearMonth.parse(period); } catch (Exception e) { throw new PlatformException.Invalid("The period looks like 2026-11."); }
        List<Object> results = new ArrayList<>();
        long booked = 0;
        for (Doc p : activeProjects(company)) {
            Map<String, Object> r = labour.book(p.number(), ym.atDay(1), ym.atEndOfMonth(), by);
            booked += ((Number) r.get("bookedTotal")).longValue();
            results.add(Data.mapOf("project", p.number(), "bookedTotal", r.get("bookedTotal"), "skipped", (long) ((List<?>) r.get("skipped")).size()));
        }
        return Data.mapOf("company", company, "period", period, "bookedTotal", booked, "projects", results);
    }

    /** The job: the previous month for every company that switched it on. */
    public void jobRun(Principal by) {
        LocalDate first = LocalDate.now(clock).withDayOfMonth(1).minusMonths(1);
        Map<String, Boolean> done = new LinkedHashMap<>();
        for (Doc p : store().list(RecordStore.Query.of(PsDocTypes.PROJECT).status("ACTIVE").limit(100000))) {
            if (done.containsKey(p.companyCode())) continue;
            boolean on = config.bool(PsB1.CFG_JOBS_LABOUR, p.companyCode()) && config.bool(com.alphaxine.alphavyne.ps.internal.config.PsModuleConfig.Keys.LABOUR_COST_ENABLED, p.companyCode());
            done.put(p.companyCode(), on);
            if (on) runLabour(p.companyCode(), YearMonth.from(first).toString(), by);
        }
    }
}
