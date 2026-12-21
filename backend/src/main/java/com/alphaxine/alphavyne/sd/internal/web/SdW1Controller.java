package com.alphaxine.alphavyne.sd.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.sd.api.SdW1;
import com.alphaxine.alphavyne.sd.internal.service.SdW1Service;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave W1 sales reads and actions: margin by customer, material, sales area or month; sales by sales area; incomplete documents; the customer hierarchy; making a quotation from an inquiry. */
@RestController
@RequestMapping("/api/sd/w1")
public class SdW1Controller {
    private final SdW1Service svc;
    private final OrgDirectory org;
    private final Clock clock;

    public SdW1Controller(SdW1Service svc, OrgDirectory org, Clock clock) { this.svc = svc; this.org = org; this.clock = clock; }

    private static void scope(String company) { if (!CurrentUser.require().canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + "."); }

    @GetMapping("/reports/margin")
    @RequirePermission(SdW1.P_MARGIN_READ)
    public Map<String, Object> margin(@RequestParam("company") String company, @RequestParam(value = "by", defaultValue = "CUSTOMER") String by,
            @RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        scope(company);
        return svc.margin(company, by, from, to, org.companyCurrency(company).orElse(null));
    }

    @GetMapping("/reports/sales-areas")
    @RequirePermission(SdW1.P_SALES_AREA_REPORT)
    public Map<String, Object> salesAreas(@RequestParam("company") String company) { scope(company); return svc.bySalesArea(company); }

    @GetMapping("/reports/incomplete")
    @RequirePermission(SdW1.P_INCOMPLETE_READ)
    public Map<String, Object> incomplete(@RequestParam("company") String company) { scope(company); return Data.mapOf("rows", svc.incomplete(company)); }

    @GetMapping("/customers/{customer}/hierarchy")
    @RequirePermission(SdW1.P_HIERARCHY_READ)
    public Map<String, Object> hierarchy(@PathVariable("customer") String customer, @RequestParam("company") String company) {
        scope(company);
        String account = svc.creditAccount(customer);
        return Data.mapOf("customer", customer, "creditAccount", account, "members", svc.members(account), "enabled", svc.hierarchyOn(company));
    }

    @PostMapping("/inquiries/{number}/quote")
    @RequirePermission(SdW1.P_INQ_QUOTE)
    public Map<String, Object> quote(@PathVariable("number") String number, @RequestParam("company") String company, @RequestParam("plant") String plant, @RequestParam(value = "validUntil", required = false) String validUntil) {
        scope(company);
        String ccy = org.companyCurrency(company).orElseThrow(() -> new PlatformException.Invalid("Company code " + company + " has no currency."));
        return svc.quoteFromInquiry(number, company, plant, ccy, validUntil, CurrentUser.require());
    }
}
