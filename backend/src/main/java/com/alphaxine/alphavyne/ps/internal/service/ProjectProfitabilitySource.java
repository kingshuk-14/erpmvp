package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.co.api.ProfitabilitySource;
import com.alphaxine.alphavyne.hcm.api.LabourHoursApi;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Project costs for profitability analysis (CO-004): posted project cost bookings, carrying the project, the project's customer and the channel PROJECT, and (WP-04) the labour of approved timesheets
 * charged to each project of the company, each hour valued at the cost rate of the employee's grade on the work date. Hours that could not be valued are reported as UNRATED_HOURS facts, never as zero cost.
 * Whether labour counts is decided by the margin basis in Controlling; this source only describes the facts.
 */
@Component
public class ProjectProfitabilitySource implements ProfitabilitySource {
    private final RecordStores stores;
    private final LabourCostService labour;
    private final LabourHoursApi hours;

    public ProjectProfitabilitySource(RecordStores stores, LabourCostService labour, LabourHoursApi hours) { this.stores = stores; this.labour = labour; this.hours = hours; }

    @Override
    public List<Fact> facts(String company, LocalDate from, LocalDate to) {
        RecordStore s = stores.of("ps");
        Map<String, String> customers = new HashMap<>();
        Map<String, Doc> prjs = new HashMap<>();
        for (Doc p : s.list(RecordStore.Query.of(PsDocTypes.PROJECT).company(company).limit(50_000))) { customers.put(p.number(), Data.str(p.data(), "customer")); prjs.put(p.number(), p); }
        List<Fact> out = new ArrayList<>();
        for (Doc c : s.list(RecordStore.Query.of(PsDocTypes.COST).company(company).status("POSTED").limit(200_000))) {
            LocalDate d = c.docDate();
            if (d == null || (from != null && d.isBefore(from)) || (to != null && d.isAfter(to))) continue;
            String prj = Data.str(c.data(), "project");
            Kind kind = LabourCostService.SOURCE.equals(Data.str(c.data(), "source")) ? Kind.BOOKED_LABOUR : Kind.PROJECT_COST;
            out.add(new Fact("PS", kind, c.number(), d, c.currency(), "(project work)", customers.get(prj), "PROJECT", prj, c.amount()));
        }
        Map<String, List<LabourHoursApi.Entry>> byProject = new HashMap<>();
        for (LabourHoursApi.Entry e : hours.approvedHours(null, from, to)) {
            String p = LabourCostService.projectOf(e.activity());
            if (p != null && prjs.containsKey(p)) byProject.computeIfAbsent(p, k -> new ArrayList<>()).add(e);
        }
        for (Map.Entry<String, List<LabourHoursApi.Entry>> e : byProject.entrySet()) {
            Doc prj = prjs.get(e.getKey());
            for (LabourCostService.Line l : labour.value(prj, e.getValue(), java.util.Set.of())) {
                boolean rated = !LabourCostService.NO_GRADE.equals(l.status()) && !LabourCostService.NO_RATE.equals(l.status());
                out.add(new Fact("PS", rated ? Kind.LABOUR_COST : Kind.UNRATED_HOURS, l.timesheet(), l.date(), l.currency(), "(project work)", customers.get(l.project()), "PROJECT", l.project(), rated ? l.cost() : l.hoursMilli()));
            }
        }
        return out;
    }
}
