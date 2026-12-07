package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiPermissions;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.service.ReportService;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Statements depth: comparative statements, indirect cash flow and drill-down from a statement line to its accounts (read-only). */
@RestController
@RequestMapping("/api/finance/statements")
public class FiStatementsController {
    private final ReportService reports;

    public FiStatementsController(ReportService reports) { this.reports = reports; }

    @GetMapping("/income-statement/comparative")
    @RequirePermission(FiPermissions.REPORT_READ)
    public ReportService.ComparativeIncomeStatement comparativeIncome(@RequestParam("company") String company, @RequestParam(name = "framework", defaultValue = "IND_AS") Ledger framework,
            @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam("priorFrom") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate priorFrom, @RequestParam("priorTo") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate priorTo) {
        return reports.comparativeIncomeStatement(CompanyScope.require(company), framework, from, to, priorFrom, priorTo);
    }

    @GetMapping("/balance-sheet/comparative")
    @RequirePermission(FiPermissions.REPORT_READ)
    public ReportService.ComparativeBalanceSheet comparativeBalance(@RequestParam("company") String company, @RequestParam(name = "framework", defaultValue = "IND_AS") Ledger framework,
            @RequestParam("asOf") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf, @RequestParam("priorAsOf") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate priorAsOf) {
        return reports.comparativeBalanceSheet(CompanyScope.require(company), framework, asOf, priorAsOf);
    }

    @GetMapping("/cash-flow")
    @RequirePermission(FiPermissions.REPORT_READ)
    public ReportService.CashFlow cashFlow(@RequestParam("company") String company, @RequestParam(name = "framework", defaultValue = "IND_AS") Ledger framework,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return reports.cashFlow(CompanyScope.require(company), framework, from, to);
    }

    @GetMapping("/drill-down")
    @RequirePermission(FiPermissions.REPORT_READ)
    public ReportService.DrillDown drillDown(@RequestParam("company") String company, @RequestParam(name = "framework", defaultValue = "IND_AS") Ledger framework, @RequestParam("key") String key,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return reports.drillDown(CompanyScope.require(company), framework, key, from, to);
    }
}
