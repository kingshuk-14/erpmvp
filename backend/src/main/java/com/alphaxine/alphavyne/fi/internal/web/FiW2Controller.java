package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiW2;
import com.alphaxine.alphavyne.fi.internal.service.FiW2Service;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Gap wave 2 Finance: saved reports, income statement by function, number ranges (reads) and the mass change and copy of account assignments (preview unless fi.account.mass_change_enabled is on). The company scope is checked on every call. */
@RestController
@RequestMapping("/api/finance/w2")
public class FiW2Controller {
    private final FiW2Service service;

    public FiW2Controller(FiW2Service service) { this.service = service; }

    private static LocalDate date(String s) {
        if (s == null || s.isBlank()) return null;
        try { return LocalDate.parse(s); } catch (DateTimeParseException e) { throw new PlatformException.Invalid("Give the date as YYYY-MM-DD."); }
    }

    @GetMapping("/reports")
    @RequirePermission(FiW2.P_REPORT_RUN)
    public Map<String, Object> reports() { return Data.mapOf("reports", service.definitions()); }

    @GetMapping("/reports/{code}/run")
    @RequirePermission(FiW2.P_REPORT_RUN)
    public Map<String, Object> run(@PathVariable("code") String code, @RequestParam("company") String company, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        CompanyScope.require(company);
        return service.run(company, code, date(from), date(to));
    }

    @GetMapping("/reports/{code}/export")
    @RequirePermission(FiW2.P_REPORT_RUN)
    public Map<String, Object> export(@PathVariable("code") String code, @RequestParam("company") String company, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        CompanyScope.require(company);
        return Data.mapOf("filename", "report-" + code + "-" + company + ".csv", "mediaType", "text/csv", "content", service.csv(service.run(company, code, date(from), date(to))));
    }

    @GetMapping("/functional-statement")
    @RequirePermission(FiW2.P_FUNCTION_PNL)
    public Map<String, Object> functional(@RequestParam("company") String company, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        CompanyScope.require(company);
        return service.functionalStatement(company, date(from), date(to));
    }

    @GetMapping("/number-ranges")
    @RequirePermission(FiW2.P_NUMBER_RANGES)
    public Map<String, Object> numberRanges(@RequestParam("company") String company) { CompanyScope.require(company); return service.numberRanges(company); }

    @GetMapping("/report-packs/{code}/run")
    @RequirePermission(FiW2.P_REPORT_RUN)
    public Map<String, Object> runPack(@PathVariable("code") String code, @RequestParam("company") String company, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        CompanyScope.require(company);
        return service.runPack(company, code, date(from), date(to));
    }

    @GetMapping("/asset-groups")
    @RequirePermission(FiW2.P_ASSET_GROUPS)
    public Map<String, Object> assetGroups(@RequestParam("company") String company) { CompanyScope.require(company); return service.assetGroups(company); }

    @GetMapping("/asset-inventory")
    @RequirePermission(FiW2.P_ASSET_INVENTORY)
    public Map<String, Object> assetInventory(@RequestParam("company") String company, @RequestParam("inventory") String inventory) { CompanyScope.require(company); return service.assetInventory(company, inventory); }

    /** The preview of a mass change (nothing is changed). */
    @GetMapping("/accounts/mass-change-preview")
    @RequirePermission(FiW2.P_MASS_CHANGE)
    public Map<String, Object> massChangePreview(@RequestParam("accounts") String accounts, @RequestParam(name = "indAsLine", required = false) String indAs, @RequestParam(name = "gaapLine", required = false) String gaap, @RequestParam(name = "active", required = false) String active) {
        Boolean a = active == null || active.isBlank() ? null : Boolean.valueOf(active);
        return service.massChange(new FiW2Service.MassChange(accounts, blank(indAs), blank(gaap), a, null), false, CurrentUser.username());
    }

    @GetMapping("/accounts/copy-assignment-preview")
    @RequirePermission(FiW2.P_MASS_CHANGE)
    public Map<String, Object> copyPreview(@RequestParam("source") String source, @RequestParam("target") String target, @RequestParam(name = "accounts", required = false) String accounts) {
        CompanyScope.require(source); CompanyScope.require(target);
        return service.copyAssignment(source, target, blank(accounts), false, CurrentUser.username());
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s; }

    /** Body: accounts (codes and ranges), indAsLine, gaapLine, active (true/false), apply (true = carry out; needs fi.account.mass_change_enabled). */
    @PostMapping("/accounts/mass-change")
    @RequirePermission(FiW2.P_MASS_CHANGE)
    public Map<String, Object> massChange(@RequestBody Map<String, Object> body) {
        Boolean active = body.get("active") == null || String.valueOf(body.get("active")).isBlank() ? null : Boolean.valueOf(String.valueOf(body.get("active")));
        return service.massChange(new FiW2Service.MassChange(Data.str(body, "accounts"), Data.str(body, "indAsLine"), Data.str(body, "gaapLine"), active, null), Data.bool(body, "apply"), CurrentUser.username());
    }

    @PostMapping("/accounts/copy-assignment")
    @RequirePermission(FiW2.P_MASS_CHANGE)
    public Map<String, Object> copyAssignment(@RequestBody Map<String, Object> body) {
        CompanyScope.require(String.valueOf(body.get("source"))); CompanyScope.require(String.valueOf(body.get("target")));
        return service.copyAssignment(String.valueOf(body.get("source")), String.valueOf(body.get("target")), Data.str(body, "accounts"), Data.bool(body, "apply"), CurrentUser.username());
    }
}
