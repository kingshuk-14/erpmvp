package com.alphaxine.alphavyne.co.internal.web;

import com.alphaxine.alphavyne.co.api.CoB2;
import com.alphaxine.alphavyne.co.api.CoB1;
import com.alphaxine.alphavyne.co.internal.service.CoB2Service;
import com.alphaxine.alphavyne.co.internal.service.CoReportsB1Service;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.Base64;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave B2 Controlling reads: order report with CSV and PDF, actuals CSV, cost report PDF, profitability reconciliation. Read only; company scope is checked on every call. */
@RestController
@RequestMapping("/api/co/b2")
public class CoB2Controller {
    private final CoB2Service service;
    private final CoReportsB1Service reports;
    private final ConfigApi config;

    public CoB2Controller(CoB2Service service, CoReportsB1Service reports, ConfigApi config) { this.service = service; this.reports = reports; this.config = config; }

    private static String company(String c) {
        Principal by = CurrentUser.require();
        if (!by.canAccess(Principal.SCOPE_COMPANY_CODE, c)) throw new PlatformException.Forbidden("You have no access to company code " + c + ".");
        return c;
    }

    private static Map<String, Object> csv(String name, String content) { return Data.mapOf("filename", name, "mediaType", "text/csv", "content", content); }

    private static Map<String, Object> pdf(String name, byte[] b) { return Data.mapOf("filename", name, "contentType", "application/pdf", "base64", Base64.getEncoder().encodeToString(b)); }

    @GetMapping("/orders/report")
    @RequirePermission(CoB2.P_ORDER_REPORT)
    public Map<String, Object> orders(@RequestParam("company") String company, @RequestParam(name = "status", required = false) String status) { return service.orderReport(company(company), status); }

    @GetMapping("/orders/report/export")
    @RequirePermission(CoB2.P_ORDER_EXPORT)
    public Map<String, Object> ordersCsv(@RequestParam("company") String company, @RequestParam(name = "status", required = false) String status) { return csv("internal-orders-" + company + ".csv", service.orderCsv(service.orderReport(company(company), status))); }

    @GetMapping("/orders/report.pdf")
    @RequirePermission(CoB2.P_ORDER_EXPORT)
    public Map<String, Object> ordersPdf(@RequestParam("company") String company, @RequestParam(name = "status", required = false) String status) {
        return pdf("internal-orders-" + company + ".pdf", service.orderPdf(service.orderReport(company(company), status), config.string("fi.output.company_name", company), config.string("fi.output.footer", company)));
    }

    @GetMapping("/actuals/export")
    @RequirePermission(CoB2.P_ACTUALS_EXPORT)
    public Map<String, Object> actuals(@RequestParam("company") String company, @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                       @RequestParam(name = "costCentre", required = false) String costCentre) {
        return csv("actuals-" + company + "-" + from + "-" + to + ".csv", service.actualsCsv(company(company), from, to, costCentre));
    }

    @GetMapping("/reports/cost-report.pdf")
    @RequirePermission(CoB2.P_REPORT_PRINT)
    public Map<String, Object> costReportPdf(@RequestParam("company") String company, @RequestParam(name = "definition", required = false) String definition, @RequestParam(name = "groups", required = false) String groups,
                                             @RequestParam(name = "year", required = false) Integer year, @RequestParam(name = "costCentre", required = false) String costCentre, @RequestParam(name = "fromMonth", required = false) Integer fromMonth,
                                             @RequestParam(name = "toMonth", required = false) Integer toMonth) {
        Map<String, Object> r = reports.run(company(company), definition, groups, year, costCentre, fromMonth, toMonth, CurrentUser.require());
        return pdf("cost-report-" + r.get("year") + ".pdf", service.costReportPdf(r, config.string("fi.output.company_name", company), config.string("fi.output.footer", company)));
    }

    @GetMapping("/pa/reconciliation")
    @RequirePermission(CoB2.P_PA_RECON)
    public Map<String, Object> pa(@RequestParam("company") String company, @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.paReconciliation(company(company), from, to);
    }
}
