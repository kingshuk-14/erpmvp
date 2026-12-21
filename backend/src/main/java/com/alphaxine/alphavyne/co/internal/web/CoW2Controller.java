package com.alphaxine.alphavyne.co.internal.web;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoW2;
import com.alphaxine.alphavyne.co.internal.service.CoW2Service;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Gap wave 2 Controlling: plan against actual by quarter or week, group roll-up and the standard hierarchy check (reads), planned allocation (proposal; a draft plan only while co.plan.allocation_enabled is on). Company scope is checked on every call. */
@RestController
@RequestMapping("/api/co/w2")
public class CoW2Controller {
    private final CoW2Service service;
    private final DocEngine engine;
    private final ConfigApi config;

    public CoW2Controller(CoW2Service service, DocEngine engine, ConfigApi config) { this.service = service; this.engine = engine; this.config = config; }

    private static String company(String c) {
        Principal by = CurrentUser.require();
        if (!by.canAccess(Principal.SCOPE_COMPANY_CODE, c)) throw new PlatformException.Forbidden("You have no access to company code " + c + ".");
        return c;
    }

    @GetMapping("/plan-periods")
    @RequirePermission(CoW2.P_PLAN_PERIODS)
    public Map<String, Object> planPeriods(@RequestParam("company") String company, @RequestParam("plan") String plan, @RequestParam(name = "granularity", defaultValue = "QUARTER") String granularity, @RequestParam(name = "costCentre", required = false) String costCentre) {
        return service.planPeriods(company(company), plan, granularity, costCentre);
    }

    @GetMapping("/group-rollup")
    @RequirePermission(CoW2.P_GROUP_ROLLUP)
    public Map<String, Object> groupRollup(@RequestParam("company") String company, @RequestParam("hierarchy") String hierarchy, @RequestParam("plan") String plan, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        return service.groupRollup(company(company), hierarchy, plan, blank(from), blank(to));
    }

    @GetMapping("/areas")
    @RequirePermission(CoW2.P_AREAS)
    public Map<String, Object> areas() { return service.areas(); }

    @GetMapping("/standard-hierarchy-check")
    @RequirePermission(CoW2.P_GROUP_ROLLUP)
    public Map<String, Object> standardCheck(@RequestParam("company") String company, @RequestParam("plan") String plan) { return service.standardCheck(company(company), plan); }

    /** The proposal only (nothing is saved): company, plan, cycles in order. */
    @GetMapping("/plan-allocation")
    @RequirePermission(CoW2.P_PLAN_ALLOCATE)
    public Map<String, Object> planAllocationProposal(@RequestParam("company") String company, @RequestParam("plan") String plan, @RequestParam("cycles") String cycles) {
        List<String> list = new ArrayList<>();
        for (String c : cycles.split(",")) if (!c.isBlank()) list.add(c.trim());
        return service.planAllocation(company(company), plan, list);
    }

    /** Body: company, plan, cycles (comma separated, in order), save (true = create the draft plan; needs co.plan.allocation_enabled). */
    @PostMapping("/plan-allocation")
    @RequirePermission(CoW2.P_PLAN_ALLOCATE)
    @SuppressWarnings("unchecked")
    public Map<String, Object> planAllocation(@RequestBody Map<String, Object> body) {
        String company = company(String.valueOf(body.get("company")));
        List<String> cycles = new ArrayList<>();
        for (String c : String.valueOf(body.get("cycles")).split(",")) if (!c.isBlank()) cycles.add(c.trim());
        Map<String, Object> r = service.planAllocation(company, String.valueOf(body.get("plan")), cycles);
        if (Data.bool(body, "save")) {
            if (!config.bool(CoW2.CFG_PLAN_ALLOCATION, company)) throw new PlatformException.Invalid(CoW2.CFG_PLAN_ALLOCATION + " is off: the allocation is a proposal only.");
            Doc d = engine.create("co", CoDocTypes.PLAN, (Map<String, Object>) r.get("header"), (List<Map<String, Object>>) r.get("lines"), CurrentUser.require());
            r.put("saved", true); r.put("planNumber", d.number());
        }
        return r;
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s; }
}
