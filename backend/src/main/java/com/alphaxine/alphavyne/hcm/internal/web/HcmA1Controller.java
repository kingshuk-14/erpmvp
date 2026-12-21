package com.alphaxine.alphavyne.hcm.internal.web;

import com.alphaxine.alphavyne.hcm.api.HcmPermissions;
import com.alphaxine.alphavyne.hcm.internal.service.A1Reports;
import com.alphaxine.alphavyne.hcm.internal.service.A1Service;
import com.alphaxine.alphavyne.hcm.internal.service.HcmCore;
import com.alphaxine.alphavyne.hcm.internal.service.ScopeService;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave A1 HR reports (utilisation, time evaluation, missing timesheets, probation, ad hoc employee report with CSV export) and the skills search. All of them show only the people the caller may see. */
@RestController
@RequestMapping("/api/hcm")
public class HcmA1Controller {
    private final A1Reports reports;
    private final A1Service a1;
    private final ScopeService scope;

    public HcmA1Controller(A1Reports reports, A1Service a1, ScopeService scope) { this.reports = reports; this.a1 = a1; this.scope = scope; }

    @GetMapping("/reports/utilisation")
    @RequirePermission(HcmPermissions.UTILISATION_READ)
    public Map<String, Object> utilisation(@RequestParam("from") String from, @RequestParam("to") String to, @RequestParam(name = "costCentre", required = false) String costCentre) {
        return reports.utilisation(HcmCore.date(from), HcmCore.date(to), costCentre, CurrentUser.require());
    }

    @GetMapping("/reports/time-evaluation")
    @RequirePermission(HcmPermissions.UTILISATION_READ)
    public Map<String, Object> timeEvaluation(@RequestParam("employee") String employee, @RequestParam("month") String month) {
        return reports.timeEvaluation(employee, YearMonth.parse(month), CurrentUser.require());
    }

    @GetMapping("/reports/timesheets-missing")
    @RequirePermission(HcmPermissions.TS_COMPLIANCE_READ)
    public List<Map<String, Object>> missing(@RequestParam("weekStart") String weekStart) { return reports.missingTimesheets(HcmCore.date(weekStart), CurrentUser.require()); }

    @PostMapping("/reports/timesheets-remind")
    @RequirePermission(HcmPermissions.TS_COMPLIANCE_REMIND)
    public Map<String, Object> remind(@RequestParam("weekStart") String weekStart) { return reports.remindMissing(HcmCore.date(weekStart), CurrentUser.require()); }

    @GetMapping("/reports/probation-due")
    @RequirePermission(HcmPermissions.PROBATION_READ)
    public List<Map<String, Object>> probation() { return reports.probationDue(CurrentUser.require()); }

    @GetMapping("/reports/employees")
    @RequirePermission(HcmPermissions.REPORT_RUN)
    public Map<String, Object> employees(@RequestParam(name = "columns", required = false) String columns, @RequestParam(name = "status", required = false) String status,
                                         @RequestParam(name = "costCentre", required = false) String costCentre, @RequestParam(name = "employmentType", required = false) String employmentType) {
        return reports.adHoc(HcmCore.csv(columns), status, costCentre, employmentType, CurrentUser.require());
    }

    @GetMapping("/reports/employees/csv")
    @RequirePermission(HcmPermissions.REPORT_RUN)
    public Map<String, Object> employeesCsv(@RequestParam("columns") String columns, @RequestParam(name = "status", required = false) String status,
                                            @RequestParam(name = "costCentre", required = false) String costCentre, @RequestParam(name = "employmentType", required = false) String employmentType) {
        return Map.of("filename", "employees.csv", "csv", reports.adHocCsv(HcmCore.csv(columns), status, costCentre, employmentType, CurrentUser.require()));
    }

    @GetMapping("/skills/search")
    @RequirePermission(HcmPermissions.SKILLS_SEARCH)
    public List<Map<String, Object>> skills(@RequestParam(name = "skill", required = false) String skill, @RequestParam(name = "minLevel", required = false) Long minLevel, @RequestParam(name = "certValid", required = false) Boolean certValid) {
        return a1.skillSearch(skill, minLevel == null ? 1 : minLevel, Boolean.TRUE.equals(certValid), CurrentUser.require(), scope);
    }
}
