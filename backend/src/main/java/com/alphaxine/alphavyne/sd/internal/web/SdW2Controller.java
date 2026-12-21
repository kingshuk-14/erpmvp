package com.alphaxine.alphavyne.sd.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.sd.api.SdW2;
import com.alphaxine.alphavyne.sd.internal.service.SdW2Service;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave W2 Sales: credit review history, commission preview and statements, rebate accrual, export realisation and schedule line reports. */
@RestController
@RequestMapping("/api/sd/w2")
public class SdW2Controller {
    private final SdW2Service svc;
    private final Clock clock;

    public SdW2Controller(SdW2Service svc, Clock clock) { this.svc = svc; this.clock = clock; }

    private static void scope(String company) { if (!CurrentUser.require().canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + "."); }

    public record StatementRequest(String company, String salesperson, LocalDate from, LocalDate to, String currency) {}

    @GetMapping("/credit/{customer}/history")
    @RequirePermission(SdW2.P_CREDIT_HISTORY)
    public Map<String, Object> creditHistory(@PathVariable("customer") String customer) { return Data.mapOf("customer", customer, "rows", svc.creditHistory(customer)); }

    @GetMapping("/commission/preview")
    @RequirePermission(SdW2.P_COMMISSION_READ)
    public Map<String, Object> preview(@RequestParam("company") String company, @RequestParam("salesperson") String salesperson, @RequestParam("currency") String currency,
            @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        scope(company);
        SdW2Service.Commission c = svc.commission(company, salesperson, from, to, currency);
        return Data.mapOf("netSales", c.base(), "commission", c.commission(), "lines", c.lines(), "leftOut", c.skipped().stream().map(s -> Data.mapOf("reason", s)).toList());
    }

    @PostMapping("/commission/statements")
    @RequirePermission(SdW2.P_COMMISSION_BUILD)
    public Doc build(@RequestBody StatementRequest r) { scope(r.company()); return svc.buildStatement(r.company(), r.salesperson(), r.from(), r.to(), r.currency(), CurrentUser.require()); }

    @GetMapping("/rebates/accrual")
    @RequirePermission(SdW2.P_REBATE_READ)
    public Map<String, Object> accrual(@RequestParam("company") String company, @RequestParam(name = "asOf", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        scope(company);
        return svc.rebateAccrual(company, asOf == null ? LocalDate.now(clock) : asOf);
    }

    @GetMapping("/realisation/report")
    @RequirePermission(SdW2.P_REALISATION_READ)
    public Map<String, Object> realisation(@RequestParam("company") String company, @RequestParam(name = "asOf", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        scope(company);
        return Data.mapOf("rows", svc.realisationReport(company, asOf == null ? LocalDate.now(clock) : asOf));
    }

    @GetMapping("/schedules/due")
    @RequirePermission(SdW2.P_SCHEDULE_READ)
    public Map<String, Object> scheduleDue(@RequestParam("company") String company, @RequestParam(name = "asOf", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        scope(company);
        return Data.mapOf("rows", svc.scheduleDue(company, asOf == null ? LocalDate.now(clock) : asOf));
    }
}
