package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiPermissions;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalYearClose;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.service.RevaluationService;
import com.alphaxine.alphavyne.fi.internal.service.YearEndService;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Period-end processes: fiscal-year close and foreign-currency revaluation. */
@RestController
@RequestMapping("/api/finance/period-end")
public class YearEndController {
    public record CloseRequest(String companyCode, Integer fiscalYear) {}

    public record RevaluationRequest(String companyCode, LocalDate asOf) {}

    private final YearEndService yearEnd;
    private final RevaluationService revaluation;

    public YearEndController(YearEndService yearEnd, RevaluationService revaluation) {
        this.yearEnd = yearEnd;
        this.revaluation = revaluation;
    }

    @GetMapping("/year-end/preview")
    @RequirePermission(FiPermissions.YEAR_END_READ)
    public YearEndService.Preview preview(@RequestParam(name = "company") String company, @RequestParam(name = "fy") int fy) {
        return yearEnd.preview(CompanyScope.require(company), fy);
    }

    @GetMapping("/year-end/closed")
    @RequirePermission(FiPermissions.YEAR_END_READ)
    public List<FiscalYearClose> closed(@RequestParam(name = "company") String company) {
        return yearEnd.closes(CompanyScope.require(company));
    }

    @GetMapping("/year-end/carry-forward")
    @RequirePermission(FiPermissions.YEAR_END_READ)
    public List<LedgerStore.CarryRow> carryForward(@RequestParam(name = "company") String company, @RequestParam(name = "fy") int fy,
                                                   @RequestParam(name = "framework", defaultValue = "IND_AS") Ledger framework) {
        return yearEnd.carryForward(CompanyScope.require(company), fy, framework);
    }

    @PostMapping("/year-end/close")
    @RequirePermission(FiPermissions.YEAR_END_CLOSE)
    @ResponseStatus(HttpStatus.CREATED)
    public YearEndService.Result close(@RequestBody CloseRequest req) {
        if (req.fiscalYear() == null) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Fiscal year is required.");
        return yearEnd.close(CompanyScope.require(req.companyCode()), req.fiscalYear(), CurrentUser.username());
    }

    @GetMapping("/revaluation/preview")
    @RequirePermission(FiPermissions.REVALUATION_RUN)
    public RevaluationService.Preview revaluationPreview(@RequestParam(name = "company") String company,
            @RequestParam(name = "asOf") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return revaluation.preview(CompanyScope.require(company), asOf);
    }

    @PostMapping("/revaluation/run")
    @RequirePermission(FiPermissions.REVALUATION_RUN)
    @ResponseStatus(HttpStatus.CREATED)
    public RevaluationService.Result runRevaluation(@RequestBody RevaluationRequest req) {
        return revaluation.run(CompanyScope.require(req.companyCode()), req.asOf(), CurrentUser.username());
    }
}
