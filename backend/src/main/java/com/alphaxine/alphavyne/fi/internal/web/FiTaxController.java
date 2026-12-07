package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiTax;
import com.alphaxine.alphavyne.fi.api.TaxApi;
import com.alphaxine.alphavyne.fi.internal.service.TaxProviderService;
import com.alphaxine.alphavyne.fi.internal.service.TaxService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The jurisdiction-neutral tax structure: engine status, configuration check and a calculation preview. Everything is computed from configured tax codes and rules only; nothing is posted. */
@RestController
@RequestMapping("/api/finance/tax")
public class FiTaxController {
    public record CalcRequest(String companyCode, String taxCode, String date, Long base, String direction) {}

    private final TaxService tax;
    private final TaxProviderService providers;

    public FiTaxController(TaxService tax, TaxProviderService providers) {
        this.tax = tax;
        this.providers = providers;
    }

    @GetMapping("/status")
    @RequirePermission(FiTax.P_TAX_READ)
    public Map<String, Object> status(@RequestParam("company") String company) { return tax.status(CompanyScope.require(company), providers.providerNames()); }

    @GetMapping("/check")
    @RequirePermission(FiTax.P_TAX_READ)
    public List<TaxService.Finding> check() { return tax.check(); }

    @PostMapping("/calculate")
    @RequirePermission(FiTax.P_TAX_CALCULATE)
    public TaxApi.Calculation calculate(@RequestBody CalcRequest r) {
        if (r == null || r.base() == null) throw new PlatformException.BadRequest("base (minor units) is required.");
        String dir = r.direction() == null || r.direction().isBlank() ? null : r.direction().trim().toUpperCase(java.util.Locale.ROOT);
        if (dir != null && !dir.equals(FiTax.INPUT) && !dir.equals(FiTax.OUTPUT)) throw new PlatformException.BadRequest("direction must be INPUT or OUTPUT.");
        LocalDate on;
        try { on = LocalDate.parse(r.date()); } catch (RuntimeException e) { throw new PlatformException.BadRequest("date must be yyyy-MM-dd."); }
        return tax.calculate(CompanyScope.require(r.companyCode()), r.taxCode(), on, r.base(), dir);
    }
}
