package com.alphaxine.alphavyne.ps.internal.web;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW1;
import com.alphaxine.alphavyne.ps.internal.service.PsW1Reports;
import com.alphaxine.alphavyne.ps.internal.service.PsW1Service;
import org.springframework.web.bind.annotation.RequestParam;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Gap wave 1 Project System reads: budget by fiscal year and the Microsoft Project export. Each goes through the document engine first so company scope and project access apply. */
@RestController
@RequestMapping("/api/ps/w1")
public class PsW1Controller {
    private final DocEngine engine;
    private final PsW1Service service;
    private final PsW1Reports reports;

    public PsW1Controller(DocEngine engine, PsW1Service service, PsW1Reports reports) { this.engine = engine; this.service = service; this.reports = reports; }

    private Doc project(String number) { return engine.get("ps", PsDocTypes.PROJECT, number, CurrentUser.require()); }

    @GetMapping("/projects/{number}/budget-by-year")
    @RequirePermission(PsW1.P_BUDGET_YEAR_READ)
    public Map<String, Object> budgetByYear(@PathVariable("number") String number) { project(number); return service.budgetByYear(number); }

    @GetMapping("/projects/{number}/export-msp")
    @RequirePermission(PsW1.P_PROJECT_EXPORT)
    public Map<String, Object> exportMsp(@PathVariable("number") String number) { project(number); return service.mspExport(number); }

    @GetMapping("/backlog")
    @RequirePermission(PsW1.P_BACKLOG_READ)
    public Map<String, Object> backlog(@RequestParam("company") String company) {
        var by = CurrentUser.require();
        if (!by.canAccess(com.alphaxine.alphavyne.platform.security.Principal.SCOPE_COMPANY_CODE, company)) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Forbidden("You have no access to company code " + company + ".");
        return reports.backlog(company, prj -> { try { engine.get("ps", PsDocTypes.PROJECT, prj.number(), by); return true; } catch (RuntimeException e) { return false; } });
    }

    @GetMapping("/resources")
    @RequirePermission(PsW1.P_RESOURCE_FIND)
    public Map<String, Object> resources(@RequestParam(name = "skills", required = false) String skills) { return reports.resources(skills); }
}
