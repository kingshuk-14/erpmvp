package com.alphaxine.alphavyne.sd.internal.web;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.sd.api.SdB1;
import com.alphaxine.alphavyne.sd.internal.service.SalesOrderService;
import com.alphaxine.alphavyne.sd.internal.service.SdReportsService;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave B1 sales reports (SD-080) and the credit reviews that are due (SD-044). Read-only. */
@RestController
@RequestMapping("/api/sd/b1")
public class SdB1Controller {
    private final SdReportsService reports;
    private final SalesOrderService orders;
    private final OrgDirectory org;
    private final Clock clock;

    public SdB1Controller(RecordStores stores, SalesOrderService orders, OrgDirectory org, Clock clock) { this.reports = new SdReportsService(stores); this.orders = orders; this.org = org; this.clock = clock; }

    private static void scope(String company) { if (!CurrentUser.require().canAccess(com.alphaxine.alphavyne.platform.security.Principal.SCOPE_COMPANY_CODE, company)) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Forbidden("You have no access to company code " + company + "."); }

    @GetMapping("/reports/backlog")
    @RequirePermission(SdB1.P_SALES_REPORT_READ)
    public Map<String, Object> backlog(@RequestParam("company") String company, @RequestParam(value = "customer", required = false) String customer) { scope(company); return reports.backlog(company, customer, org.companyCurrency(company).orElse(null)); }

    @GetMapping("/reports/billing")
    @RequirePermission(SdB1.P_SALES_REPORT_READ)
    public Map<String, Object> billing(@RequestParam("company") String company, @RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        scope(company);
        return Data.mapOf("rows", reports.billingList(company, from, to));
    }

    @GetMapping("/reports/sales")
    @RequirePermission(SdB1.P_SALES_REPORT_READ)
    public Map<String, Object> sales(@RequestParam("company") String company, @RequestParam(value = "by", defaultValue = "CUSTOMER") String by, @RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        scope(company);
        return reports.sales(company, by, from, to, org.companyCurrency(company).orElse(null));
    }

    @GetMapping("/credit/reviews-due")
    @RequirePermission(SdB1.P_CREDIT_REVIEW_READ)
    public Map<String, Object> reviewsDue(@RequestParam(value = "asOf", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) { return Data.mapOf("rows", orders.creditRules().reviewsDue(asOf == null ? LocalDate.now(clock) : asOf)); }
}
