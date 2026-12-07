package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.internal.service.CloseService;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Close-cycle analytics (FI-007): how long closes of a company took and which tasks were skipped. */
@RestController
@RequestMapping("/api/finance/close")
public class FiCloseController {
    private final CloseService close;

    public FiCloseController(CloseService close) { this.close = close; }

    @GetMapping("/analytics")
    @RequirePermission("fi.closerun.read")
    public CloseService.Analytics analytics(@RequestParam(name = "company") String company) {
        CompanyScope.require(company);
        return close.analytics(company);
    }
}
