package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiW3Statutory;
import com.alphaxine.alphavyne.fi.internal.service.FiStatutoryService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Gap wave 3 Finance, statutory workings (FI-127, 126, 167, 070, 129). Compute never saves; commit stores the computed working. */
@RestController
@RequestMapping("/api/finance/w3/statutory")
public class FiW3StatutoryController {
    private final FiStatutoryService svc;

    public FiW3StatutoryController(FiStatutoryService svc) { this.svc = svc; }

    private static java.time.LocalDate d(String s) {
        if (s == null || s.isBlank()) throw new PlatformException.Invalid("A date is needed (YYYY-MM-DD).");
        return FiW3AssetController.date(s);
    }

    @PostMapping("/compute")
    @RequirePermission(FiW3Statutory.P_COMPUTE)
    public Map<String, Object> compute(@RequestBody Map<String, Object> b) {
        String company = Data.str(b, "company");
        CompanyScope.require(company);
        String rule = Data.str(b, "rule");
        switch (String.valueOf(Data.str(b, "engine"))) {
            case "TCS": return svc.tcs(company, rule, Data.str(b, "party"), d(Data.str(b, "date")), Data.lng(b, "amount"), Data.bool(b, "tdsDeducted"), Data.bool(b, "altRate"));
            case "GST_ADVANCE": return svc.gstAdvance(company, rule, d(Data.str(b, "date")), Data.lng(b, "amount"), Data.bool(b, "intraState"));
            case "LATE_INTEREST": return svc.lateInterest(company, rule, Data.lng(b, "principal"), d(Data.str(b, "dueDate")), d(Data.str(b, "paidDate")), Data.bool(b, "withFee"));
            case "REMITTANCE": return svc.remittance(company, rule, d(Data.str(b, "date")), Data.lng(b, "amount"), Data.str(b, "beneficiary"), Data.str(b, "country"), Data.str(b, "purposeCode"));
            case "ADVANCE_TAX": return svc.advanceTax(company, rule, (int) Data.lng(b, "fiscalYear"), Data.lng(b, "estimatedTax"), Data.lng(b, "paid"), d(Data.str(b, "asOf")));
            case "DEFERRED_TAX": return svc.deferredTax(company, rule, d(Data.str(b, "asOf")), Data.lines(b));
            default: throw new PlatformException.Invalid("The engine is one of " + FiW3Statutory.ENGINES + ".");
        }
    }

    @GetMapping("/gst-adjust")
    @RequirePermission(FiW3Statutory.P_COMPUTE)
    public Map<String, Object> gstAdjust(@RequestParam("invoiceTax") long invoiceTax, @RequestParam("advanceTaxPaid") long advanceTaxPaid) { return svc.gstAdjust(invoiceTax, advanceTaxPaid); }

    @PostMapping("/commit")
    @RequirePermission(FiW3Statutory.P_COMMIT)
    public Doc commit(@RequestBody Map<String, Object> working) { CompanyScope.require(Data.str(working, "companyCode")); return svc.commit(working, CurrentUser.require()); }

    @GetMapping("/list")
    @RequirePermission(FiW3Statutory.P_READ)
    public List<Doc> list(@RequestParam("company") String company, @RequestParam(name = "engine", required = false) String engine) { CompanyScope.require(company); return svc.list(company, engine); }
}
