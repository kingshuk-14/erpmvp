package com.alphaxine.alphavyne.ps.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.ps.api.PsRevenue;
import com.alphaxine.alphavyne.ps.internal.service.BillingRunService;
import com.alphaxine.alphavyne.ps.internal.service.RateCardService;
import com.alphaxine.alphavyne.ps.internal.service.ResultsAnalysisService;
import com.alphaxine.alphavyne.ps.internal.service.RevenueReportService;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave A2 read-only reports of billing and revenue recognition (A-1301). They write nothing; the runs themselves are documents (billing run, results analysis run). */
@RestController
@RequestMapping("/api/ps/a2")
public class PsRevenueController {
    private final BillingRunService runs;
    private final ResultsAnalysisService analysis;
    private final RevenueReportService reports;
    private final RateCardService rates;

    public PsRevenueController(BillingRunService runs, ResultsAnalysisService analysis, RevenueReportService reports, RateCardService rates) { this.runs = runs; this.analysis = analysis; this.reports = reports; this.rates = rates; }

    private static LocalDate date(String s, String what) {
        try { return LocalDate.parse(s); } catch (DateTimeParseException | NullPointerException e) { throw new PlatformException.Invalid("Give " + what + " as YYYY-MM-DD."); }
    }

    @GetMapping("/billing/preview")
    @RequirePermission(PsRevenue.P_RUN_READ)
    public Map<String, Object> preview(@RequestParam("company") String company, @RequestParam("from") String from, @RequestParam("to") String to, @RequestParam(name = "project", required = false) String project) {
        return runs.preview(company, date(from, "from"), date(to, "to"), project, CurrentUser.require());
    }

    @GetMapping("/billing/reconciliation")
    @RequirePermission(PsRevenue.P_RUN_READ)
    public Map<String, Object> billingReconciliation(@RequestParam("company") String company, @RequestParam("from") String from, @RequestParam("to") String to) {
        return reports.billing(company, date(from, "from"), date(to, "to"), CurrentUser.require());
    }

    @GetMapping("/revenue/results-analysis")
    @RequirePermission(PsRevenue.P_RA_READ)
    public Map<String, Object> resultsAnalysis(@RequestParam("company") String company, @RequestParam("to") String to) { return analysis.analyse(company, date(to, "to"), CurrentUser.require()); }

    @GetMapping("/revenue/roll-forward")
    @RequirePermission(PsRevenue.P_RA_READ)
    public Map<String, Object> rollForward(@RequestParam("company") String company, @RequestParam("from") String from, @RequestParam("to") String to) { return reports.rollForward(company, date(from, "from"), date(to, "to"), CurrentUser.require()); }

    @GetMapping("/rates/resolve")
    @RequirePermission(PsRevenue.P_RATE_READ)
    public Map<String, Object> resolve(@RequestParam(name = "employee", required = false) String employee, @RequestParam(name = "grade", required = false) String grade, @RequestParam(name = "customer", required = false) String customer,
                                       @RequestParam(name = "project", required = false) String project, @RequestParam("currency") String currency, @RequestParam("on") String on) {
        var r = rates.resolve(employee, grade, customer, project, currency, date(on, "on"));
        return Map.of("status", r.status().name(), "ratePerHour", r.ratePerHour() == null ? 0L : r.ratePerHour(), "card", r.card() == null ? "" : r.card());
    }
}
