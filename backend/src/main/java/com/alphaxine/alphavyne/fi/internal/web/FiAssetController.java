package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiAssetPermissions;
import com.alphaxine.alphavyne.fi.internal.service.AssetService;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/finance/assets")
public class FiAssetController {
    private final AssetService assets;

    public FiAssetController(AssetService assets) { this.assets = assets; }

    @GetMapping("/register")
    @RequirePermission(FiAssetPermissions.REGISTER_READ)
    public AssetService.Register register(@RequestParam(name = "company") String company, @RequestParam(name = "status", required = false) String status) {
        CompanyScope.require(company);
        return assets.register(company, status);
    }

    /** What a depreciation run through the period would book, per asset (nothing is written). */
    @GetMapping("/depreciation-preview")
    @RequirePermission(FiAssetPermissions.REGISTER_READ)
    public List<AssetService.RunLine> preview(@RequestParam(name = "company") String company, @RequestParam(name = "period") String period) {
        CompanyScope.require(company);
        try { return assets.plan(company, java.time.YearMonth.parse(period), null); }
        catch (java.time.format.DateTimeParseException e) { throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Period must look like 2026-11."); }
    }
}
