package com.alphaxine.alphavyne.ps.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.ps.api.PsB1;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.service.ForecastService;
import com.alphaxine.alphavyne.ps.internal.service.ProgressMeasureService;
import com.alphaxine.alphavyne.ps.internal.service.ProjectDatesService;
import com.alphaxine.alphavyne.ps.internal.service.ProjectPeriodService;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave B1 endpoints of the Project System: forecast to complete, dates, progress measurement, closing cockpit and due list. Reads of a project go through the document engine first, so company scope and project access apply. */
@RestController
@RequestMapping("/api/ps/b1")
public class PsB1Controller {
    private final DocEngine engine;
    private final ForecastService forecast;
    private final ProjectDatesService dates;
    private final ProgressMeasureService progress;
    private final ProjectPeriodService period;

    public PsB1Controller(DocEngine engine, ForecastService forecast, ProjectDatesService dates, ProgressMeasureService progress, ProjectPeriodService period) {
        this.engine = engine; this.forecast = forecast; this.dates = dates; this.progress = progress; this.period = period;
    }

    private Doc project(String number) { return engine.get("ps", PsDocTypes.PROJECT, number, CurrentUser.require()); }

    private static LocalDate day(String s) {
        try { return s == null || s.isBlank() ? LocalDate.now() : LocalDate.parse(s); } catch (DateTimeParseException e) { throw new PlatformException.Invalid("Dates look like 2026-11-30."); }
    }

    private void company(String company) {
        Principal by = CurrentUser.require();
        if (!by.canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + ".");
    }

    @GetMapping("/projects/{number}/forecast")
    @RequirePermission(PsB1.P_FORECAST_READ)
    public Map<String, Object> forecast(@PathVariable("number") String number) { project(number); return forecast.report(number); }

    @GetMapping("/projects/{number}/dates")
    @RequirePermission(PsB1.P_DATES_READ)
    public Map<String, Object> dates(@PathVariable("number") String number) { project(number); return dates.report(number); }

    @GetMapping("/projects/{number}/progress-measurement")
    @RequirePermission(PsB1.P_PROGRESS_READ)
    public Map<String, Object> measure(@PathVariable("number") String number, @RequestParam(name = "asOf", required = false) String asOf) { project(number); return progress.measure(number, day(asOf)); }

    @PostMapping("/projects/{number}/progress-measurement/record")
    @RequirePermission(PsB1.P_PROGRESS_RECORD)
    @Transactional
    public Map<String, Object> record(@PathVariable("number") String number, @RequestParam(name = "asOf", required = false) String asOf) {
        Principal by = CurrentUser.require();
        project(number);
        LocalDate on = day(asOf);
        Map<String, Object> m = progress.measure(number, on);
        List<Map<String, Object>> lines = progress.reportLines(m);
        if (lines.isEmpty()) throw new PlatformException.Invalid("No element could be measured; nothing to record.");
        Doc d = engine.create("ps", PsDocTypes.PROGRESS, Data.mapOf("project", number, "asOf", on.toString(), "note", "Measured by method (PS-017)"), lines, by);
        return Data.mapOf("progressReport", d.number(), "lines", (long) lines.size(), "projectPercentBp", m.get("projectPercentBp"));
    }

    @GetMapping("/closing")
    @RequirePermission(PsB1.P_CLOSING_READ)
    public Map<String, Object> closing(@RequestParam("company") String company, @RequestParam("period") String period) { company(company); return this.period.cockpit(company, period); }

    @GetMapping("/due-list")
    @RequirePermission(PsB1.P_DUE_READ)
    public Map<String, Object> due(@RequestParam("company") String company) { company(company); return period.dueList(company); }
}
