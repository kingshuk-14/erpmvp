package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiW1;
import com.alphaxine.alphavyne.fi.internal.service.BankReconciliationService;
import com.alphaxine.alphavyne.fi.internal.service.AccountGroupService;
import com.alphaxine.alphavyne.fi.internal.service.IntercompanyReconService;
import com.alphaxine.alphavyne.fi.internal.service.JournalCopyService;
import com.alphaxine.alphavyne.fi.internal.service.ScheduledReportService;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import org.springframework.web.bind.annotation.PathVariable;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Gap wave 1 Finance reads. Read only; the company scope is checked on every call. */
@RestController
@RequestMapping("/api/finance/w1")
public class FiW1Controller {
    private final BankReconciliationService bank;
    private final ScheduledReportService reports;
    private final JournalCopyService copy;
    private final IntercompanyReconService icRecon;
    private final AccountGroupService groups;

    public FiW1Controller(BankReconciliationService bank, ScheduledReportService reports, JournalCopyService copy, IntercompanyReconService icRecon, AccountGroupService groups) { this.bank = bank; this.reports = reports; this.copy = copy; this.icRecon = icRecon; this.groups = groups; }

    @GetMapping("/bank/gl-items")
    @RequirePermission(FiW1.P_BANK_GL_READ)
    public Map<String, Object> glItems(@RequestParam("company") String company, @RequestParam("bankAccount") String bankAccount) {
        CompanyScope.require(company);
        return Data.mapOf("companyCode", company, "bankAccount", bankAccount, "items", bank.glOutstanding(company, bankAccount));
    }

    @GetMapping("/reports")
    @RequirePermission(FiW1.P_REPORT_READ)
    public Map<String, Object> reportList() { return Data.mapOf("reports", reports.catalogue()); }

    @GetMapping("/reports/{id}/download")
    @RequirePermission(FiW1.P_REPORT_READ)
    public Map<String, Object> reportDownload(@PathVariable("id") String id, @RequestParam("company") String company, @RequestParam("period") String period) {
        CompanyScope.require(company);
        try { return ScheduledReportService.asFile(reports.render(id, company, YearMonth.parse(period))); }
        catch (DateTimeParseException e) { throw new PlatformException.Invalid("Give the month as YYYY-MM."); }
    }

    @GetMapping("/journals/{number}/copy")
    @RequirePermission(FiW1.P_JOURNAL_COPY)
    public Map<String, Object> journalCopy(@PathVariable("number") String number, @RequestParam("company") String company, @RequestParam("date") String date, @RequestParam(name = "mirror", defaultValue = "false") boolean mirror) {
        CompanyScope.require(company);
        try { return copy.draft(company, number, java.time.LocalDate.parse(date), mirror); }
        catch (DateTimeParseException e) { throw new PlatformException.Invalid("Give the date as YYYY-MM-DD."); }
    }

    @GetMapping("/intercompany/reconciliation")
    @RequirePermission(FiW1.P_IC_RECON)
    public Map<String, Object> icReconciliation(@RequestParam("companyA") String a, @RequestParam("companyB") String b, @RequestParam("asOf") String asOf) {
        CompanyScope.require(a); CompanyScope.require(b);
        try { return icRecon.reconcile(a, b, java.time.LocalDate.parse(asOf)); }
        catch (DateTimeParseException e) { throw new PlatformException.Invalid("Give the date as YYYY-MM-DD."); }
    }

    @GetMapping("/accounts/group-check")
    @RequirePermission(FiW1.P_ACCOUNT_GROUP_READ)
    public Map<String, Object> accountGroupCheck() { return groups.check(); }
}
