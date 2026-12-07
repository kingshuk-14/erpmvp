package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiExt;
import com.alphaxine.alphavyne.fi.internal.service.TreasuryService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Cash position and forecast (FI-011), read-only, limited to the company codes the user may access. */
@RestController
@RequestMapping("/api/finance/treasury")
public class FiTreasuryController {
    private final TreasuryService treasury;

    public FiTreasuryController(TreasuryService treasury) { this.treasury = treasury; }

    @GetMapping("/position")
    @RequirePermission(FiExt.TREASURY_READ)
    public Map<String, Object> position(@RequestParam("company") String company, @RequestParam(name = "asOf", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
                                        @RequestParam(name = "weeks", required = false) Integer weeks) {
        Principal p = CurrentUser.require();
        if (!p.canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + ".");
        return treasury.position(company, asOf == null ? LocalDate.now() : asOf, weeks == null ? 8 : weeks);
    }
}
