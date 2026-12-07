package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.internal.service.IntercompanyService;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The consolidated trial balance of an intercompany elimination run (FI-010). */
@RestController
@RequestMapping("/api/finance/consolidation")
public class FiIntercompanyController {
    private final IntercompanyService ic;
    private final DocEngine engine;

    public FiIntercompanyController(IntercompanyService ic, DocEngine engine) { this.ic = ic; this.engine = engine; }

    @GetMapping("/{run}/trial-balance")
    @RequirePermission("fi.icelim.read")
    public Map<String, Object> trialBalance(@PathVariable("run") String run) {
        engine.get("fi", "ICELIM", run, CurrentUser.require());
        return ic.consolidatedTrialBalance(run);
    }
}
