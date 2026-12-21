package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiA2Pay;
import com.alphaxine.alphavyne.fi.internal.service.ApReportService;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave A2 payables reports (A-1302): vendor ageing with MSME due dates, open advances, expense claim status. Read only. */
@RestController
@RequestMapping("/api/finance/a2/ap")
public class FiA2PayController {
    private final ApReportService reports;

    public FiA2PayController(ApReportService reports) { this.reports = reports; }

    @GetMapping("/ageing")
    @RequirePermission(FiA2Pay.P_AP_REPORT)
    public Map<String, Object> ageing(@RequestParam("company") String company, @RequestParam("asOf") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
                                      @RequestParam(name = "vendor", required = false) String vendor, @RequestParam(name = "msmeOnly", defaultValue = "false") boolean msmeOnly) {
        return reports.ageing(CompanyScope.require(company), asOf, vendor, msmeOnly);
    }

    @GetMapping("/advances")
    @RequirePermission(FiA2Pay.P_AP_REPORT)
    public Map<String, Object> advances(@RequestParam("company") String company, @RequestParam("asOf") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf, @RequestParam(name = "vendor", required = false) String vendor) {
        return reports.advances(CompanyScope.require(company), asOf, vendor);
    }

    @GetMapping("/expense-claims")
    @RequirePermission(FiA2Pay.P_AP_REPORT)
    public Map<String, Object> claims(@RequestParam("company") String company, @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                      @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, @RequestParam(name = "employee", required = false) String employee,
                                      @RequestParam(name = "status", required = false) String status) {
        return reports.claims(CompanyScope.require(company), from, to, employee, status);
    }
}
