package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiW3Assets;
import com.alphaxine.alphavyne.fi.internal.service.FiAssetAreaService;
import com.alphaxine.alphavyne.fi.internal.service.FiAucService;
import com.alphaxine.alphavyne.fi.internal.service.FiLeaseService;
import com.alphaxine.alphavyne.fi.internal.service.FiTaxBlockService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Gap wave 3 Finance, fixed assets and leases: area values and previews, the tax block workings, the AuC and lease reports. The company scope is checked on every call; every switch is off by default. */
@RestController
@RequestMapping("/api/finance/w3")
public class FiW3AssetController {
    private final FiAssetAreaService areas;
    private final FiTaxBlockService blocks;
    private final FiLeaseService leases;
    private final FiAucService auc;

    public FiW3AssetController(FiAssetAreaService areas, FiTaxBlockService blocks, FiLeaseService leases, FiAucService auc) { this.areas = areas; this.blocks = blocks; this.leases = leases; this.auc = auc; }

    static LocalDate date(String s) {
        if (s == null || s.isBlank()) return LocalDate.now();
        try { return LocalDate.parse(s); } catch (DateTimeParseException e) { throw new PlatformException.Invalid("Give the date as YYYY-MM-DD."); }
    }

    @GetMapping("/asset-areas")
    @RequirePermission(FiW3Assets.P_AREA_REPORT)
    public Map<String, Object> assetAreas(@RequestParam("company") String company, @RequestParam(name = "area", required = false) String area) { CompanyScope.require(company); return areas.report(company, area); }

    @GetMapping("/asset-areas/preview")
    @RequirePermission(FiW3Assets.P_AREA_REPORT)
    public Map<String, Object> preview(@RequestParam("company") String company, @RequestParam("area") String area, @RequestParam("period") String period) { CompanyScope.require(company); return areas.preview(company, area, period); }

    @PostMapping("/asset-areas/life")
    @RequirePermission(FiW3Assets.P_AREA_LIFE)
    public Map<String, Object> life(@RequestBody Map<String, Object> body) {
        String company = Data.str(body, "company");
        CompanyScope.require(company);
        return areas.changeLife(company, Data.str(body, "asset"), Data.str(body, "area"), Data.lng(body, "lifeMonths"), CurrentUser.require());
    }

    @GetMapping("/tax-blocks/compute")
    @RequirePermission(FiW3Assets.P_TAXBLOCK_COMPUTE)
    public Map<String, Object> compute(@RequestParam("company") String company, @RequestParam("block") String block, @RequestParam("year") long year) { CompanyScope.require(company); return blocks.compute(company, block, year); }

    @PostMapping("/tax-blocks/commit")
    @RequirePermission(FiW3Assets.P_TAXBLOCK_COMMIT)
    public Map<String, Object> commit(@RequestBody Map<String, Object> body) {
        String company = Data.str(body, "company");
        CompanyScope.require(company);
        return blocks.commit(company, Data.str(body, "block"), Data.lng(body, "year"), CurrentUser.username());
    }

    @GetMapping("/leases/schedule")
    @RequirePermission(FiW3Assets.P_LEASE_REPORT)
    public Map<String, Object> schedule(@RequestParam("lease") String lease) {
        Map<String, Object> s = leases.schedule(lease);
        CompanyScope.require(String.valueOf(s.get("companyCode")));
        return s;
    }

    @GetMapping("/leases/maturity")
    @RequirePermission(FiW3Assets.P_LEASE_REPORT)
    public Map<String, Object> maturity(@RequestParam("company") String company, @RequestParam(name = "asOf", required = false) String asOf) { CompanyScope.require(company); return leases.maturity(company, date(asOf)); }

    @GetMapping("/auc/report")
    @RequirePermission(FiW3Assets.P_AUC_REPORT)
    public Map<String, Object> aucReport(@RequestParam("company") String company) { CompanyScope.require(company); return auc.report(company); }
}
