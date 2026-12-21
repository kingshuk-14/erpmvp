package com.alphaxine.alphavyne.ps.internal.web;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.DocRequests;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsPermissions;
import com.alphaxine.alphavyne.ps.internal.service.ProjectService;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/ps")
public class PsController {
    private final DocEngine engine;
    private final com.alphaxine.alphavyne.ps.internal.service.TemplateService templates;
    private final ProjectService projects;
    private final com.alphaxine.alphavyne.ps.internal.service.EvmService evm;
    private final com.alphaxine.alphavyne.ps.internal.service.StageGateService gates;
    private final com.alphaxine.alphavyne.ps.internal.service.PortfolioService portfolio;
    private final com.alphaxine.alphavyne.ps.internal.service.NetworkService networks;
    private final com.alphaxine.alphavyne.ps.internal.service.ResourceService resources;
    private final com.alphaxine.alphavyne.ps.internal.service.LabourCostService labour;
    private final com.alphaxine.alphavyne.ps.internal.service.WipService wip;
    private final com.alphaxine.alphavyne.ps.internal.service.LedgerReconciliationService ledgerRecon;

    public PsController(DocEngine engine, ProjectService projects, com.alphaxine.alphavyne.ps.internal.service.EvmService evm, com.alphaxine.alphavyne.ps.internal.service.StageGateService gates, com.alphaxine.alphavyne.ps.internal.service.PortfolioService portfolio,
            com.alphaxine.alphavyne.ps.internal.service.NetworkService networks, com.alphaxine.alphavyne.ps.internal.service.ResourceService resources, com.alphaxine.alphavyne.ps.internal.service.TemplateService templates, com.alphaxine.alphavyne.ps.internal.service.LabourCostService labour, com.alphaxine.alphavyne.ps.internal.service.WipService wip, com.alphaxine.alphavyne.ps.internal.service.LedgerReconciliationService ledgerRecon) {
        this.ledgerRecon = ledgerRecon; this.labour = labour; this.wip = wip; this.templates = templates; this.networks = networks; this.resources = resources; this.portfolio = portfolio; this.engine = engine; this.projects = projects; this.evm = evm; this.gates = gates; }

    @GetMapping("/docs/{kind}")
    @RequirePermission(PsPermissions.MODULE_ACCESS)
    public List<Doc> list(@PathVariable("kind") String kind, @RequestParam(name = "company", required = false) String company, @RequestParam(name = "status", required = false) String status, @RequestParam(name = "q", required = false) String q) {
        return engine.list("ps", kind, RecordStore.Query.of(kind).company(company).status(status).text(q), CurrentUser.require());
    }

    @GetMapping("/docs/{kind}/{number}")
    @RequirePermission(PsPermissions.MODULE_ACCESS)
    public Doc get(@PathVariable("kind") String kind, @PathVariable("number") String number) { return engine.get("ps", kind, number, CurrentUser.require()); }

    @PostMapping("/docs/{kind}")
    @RequirePermission(PsPermissions.MODULE_ACCESS)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc create(@PathVariable("kind") String kind, @RequestBody DocRequests.Body body) { return engine.create("ps", kind, body.header(), body.lines(), CurrentUser.require()); }

    @PutMapping("/docs/{kind}/{number}")
    @RequirePermission(PsPermissions.MODULE_ACCESS)
    public Doc update(@PathVariable("kind") String kind, @PathVariable("number") String number, @RequestBody DocRequests.Body body) {
        return engine.update("ps", kind, number, body.header(), body.lines(), body.version(), CurrentUser.require());
    }

    @PostMapping("/docs/{kind}/{number}/actions/{action}")
    @RequirePermission(PsPermissions.MODULE_ACCESS)
    public Doc action(@PathVariable("kind") String kind, @PathVariable("number") String number, @PathVariable("action") String action, @RequestBody DocRequests.Action body) {
        return engine.transition("ps", kind, number, action, body.params(), CurrentUser.require());
    }

    @GetMapping("/projects/{number}/budget")
    @RequirePermission(PsPermissions.BUDGET_READ)
    public Map<String, Object> budget(@PathVariable("number") String number) {
        engine.get("ps", "PROJECT", number, CurrentUser.require());   // the user's company scope applies to the project
        return projects.budgetVsActual(number);
    }

    @GetMapping("/projects/{number}/reconciliation")
    @RequirePermission(PsPermissions.BUDGET_READ)
    public Map<String, Object> reconciliation(@PathVariable("number") String number) {
        engine.get("ps", "PROJECT", number, CurrentUser.require());
        return projects.reconcile(number);
    }

    private static java.time.LocalDate day(Object s) {
        try { return s == null || String.valueOf(s).isBlank() ? null : java.time.LocalDate.parse(String.valueOf(s)); } catch (java.time.format.DateTimeParseException e) { throw new PlatformException.Invalid("Dates look like 2026-11-30."); }
    }

    /** Approved timesheet hours charged to the project, valued at grade cost rates (read only; WP-04). */
    @GetMapping("/projects/{number}/labour-cost")
    @RequirePermission(PsPermissions.LABOUR_READ)
    public Map<String, Object> labourCost(@PathVariable("number") String number, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        engine.get("ps", "PROJECT", number, CurrentUser.require());
        return labour.preview(number, day(from), day(to));
    }

    /** Books the bookable labour lines of the period as LABOUR project costs in Controlling (flag ps.labour_cost.enabled; never the general ledger). */
    @PostMapping("/projects/{number}/labour-cost/book")
    @RequirePermission(PsPermissions.LABOUR_BOOK)
    public Map<String, Object> bookLabourCost(@PathVariable("number") String number, @RequestBody Map<String, Object> body) {
        Principal by = CurrentUser.require();
        engine.get("ps", "PROJECT", number, by);
        return labour.book(number, day(body == null ? null : body.get("from")), day(body == null ? null : body.get("to")), by);
    }

    /** Activity level of the dashboard drill-down: network activities and cost bookings of a WBS element and its children (WP-14). Read only. */
    @GetMapping("/projects/{number}/wbs/{wbs}/activities")
    @RequirePermission(PsPermissions.BUDGET_READ)
    public Map<String, Object> wbsActivities(@PathVariable("number") String number, @PathVariable("wbs") String wbs) {
        engine.get("ps", "PROJECT", number, CurrentUser.require());
        return projects.wbsActivities(number, wbs);
    }

    /** Project actuals against the ledger, per project (WP-14). Read only: posts nothing. */
    @GetMapping("/projects/{number}/ledger-reconciliation")
    @RequirePermission(PsPermissions.LEDGER_RECON_READ)
    public Map<String, Object> ledgerReconciliation(@PathVariable("number") String number) {
        engine.get("ps", "PROJECT", number, CurrentUser.require());   // the caller's company scope applies; an unknown or foreign project is 404
        return ledgerRecon.report(number);
    }

    /** One row per project the caller may see: variance and the unposted-in-CO / unposted-in-FI split (WP-14). Read only. */
    @GetMapping("/ledger-reconciliation")
    @RequirePermission(PsPermissions.LEDGER_RECON_READ)
    public Map<String, Object> ledgerReconciliationPortfolio(@RequestParam(name = "company", required = false) String company) {
        return ledgerRecon.portfolio(engine.list("ps", "PROJECT", RecordStore.Query.of("PROJECT").company(company).limit(10000), CurrentUser.require()));
    }

    /** Unbilled revenue and WIP at a period end (WP-07). Read only; says so in the banner. */
    @GetMapping("/wip")
    @RequirePermission(PsPermissions.WIP_READ)
    public Map<String, Object> wipReport(@RequestParam("company") String company, @RequestParam("from") String from, @RequestParam("to") String to, @RequestParam(name = "project", required = false) String project) {
        return wip.report(company, day(from), day(to), project, CurrentUser.require());
    }

    /** The journal template of the report as a CSV (Dr unbilled revenue, Cr project revenue, total, blank sign-off). Nothing is posted. */
    @GetMapping("/wip/journal")
    @RequirePermission(PsPermissions.WIP_READ)
    public Map<String, Object> wipJournal(@RequestParam("company") String company, @RequestParam("from") String from, @RequestParam("to") String to, @RequestParam(name = "project", required = false) String project,
            @RequestParam(name = "currency", required = false) String currency, @RequestParam(name = "unbilledKey", required = false) String unbilledKey, @RequestParam(name = "revenueKey", required = false) String revenueKey) {
        return wip.journal(company, day(from), day(to), project, currency, unbilledKey, revenueKey, CurrentUser.require());
    }

    @GetMapping("/cost-centres")
    @RequirePermission(PsPermissions.BUDGET_READ)
    public Map<String, Object> costCentreView(@RequestParam("company") String company) {
        Principal p = CurrentUser.require();
        if (!p.canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + ".");
        return projects.costCentreView(company);
    }

    @GetMapping("/projects/{number}/evm")
    @RequirePermission(com.alphaxine.alphavyne.ps.api.PsDocTypes.P_EVM_READ)
    public Map<String, Object> evm(@PathVariable("number") String number, @RequestParam(name = "asOf", required = false) String asOf) {
        engine.get("ps", "PROJECT", number, CurrentUser.require());
        try { return evm.report(number, asOf == null || asOf.isBlank() ? null : java.time.LocalDate.parse(asOf)); }
        catch (java.time.format.DateTimeParseException e) { throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Dates look like 2026-11-30."); }
    }

    @GetMapping("/projects/{number}/gates")
    @RequirePermission("ps.gatereview.read")
    public Map<String, Object> gates(@PathVariable("number") String number) {
        engine.get("ps", "PROJECT", number, CurrentUser.require());
        return gates.status(number);
    }

    @GetMapping("/portfolio")
    @RequirePermission(com.alphaxine.alphavyne.ps.api.PsDocTypes.P_PORTFOLIO_READ)
    public Map<String, Object> portfolio(@RequestParam(name = "company", required = false) String company, @RequestParam(name = "status", required = false) String status, @RequestParam(name = "site", required = false) String site,
            @RequestParam(name = "manager", required = false) String manager, @RequestParam(name = "groupBy", required = false) String groupBy, @RequestParam(name = "asOf", required = false) String asOf) {
        List<Doc> projects = engine.list("ps", "PROJECT", RecordStore.Query.of("PROJECT").company(company).status(status).limit(10000), CurrentUser.require());   // the caller's company scope applies
        try { return portfolio.rollup(projects, site, manager, groupBy, asOf == null || asOf.isBlank() ? null : java.time.LocalDate.parse(asOf)); }
        catch (java.time.format.DateTimeParseException e) { throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Dates look like 2026-11-30."); }
    }

    private static java.time.LocalDate day(String s) {
        try { return s == null || s.isBlank() ? null : java.time.LocalDate.parse(s); }
        catch (java.time.format.DateTimeParseException e) { throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Dates look like 2026-11-30."); }
    }

    @GetMapping("/networks/{number}/schedule")
    @RequirePermission(PsDocTypes.P_NET_ANALYSE)
    public Map<String, Object> schedule(@PathVariable("number") String number) {
        engine.get("ps", "PSNETWORK", number, CurrentUser.require());
        return networks.schedule(number);
    }

    @GetMapping("/networks/{number}/risk")
    @RequirePermission(PsDocTypes.P_NET_ANALYSE)
    public Map<String, Object> risk(@PathVariable("number") String number, @RequestParam(name = "iterations", required = false) Integer iterations, @RequestParam(name = "seed", required = false) Long seed, @RequestParam(name = "target", required = false) String target) {
        engine.get("ps", "PSNETWORK", number, CurrentUser.require());
        return networks.risk(number, iterations, seed, target);
    }

    @GetMapping("/networks/{number}/export")
    @RequirePermission(PsDocTypes.P_NET_EXCHANGE)
    public Map<String, Object> export(@PathVariable("number") String number, @RequestParam(name = "format") String format) {
        engine.get("ps", "PSNETWORK", number, CurrentUser.require());
        return networks.exportFile(number, format);
    }

    /** Reads a schedule file; with create=true it also creates the network (needing the permission to create one). */
    @PostMapping("/projects/{number}/network/import")
    @RequirePermission(PsDocTypes.P_NET_EXCHANGE)
    @SuppressWarnings("unchecked")
    public Map<String, Object> importNetwork(@PathVariable("number") String number, @RequestBody Map<String, Object> body) {
        Doc project = engine.get("ps", "PROJECT", number, CurrentUser.require());
        Map<String, Object> parsed = networks.importFile(project, String.valueOf(body.get("format")), body.get("content") == null ? null : String.valueOf(body.get("content")));
        if (Boolean.TRUE.equals(body.get("create"))) {
            Doc d = engine.create("ps", "PSNETWORK", (Map<String, Object>) parsed.get("header"), (List<Map<String, Object>>) parsed.get("lines"), CurrentUser.require());
            parsed.put("network", d.number());
        }
        return parsed;
    }

    private List<com.alphaxine.alphavyne.ps.internal.service.NetworkService.Model> activeNetworks(boolean levelled, List<String> only) {
        List<com.alphaxine.alphavyne.ps.internal.service.NetworkService.Model> out = new java.util.ArrayList<>();
        for (Doc n : engine.list("ps", "PSNETWORK", RecordStore.Query.of("PSNETWORK").status("ACTIVE").limit(10000), CurrentUser.require())) if (only == null || only.isEmpty() || only.contains(n.number())) out.add(networks.load(n, levelled));
        return out;
    }

    @GetMapping("/resources/loading")
    @RequirePermission(PsDocTypes.P_NET_ANALYSE)
    public Map<String, Object> loading(@RequestParam(name = "resource", required = false) String resource, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        return resources.loading(activeNetworks(true, null), resource, day(from), day(to));
    }

    /** Levels the active networks the caller may read; apply=true writes the levelled starts onto the networks (needs the network update permission as well). */
    @PostMapping("/resources/levelling")
    @RequirePermission(PsDocTypes.P_NET_LEVEL)
    @SuppressWarnings("unchecked")
    public Map<String, Object> level(@RequestBody Map<String, Object> body) {
        List<String> only = body.get("networks") instanceof List<?> l ? l.stream().map(String::valueOf).toList() : null;
        Map<String, Object> plan = resources.level(activeNetworks(false, only), body.get("resource") == null ? null : String.valueOf(body.get("resource")));
        if (Boolean.TRUE.equals(body.get("apply"))) {
            List<String> applied = new java.util.ArrayList<>();
            for (Map<String, Object> n : (List<Map<String, Object>>) plan.get("networks")) {
                Doc d = engine.get("ps", "PSNETWORK", (String) n.get("network"), CurrentUser.require());
                Map<String, Object> header = new java.util.LinkedHashMap<>(d.data());
                header.remove("lines");
                List<Map<String, Object>> lines = resources.appliedLines(plan, d.number(), com.alphaxine.alphavyne.platform.common.records.Data.lines(d.data()));
                if (!lines.equals(com.alphaxine.alphavyne.platform.common.records.Data.lines(d.data()))) { engine.update("ps", "PSNETWORK", d.number(), header, lines, d.version(), CurrentUser.require()); applied.add(d.number()); }
            }
            plan.put("applied", applied);
        }
        return plan;
    }

    @PostMapping("/templates/{number}/instantiate")
    @RequirePermission(PsDocTypes.P_TEMPLATE_USE)
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> instantiate(@PathVariable("number") String number, @RequestBody com.alphaxine.alphavyne.ps.internal.service.TemplateService.Request body) { return templates.instantiate(number, body, CurrentUser.require()); }
}
