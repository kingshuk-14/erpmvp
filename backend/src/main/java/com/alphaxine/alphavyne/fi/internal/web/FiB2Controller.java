package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiB2;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.service.FiB2Service;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave B2 Finance reads: balance by period, G/L budget against actual, regrouping, cheque register, journal template draft; each with a CSV export where it is a list. Read only. */
@RestController
@RequestMapping("/api/finance/b2")
public class FiB2Controller {
    private final FiB2Service service;

    public FiB2Controller(FiB2Service service) { this.service = service; }

    private static Map<String, Object> csv(String name, String content) { return Data.mapOf("filename", name, "mediaType", "text/csv", "content", content); }

    @GetMapping("/partners/balance-by-period")
    @RequirePermission(FiB2.P_BALANCE_READ)
    public Map<String, Object> balance(@RequestParam("company") String company, @RequestParam(name = "type", defaultValue = "AR") String type, @RequestParam("year") int year, @RequestParam(name = "partner", required = false) String partner) {
        return service.balanceByPeriod(CompanyScope.require(company), type, year, partner);
    }

    @GetMapping("/partners/balance-by-period/export")
    @RequirePermission(FiB2.P_BALANCE_READ)
    public Map<String, Object> balanceExport(@RequestParam("company") String company, @RequestParam(name = "type", defaultValue = "AR") String type, @RequestParam("year") int year, @RequestParam(name = "partner", required = false) String partner) {
        return csv("balance-by-period-" + company + "-" + type + "-" + year + ".csv", service.balanceCsv(service.balanceByPeriod(CompanyScope.require(company), type, year, partner)));
    }

    @GetMapping("/budget-vs-actual")
    @RequirePermission(FiB2.P_BUDGET_READ)
    public Map<String, Object> budget(@RequestParam("company") String company, @RequestParam(name = "framework", defaultValue = "IND_AS") Ledger framework, @RequestParam("year") int year,
            @RequestParam(name = "fromMonth", defaultValue = "1") int fromMonth, @RequestParam(name = "toMonth", defaultValue = "12") int toMonth) {
        return service.budgetVsActual(CompanyScope.require(company), framework, year, fromMonth, toMonth);
    }

    @GetMapping("/budget-vs-actual/export")
    @RequirePermission(FiB2.P_BUDGET_READ)
    public Map<String, Object> budgetExport(@RequestParam("company") String company, @RequestParam(name = "framework", defaultValue = "IND_AS") Ledger framework, @RequestParam("year") int year,
            @RequestParam(name = "fromMonth", defaultValue = "1") int fromMonth, @RequestParam(name = "toMonth", defaultValue = "12") int toMonth) {
        return csv("gl-budget-" + company + "-" + year + ".csv", service.budgetCsv(service.budgetVsActual(CompanyScope.require(company), framework, year, fromMonth, toMonth)));
    }

    @GetMapping("/regrouping")
    @RequirePermission(FiB2.P_REGROUP_READ)
    public Map<String, Object> regrouping(@RequestParam("company") String company, @RequestParam("asOf") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) { return service.regrouping(CompanyScope.require(company), asOf); }

    @GetMapping("/regrouping/export")
    @RequirePermission(FiB2.P_REGROUP_READ)
    public Map<String, Object> regroupingExport(@RequestParam("company") String company, @RequestParam("asOf") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return csv("regrouping-" + company + "-" + asOf + ".csv", service.regroupCsv(service.regrouping(CompanyScope.require(company), asOf)));
    }

    @GetMapping("/cheques/register")
    @RequirePermission(FiB2.P_CHEQUE_REGISTER_READ)
    public Map<String, Object> cheques(@RequestParam("company") String company, @RequestParam(name = "status", required = false) String status) { return service.chequeRegister(CompanyScope.require(company), status); }

    @GetMapping("/cheques/register/export")
    @RequirePermission(FiB2.P_CHEQUE_REGISTER_READ)
    public Map<String, Object> chequesExport(@RequestParam("company") String company, @RequestParam(name = "status", required = false) String status) {
        return csv("cheques-" + company + ".csv", service.chequeCsv(service.chequeRegister(CompanyScope.require(company), status)));
    }

    @GetMapping("/journal-templates/{number}/draft")
    @RequirePermission(FiB2.P_TEMPLATE_DRAFT)
    public Map<String, Object> templateDraft(@PathVariable("number") String number, @RequestParam("date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        Map<String, Object> m = service.templateDraft(number, date);
        CompanyScope.require((String) m.get("companyCode"));
        return m;
    }
}
