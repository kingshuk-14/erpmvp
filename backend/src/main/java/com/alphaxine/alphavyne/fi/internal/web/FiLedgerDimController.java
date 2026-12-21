package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiLedgerDims;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.service.LedgerDimensionReportService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave A2 (A-1300): the ledger by dimension. Read-only; the reports work whether or not the switch is on (with it off every line is "(none)"). */
@RestController
@RequestMapping("/api/finance/a2/dimensions")
public class FiLedgerDimController {
    private final LedgerDimensionReportService reports;

    public FiLedgerDimController(LedgerDimensionReportService reports) { this.reports = reports; }

    @GetMapping("/profit-and-loss")
    @RequirePermission(FiLedgerDims.P_REPORT_READ)
    public LedgerDimensionReportService.ProfitAndLoss profitAndLoss(@RequestParam("company") String company, @RequestParam(name = "framework", defaultValue = "IND_AS") Ledger framework,
            @RequestParam("by") String by, @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        range(from, to);
        return reports.profitAndLoss(CompanyScope.require(company), framework, from, to, by);
    }

    @GetMapping("/profit-and-loss/export")
    @RequirePermission(FiLedgerDims.P_REPORT_READ)
    public Map<String, Object> profitAndLossExport(@RequestParam("company") String company, @RequestParam(name = "framework", defaultValue = "IND_AS") Ledger framework,
            @RequestParam("by") String by, @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        range(from, to);
        var p = reports.profitAndLoss(CompanyScope.require(company), framework, from, to, by);
        return Data.mapOf("filename", "pl-by-" + p.dimension() + "-" + company + "-" + to + ".csv", "mediaType", "text/csv", "content", reports.profitAndLossCsv(p));
    }

    @GetMapping("/trial-balance")
    @RequirePermission(FiLedgerDims.P_REPORT_READ)
    public LedgerDimensionReportService.TrialBalance trialBalance(@RequestParam("company") String company, @RequestParam(name = "framework", defaultValue = "IND_AS") Ledger framework,
            @RequestParam("by") String by, @RequestParam(name = "value", required = false) String value,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam(name = "asOf", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return reports.trialBalance(CompanyScope.require(company), framework, from, asOf, by, value);
    }

    @GetMapping("/trial-balance/export")
    @RequirePermission(FiLedgerDims.P_REPORT_READ)
    public Map<String, Object> trialBalanceExport(@RequestParam("company") String company, @RequestParam(name = "framework", defaultValue = "IND_AS") Ledger framework,
            @RequestParam("by") String by, @RequestParam(name = "value", required = false) String value,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam(name = "asOf", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        var t = reports.trialBalance(CompanyScope.require(company), framework, from, asOf, by, value);
        return Data.mapOf("filename", "tb-by-" + t.dimension() + "-" + company + (asOf == null ? "" : "-" + asOf) + ".csv", "mediaType", "text/csv", "content", reports.trialBalanceCsv(t));
    }

    private static void range(LocalDate from, LocalDate to) {
        if (from == null || to == null || to.isBefore(from)) throw new PlatformException.Invalid("Give a period: from and to (to not before from).");
    }
}
