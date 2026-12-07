package com.alphaxine.alphavyne.co.internal.web;

import com.alphaxine.alphavyne.co.api.CoPermissions;
import com.alphaxine.alphavyne.co.internal.service.ActivityCostingService;
import com.alphaxine.alphavyne.co.internal.service.CostingService;
import com.alphaxine.alphavyne.co.internal.service.HierarchyService;
import com.alphaxine.alphavyne.co.internal.service.InternalOrderService;
import com.alphaxine.alphavyne.co.internal.service.PlanningService;
import com.alphaxine.alphavyne.co.internal.service.ProfitabilityService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.DocRequests;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/co")
public class CoController {
    private final DocEngine engine;
    private final CostingService costing;
    private final ProfitabilityService profitability;
    private final PlanningService planning;
    private final InternalOrderService orders;
    private final ActivityCostingService abc;
    private final HierarchyService hierarchies;

    public CoController(DocEngine engine, CostingService costing, ProfitabilityService profitability, PlanningService planning, InternalOrderService orders, ActivityCostingService abc, HierarchyService hierarchies) {
        this.engine = engine; this.costing = costing; this.profitability = profitability; this.planning = planning; this.orders = orders; this.abc = abc; this.hierarchies = hierarchies;
    }

    @GetMapping("/docs/{kind}")
    @RequirePermission(CoPermissions.MODULE_ACCESS)
    public List<Doc> list(@PathVariable("kind") String kind, @RequestParam(name = "company", required = false) String company, @RequestParam(name = "status", required = false) String status, @RequestParam(name = "q", required = false) String q) {
        return engine.list("co", kind, RecordStore.Query.of(kind).company(company).status(status).text(q), CurrentUser.require());
    }

    @GetMapping("/docs/{kind}/{number}")
    @RequirePermission(CoPermissions.MODULE_ACCESS)
    public Doc get(@PathVariable("kind") String kind, @PathVariable("number") String number) { return engine.get("co", kind, number, CurrentUser.require()); }

    @PostMapping("/docs/{kind}")
    @RequirePermission(CoPermissions.MODULE_ACCESS)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc create(@PathVariable("kind") String kind, @RequestBody DocRequests.Body body) { return engine.create("co", kind, body.header(), body.lines(), CurrentUser.require()); }

    @PutMapping("/docs/{kind}/{number}")
    @RequirePermission(CoPermissions.MODULE_ACCESS)
    public Doc update(@PathVariable("kind") String kind, @PathVariable("number") String number, @RequestBody DocRequests.Body body) {
        return engine.update("co", kind, number, body.header(), body.lines(), body.version(), CurrentUser.require());
    }

    @PostMapping("/docs/{kind}/{number}/actions/{action}")
    @RequirePermission(CoPermissions.MODULE_ACCESS)
    public Doc action(@PathVariable("kind") String kind, @PathVariable("number") String number, @PathVariable("action") String action, @RequestBody DocRequests.Action body) {
        return engine.transition("co", kind, number, action, body.params(), CurrentUser.require());
    }

    private static LocalDate date(String s) {
        try { return s == null || s.isBlank() ? null : LocalDate.parse(s); } catch (DateTimeParseException e) { throw new PlatformException.Invalid("Dates look like 2026-11-30."); }
    }

    private static void scope(String company) {
        Principal p = CurrentUser.require();
        if (!p.canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + ".");
    }

    @GetMapping("/actuals")
    @RequirePermission(CoPermissions.ACTUALS_READ)
    public Map<String, Object> actuals(@RequestParam("company") String company, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to, @RequestParam(name = "costCentre", required = false) String costCentre) {
        scope(company);
        return costing.actuals(company, date(from), date(to), costCentre);
    }

    @GetMapping("/variances")
    @RequirePermission(CoPermissions.VARIANCE_READ)
    public Map<String, Object> variances(@RequestParam("company") String company, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to, @RequestParam(name = "material", required = false) String material) {
        scope(company);
        return costing.variances(company, date(from), date(to), material);
    }

    @SuppressWarnings("unchecked")
    @PostMapping("/forecast/save")
    @RequirePermission("co.coplan.create")
    @ResponseStatus(HttpStatus.CREATED)
    public Doc saveForecast(@RequestBody Map<String, Object> body) {
        String company = String.valueOf(body.get("company"));
        scope(company);
        Map<String, Object> plan = planning.forecastAsPlan(company, String.valueOf(body.get("plan")), (String) body.get("asOf"), (String) body.get("scenario"), (String) body.get("name"));
        return engine.create("co", "COPLAN", (Map<String, Object>) plan.get("header"), (List<Map<String, Object>>) plan.get("lines"), CurrentUser.require());
    }

    @PostMapping("/plans/top-down")
    @RequirePermission(CoPermissions.FORECAST_READ)
    public Map<String, Object> topDown(@RequestBody Map<String, Object> b) {
        String company = String.valueOf(b.get("company"));
        scope(company);
        Map<String, Long> weights = new java.util.LinkedHashMap<>();
        if (b.get("weights") instanceof Map<?, ?> w) w.forEach((k, v) -> weights.put(String.valueOf(k), ((Number) v).longValue()));
        List<String> ccs = new java.util.ArrayList<>();
        if (b.get("costCentres") instanceof List<?> l) l.forEach(x -> ccs.add(String.valueOf(x)));
        try {
            return planning.topDown(company, ((Number) b.get("year")).intValue(), String.valueOf(b.get("costElement")), ((Number) b.get("total")).longValue(), (String) b.get("basis"), weights, ccs, ((Number) b.get("fromMonth")).intValue(), ((Number) b.get("toMonth")).intValue());
        } catch (NullPointerException | ClassCastException e) { throw new PlatformException.Invalid("Give company, year, costElement, total, costCentres, fromMonth and toMonth (numbers as numbers)."); }
    }

    @GetMapping("/plans/{number}/export")
    @RequirePermission("co.coplan.read")
    public Map<String, Object> exportPlan(@PathVariable("number") String number) {
        Doc d = engine.get("co", "COPLAN", number, CurrentUser.require());
        return Map.of("plan", number, "csv", planning.exportCsv(d));
    }

    @PostMapping("/plans/import")
    @RequirePermission("co.coplan.create")
    @ResponseStatus(HttpStatus.CREATED)
    public Doc importPlan(@RequestBody Map<String, Object> b) {
        Map<String, Object> header = new java.util.LinkedHashMap<>();
        for (String k : new String[] {"name", "companyCode", "year", "planKind", "currency"}) header.put(k, b.get(k));
        scope(String.valueOf(header.get("companyCode")));
        return engine.create("co", "COPLAN", header, planning.parseCsv((String) b.get("csv")), CurrentUser.require());
    }

    @GetMapping("/actual-costs")
    @RequirePermission(CoPermissions.VARIANCE_READ)
    public Map<String, Object> actualCosts(@RequestParam("company") String company, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        scope(company);
        return costing.actualCosts(company, date(from), date(to));
    }

    @GetMapping("/profitability")
    @RequirePermission(CoPermissions.PROFIT_READ)
    public Map<String, Object> profitability(@RequestParam("company") String company, @RequestParam(name = "by", defaultValue = "product") String by, @RequestParam(name = "then", required = false) String then,
                                             @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        scope(company);
        return profitability.analyse(company, date(from), date(to), by, then);
    }

    @GetMapping("/forecast")
    @RequirePermission(CoPermissions.FORECAST_READ)
    public Map<String, Object> forecast(@RequestParam("company") String company, @RequestParam("plan") String plan, @RequestParam(name = "asOf", required = false) String asOf, @RequestParam(name = "scenario", required = false) String scenario) {
        scope(company);
        return planning.forecast(company, plan, asOf, scenario);
    }

    @GetMapping("/variance-dashboard")
    @RequirePermission(CoPermissions.DASH_READ)
    public Map<String, Object> varianceDashboard(@RequestParam("company") String company, @RequestParam("plan") String plan, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to,
                                                 @RequestParam(name = "costCentre", required = false) String costCentre) {
        scope(company);
        return planning.variance(company, plan, from, to, costCentre);
    }

    @GetMapping("/orders/{number}/position")
    @RequirePermission(CoPermissions.ACTUALS_READ)
    public Map<String, Object> orderPosition(@PathVariable("number") String number) {
        return orders.position(engine.get("co", "INTORDER", number, CurrentUser.require()));
    }

    @GetMapping("/hierarchy/{number}/rollup")
    @RequirePermission(CoPermissions.ACTUALS_READ)
    public Map<String, Object> hierarchyRollup(@PathVariable("number") String number, @RequestParam("company") String company, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        scope(company);
        return hierarchies.rollup(engine.get("co", "COHIER", number, CurrentUser.require()), company, date(from), date(to));
    }

    @GetMapping("/abc/cost-objects")
    @RequirePermission(CoPermissions.ACTUALS_READ)
    public Map<String, Object> abcCostObjects(@RequestParam("company") String company, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        scope(company);
        return abc.costObjects(company, date(from), date(to));
    }
}
