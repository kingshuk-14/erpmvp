package com.alphaxine.alphavyne.co.internal.web;

import com.alphaxine.alphavyne.co.api.CoA1;
import com.alphaxine.alphavyne.co.internal.service.AllocationExtService;
import com.alphaxine.alphavyne.co.internal.service.CoControlService;
import com.alphaxine.alphavyne.co.internal.service.CostCentreReportService;
import com.alphaxine.alphavyne.co.internal.service.ReconciliationService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave A1 Controlling endpoints (read-only analyses). */
@RestController
@RequestMapping("/api/co/a1")
public class CoA1Controller {
    private final CoControlService controls;

    private final ReconciliationService recon;
    private final AllocationExtService allocations;
    private final CostCentreReportService reports;

    public CoA1Controller(CoControlService controls, ReconciliationService recon, AllocationExtService allocations, CostCentreReportService reports) { this.controls = controls; this.recon = recon; this.allocations = allocations; this.reports = reports; }

    static LocalDate date(String s, String what) {
        try { return LocalDate.parse(s); } catch (DateTimeParseException | NullPointerException e) { throw new PlatformException.Invalid("Give " + what + " as YYYY-MM-DD."); }
    }

    @GetMapping("/profit-centre/resolve")
    @RequirePermission(CoA1.P_PC_RESOLVE)
    public Map<String, Object> resolve(@RequestParam("objectType") String type, @RequestParam("object") String object, @RequestParam("date") String date) { return controls.resolve(type, object, date(date, "the date")); }

    @GetMapping("/reconciliation")
    @RequirePermission(CoA1.P_RECON_READ)
    public Map<String, Object> reconciliation(@RequestParam("company") String company, @RequestParam("from") String from, @RequestParam("to") String to) { return recon.reconcile(company, date(from, "from"), date(to, "to")); }

    @GetMapping("/allocations/{cycle}/test")
    @RequirePermission(CoA1.P_ALLOC_TEST)
    public Map<String, Object> testRun(@PathVariable("cycle") String cycle, @RequestParam("company") String company, @RequestParam("period") String period) { return allocations.testRun(cycle, company, period); }

    @GetMapping("/allocations/sequences/{code}/check")
    @RequirePermission(CoA1.P_SEQ_CHECK)
    public Map<String, Object> sequenceCheck(@PathVariable("code") String code, @RequestParam("company") String company, @RequestParam("period") String period) { return allocations.checkSequence(code, company, period); }

    @GetMapping("/line-items")
    @RequirePermission(CoA1.P_LINES_READ)
    public Map<String, Object> lineItems(@RequestParam("company") String company, @RequestParam(name = "costCentre", required = false) String costCentre, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to,
                                         @RequestParam(name = "elementFrom", required = false) String elementFrom, @RequestParam(name = "elementTo", required = false) String elementTo, @RequestParam(name = "variant", required = false) String variant,
                                         @RequestParam(name = "limit", defaultValue = "500") int limit) {
        if (from != null) date(from, "from");
        if (to != null) date(to, "to");
        return reports.lineItems(company, costCentre, from, to, elementFrom, elementTo, variant, limit);
    }

    @GetMapping("/period-report")
    @RequirePermission(CoA1.P_PERIOD_READ)
    public Map<String, Object> periodReport(@RequestParam("company") String company, @RequestParam("year") int year, @RequestParam(name = "costCentre", required = false) String costCentre, @RequestParam(name = "elementFrom", required = false) String elementFrom,
                                            @RequestParam(name = "elementTo", required = false) String elementTo, @RequestParam(name = "variant", required = false) String variant, @RequestParam(name = "plan", required = false) String plan) {
        return reports.periodReport(company, year, costCentre, elementFrom, elementTo, variant, plan);
    }
}
