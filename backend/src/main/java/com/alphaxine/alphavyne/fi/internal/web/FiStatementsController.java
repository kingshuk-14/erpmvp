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

    /** Ind AS and US GAAP ledgers over the same posting set (FI-006): per account the common part, each ledger's own adjustments and the difference. */
    @GetMapping("/ledger-reconciliation")
    @RequirePermission(FiPermissions.REPORT_READ)
    public ReportService.LedgerReconciliation ledgerReconciliation(@RequestParam("company") String company,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return reports.ledgerReconciliation(CompanyScope.require(company), from, to);
    }

    /** The same reconciliation as a CSV with the label and a blank sign-off block for the chartered accountant. */
    @GetMapping("/ledger-reconciliation/export")
    @RequirePermission(FiPermissions.REPORT_READ)
    public java.util.Map<String, Object> ledgerReconciliationExport(@RequestParam("company") String company,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        ReportService.LedgerReconciliation r = reports.ledgerReconciliation(CompanyScope.require(company), from, to);
        return com.alphaxine.alphavyne.platform.common.records.Data.mapOf("filename", "ledger-reconciliation-" + company + "-" + to + ".csv", "mediaType", "text/csv", "content", reports.ledgerReconciliationCsv(r));
    }
}
