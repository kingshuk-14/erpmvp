package com.alphaxine.alphavyne.pp.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.DocRequests;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.pp.api.PpPermissions;
import com.alphaxine.alphavyne.pp.internal.service.AlertService;
import com.alphaxine.alphavyne.pp.internal.service.MrpService;
import com.alphaxine.alphavyne.pp.internal.service.OeeService;
import com.alphaxine.alphavyne.pp.internal.service.ReworkService;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/pp")
public class PpController {
    private final DocEngine engine;
    private final MrpService mrp;
    private final com.alphaxine.alphavyne.pp.internal.service.SchedulingService scheduling;

    private final ReworkService rework;
    private final AlertService alerts;
    private final OeeService oee;
    private final com.alphaxine.alphavyne.pp.internal.service.SalesOrderCheck soCheck;

    private final com.alphaxine.alphavyne.pp.internal.service.TerminalService terminal;
    private final com.alphaxine.alphavyne.pp.internal.service.ReplanService replan;

    public PpController(DocEngine engine, MrpService mrp, com.alphaxine.alphavyne.pp.internal.service.SchedulingService scheduling, ReworkService rework, AlertService alerts, OeeService oee, com.alphaxine.alphavyne.pp.internal.service.SalesOrderCheck soCheck,
            com.alphaxine.alphavyne.pp.internal.service.TerminalService terminal, com.alphaxine.alphavyne.pp.internal.service.ReplanService replan) {
        this.engine = engine; this.mrp = mrp; this.scheduling = scheduling; this.rework = rework; this.alerts = alerts; this.oee = oee; this.soCheck = soCheck; this.terminal = terminal; this.replan = replan;
    }

    /** What a keyboard-wedge scan typed: an order number, or order/operation as printed on the traveller (pp.terminal.enabled). */
    @GetMapping("/terminal/resolve")
    @RequirePermission(PpPermissions.PRODORDER_READ)
    public Map<String, Object> terminalResolve(@RequestParam("code") String code) {
        Principal me = CurrentUser.require();
        return terminal.resolve(code, pl -> me.canAccess(Principal.SCOPE_PLANT, pl));
    }

    /** Operations waiting or running at a plant or work centre, in working order (pp.terminal.enabled). */
    @GetMapping("/terminal/queue")
    @RequirePermission(PpPermissions.PRODORDER_READ)
    public List<Map<String, Object>> terminalQueue(@RequestParam("plant") String plant, @RequestParam(name = "workCentre", required = false) String workCentre) {
        plantAccess(plant);
        return terminal.queue(plant, workCentre);
    }

    /** Cost sheet of one order: planned against actual, value booked, work in progress, scrap cost estimate, consistency findings (read only). */
    @GetMapping("/orders/{number}/cost")
    @RequirePermission(PpPermissions.SUMMARY_READ)
    public Map<String, Object> orderCost(@PathVariable("number") String number) { return com.alphaxine.alphavyne.pp.internal.service.OrderCostSheet.of(engine.get("pp", PpDocTypes.PRODORDER, number, CurrentUser.require())); }

    /** Capacity levelling suggestions for overloaded work centre days (read only; nothing is moved). */
    @GetMapping("/capacity/levelling")
    @RequirePermission(PpPermissions.CAPACITY_READ)
    public Map<String, Object> levelling(@RequestParam("plant") String plant, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "days", required = false, defaultValue = "10") int days) {
        plantAccess(plant);
        return scheduling.levelling(plant, from == null || from.isBlank() ? java.time.LocalDate.now() : java.time.LocalDate.parse(from), Math.min(Math.max(days, 1), 60));
    }

    @GetMapping("/oee/trend")
    @RequirePermission(PpPermissions.CAPACITY_READ)
    public Map<String, Object> oeeTrend(@RequestParam("plant") String plant, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to, @RequestParam(name = "bucketDays", required = false, defaultValue = "7") int bucketDays) {
        plantAccess(plant);
        java.time.LocalDate t = to == null || to.isBlank() ? java.time.LocalDate.now() : java.time.LocalDate.parse(to);
        return oee.trend(plant, from == null || from.isBlank() ? t.minusDays(83) : java.time.LocalDate.parse(from), t, bucketDays);
    }

    public record ConvertAllRequest(String plant, Boolean onlyFirmed) {}

    /** Converts every firmed planned order of the plant (and, unless onlyFirmed, every open MRP proposal) into a production order. */
    @PostMapping("/planorders/convert-all")
    @RequirePermission(PpDocTypes.P_PLAN_CONVERT)
    @ResponseStatus(HttpStatus.CREATED)
    public List<Doc> convertAll(@RequestBody ConvertAllRequest r) {
        if (r == null || r.plant() == null || r.plant().isBlank()) throw new PlatformException.Invalid("Give the plant.");
        plantAccess(r.plant());
        return mrp.convertAll(r.plant(), r.onlyFirmed() == null || r.onlyFirmed(), CurrentUser.require());
    }

    public record DefectRequest(Long operation, Object qty, String reason, String disposition, String ncr) {}

    /** Reports a defect on an operation: rework (a scheduled rework order) or scrap (a replacement planned order). */
    @PostMapping("/orders/{number}/defects")
    @RequirePermission(PpDocTypes.P_PRD_DEFECT)
    public Map<String, Object> defect(@PathVariable("number") String number, @RequestBody DefectRequest r) {
        if (r == null || r.operation() == null || r.qty() == null) throw new PlatformException.Invalid("Give the operation, the defective quantity, the reason and the disposition.");
        Principal me = CurrentUser.require();
        Map<String, Object> out = rework.report(number, new ReworkService.Defect(r.operation(), com.alphaxine.alphavyne.platform.common.records.Qty.milli(r.qty()), r.reason(), r.disposition(), r.ncr()), me);
        Map<String, Object> rp = replan.afterDefect(number, me);
        if (rp.size() > 1 || Boolean.TRUE.equals(rp.get("replanned"))) { out = new java.util.LinkedHashMap<>(out); out.put("replan", rp); }   // flag off: the answer is unchanged
        return out;
    }

    @GetMapping("/orders/{number}/yield")
    @RequirePermission(PpPermissions.SUMMARY_READ)
    public Map<String, Object> yield(@PathVariable("number") String number) { return com.alphaxine.alphavyne.pp.internal.service.ProductionService.yield(engine.get("pp", PpDocTypes.PRODORDER, number, CurrentUser.require())); }

    @GetMapping("/rework/open")
    @RequirePermission(PpPermissions.SUMMARY_READ)
    public List<Map<String, Object>> openRework() { return rework.openRework(); }

    /** Rework cost kept apart from the normal order cost, per parent order and per defect reason (read-only). */
    @GetMapping("/rework/cost")
    @RequirePermission(PpPermissions.SUMMARY_READ)
    public Map<String, Object> reworkCost(@org.springframework.web.bind.annotation.RequestParam(name = "plant", required = false) String plant,
            @org.springframework.web.bind.annotation.RequestParam(name = "from", required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate from,
            @org.springframework.web.bind.annotation.RequestParam(name = "to", required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate to) {
        if (plant != null) plantAccess(plant);
        Principal me = CurrentUser.require();
        return rework.costReport(plant, from, to, pl -> me.canAccess(Principal.SCOPE_PLANT, pl));
    }

    private static void plantAccess(String plant) {
        if (!CurrentUser.require().canAccess(Principal.SCOPE_PLANT, plant)) throw new PlatformException.Forbidden("You have no access to plant " + plant + ".");
    }

    /** Evaluates the alert rules for the plant, opening alerts for new conditions and closing those that cleared. */
    @PostMapping("/alerts/scan")
    @RequirePermission(PpDocTypes.P_ALERT_SCAN)
    public Map<String, Object> scanAlerts(@RequestParam("plant") String plant) { plantAccess(plant); return alerts.scan(plant, CurrentUser.require().username()); }

    @GetMapping("/oee")
    @RequirePermission(PpPermissions.CAPACITY_READ)
    public Map<String, Object> oee(@RequestParam("plant") String plant, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        plantAccess(plant);
        java.time.LocalDate t = to == null || to.isBlank() ? java.time.LocalDate.now() : java.time.LocalDate.parse(to);
        return oee.dashboard(plant, from == null || from.isBlank() ? t.minusDays(29) : java.time.LocalDate.parse(from), t);
    }

    public record ScheduleRequest(String startDate) {}

    /** Forward-schedules the order against the capacity of its work centres. */
    @PostMapping("/orders/{number}/schedule")
    @RequirePermission(PpPermissions.SCHEDULE_RUN)
    public Doc schedule(@PathVariable("number") String number, @RequestBody ScheduleRequest r) {
        Doc o = engine.get("pp", PpDocTypes.PRODORDER, number, CurrentUser.require());
        return scheduling.scheduleOrder(o.number(), r == null || r.startDate() == null || r.startDate().isBlank() ? null : java.time.LocalDate.parse(r.startDate()), CurrentUser.require().username());
    }

    public record BackwardRequest(String finishBy) {}

    /** Backward-schedules the order from its finish date: the latest start dates that still meet it. */
    @PostMapping("/orders/{number}/schedule-backward")
    @RequirePermission(PpPermissions.SCHEDULE_RUN)
    public Doc scheduleBackward(@PathVariable("number") String number, @RequestBody BackwardRequest r) {
        Doc o = engine.get("pp", PpDocTypes.PRODORDER, number, CurrentUser.require());
        return scheduling.scheduleOrderBackward(o.number(), r == null || r.finishBy() == null || r.finishBy().isBlank() ? null : java.time.LocalDate.parse(r.finishBy()), CurrentUser.require().username());
    }

    @GetMapping("/capacity/resources")
    @RequirePermission(PpPermissions.CAPACITY_READ)
    public List<Map<String, Object>> resourceCapacity(@RequestParam("plant") String plant, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "days", required = false, defaultValue = "10") int days) {
        plantAccess(plant);
        return scheduling.resourceCapacity(plant, from == null || from.isBlank() ? java.time.LocalDate.now() : java.time.LocalDate.parse(from), Math.min(Math.max(days, 1), 60));
    }

    private static java.time.LocalDate dateOrNull(String s) { return s == null || s.isBlank() ? null : java.time.LocalDate.parse(s); }

    /** Orders of the plant sequenced by a dispatching rule and scheduled one after the other: lateness per order; nothing is stored. */
    @GetMapping("/sequence")
    @RequirePermission(PpPermissions.CAPACITY_READ)
    public Map<String, Object> sequence(@RequestParam("plant") String plant, @RequestParam(name = "rule", defaultValue = "EDD") String rule, @RequestParam(name = "from", required = false) String from) {
        plantAccess(plant);
        return scheduling.sequence(plant, rule, dateOrNull(from));
    }

    @GetMapping("/sequence/compare")
    @RequirePermission(PpPermissions.CAPACITY_READ)
    public Map<String, Object> compareRules(@RequestParam("plant") String plant, @RequestParam(name = "from", required = false) String from) {
        plantAccess(plant);
        return scheduling.compareRules(plant, dateOrNull(from));
    }

    public record ApplyRequest(String plant, String rule, String from) {}

    @PostMapping("/sequence/apply")
    @RequirePermission(PpPermissions.SCHEDULE_RUN)
    public Map<String, Object> applySequence(@RequestBody ApplyRequest r) {
        if (r == null || r.plant() == null || r.rule() == null) throw new PlatformException.Invalid("Give the plant and the rule.");
        plantAccess(r.plant());
        return scheduling.applySequence(r.plant(), r.rule(), dateOrNull(r.from()), CurrentUser.require().username());
    }

    @GetMapping("/capacity")
    @RequirePermission(PpPermissions.CAPACITY_READ)
    public List<Map<String, Object>> capacity(@RequestParam("plant") String plant, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "days", required = false, defaultValue = "10") int days) {
        if (!CurrentUser.require().canAccess(com.alphaxine.alphavyne.platform.security.Principal.SCOPE_PLANT, plant)) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Forbidden("You have no access to plant " + plant + ".");
        return scheduling.capacity(plant, from == null || from.isBlank() ? java.time.LocalDate.now() : java.time.LocalDate.parse(from), Math.min(Math.max(days, 1), 60));
    }

    @GetMapping("/docs/{kind}")
    @RequirePermission(PpPermissions.MODULE_ACCESS)
    public List<Doc> list(@PathVariable("kind") String kind, @RequestParam(name = "status", required = false) String status, @RequestParam(name = "q", required = false) String q) {
        return engine.list("pp", kind, RecordStore.Query.of(kind).status(status).text(q), CurrentUser.require());
    }

    @GetMapping("/docs/{kind}/{number}")
    @RequirePermission(PpPermissions.MODULE_ACCESS)
    public Doc get(@PathVariable("kind") String kind, @PathVariable("number") String number) { return engine.get("pp", kind, number, CurrentUser.require()); }

    @PostMapping("/docs/{kind}")
    @RequirePermission(PpPermissions.MODULE_ACCESS)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc create(@PathVariable("kind") String kind, @RequestBody DocRequests.Body body) {
        if (com.alphaxine.alphavyne.pp.api.PpDocTypes.PRODORDER.equals(kind)) soCheck.validate(body.header(), CurrentUser.require());
        return engine.create("pp", kind, body.header(), body.lines(), CurrentUser.require()); }

    @PutMapping("/docs/{kind}/{number}")
    @RequirePermission(PpPermissions.MODULE_ACCESS)
    public Doc update(@PathVariable("kind") String kind, @PathVariable("number") String number, @RequestBody DocRequests.Body body) {
        if (com.alphaxine.alphavyne.pp.api.PpDocTypes.PRODORDER.equals(kind)) soCheck.validate(body.header(), CurrentUser.require());
        return engine.update("pp", kind, number, body.header(), body.lines(), body.version(), CurrentUser.require());
    }

    @PostMapping("/docs/{kind}/{number}/actions/{action}")
    @RequirePermission(PpPermissions.MODULE_ACCESS)
    public Doc action(@PathVariable("kind") String kind, @PathVariable("number") String number, @PathVariable("action") String action, @RequestBody DocRequests.Action body) {
        return engine.transition("pp", kind, number, action, body.params(), CurrentUser.require());
    }

    public record RunRequest(String plant, String companyCode, String storageLocation, Integer horizonDays) {}

    public record MultiRunRequest(List<MrpService.PlantRun> plants, Integer horizonDays) {}

    @PostMapping("/mrp/run")
    @RequirePermission(PpDocTypes.P_MRP_RUN)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc run(@RequestBody RunRequest r) {
        Principal p = CurrentUser.require();
        if (r == null || r.plant() == null || r.companyCode() == null || r.storageLocation() == null) throw new PlatformException.Invalid("Give plant, company code and storage location.");
        if (!p.canAccess(Principal.SCOPE_COMPANY_CODE, r.companyCode())) throw new PlatformException.Forbidden("You have no access to company code " + r.companyCode() + ".");
        return mrp.run(r.plant(), r.companyCode(), r.storageLocation(), r.horizonDays(), p);
    }

    /** One MRP run per listed plant in one transaction (each plant is planned on its own). */
    @PostMapping("/mrp/run-plants")
    @RequirePermission(PpDocTypes.P_MRP_RUN)
    @ResponseStatus(HttpStatus.CREATED)
    public List<Doc> runPlants(@RequestBody MultiRunRequest r) {
        if (r == null) throw new PlatformException.Invalid("Give the plants to plan.");
        return mrp.runPlants(r.plants(), r.horizonDays(), CurrentUser.require());
    }

    @PostMapping("/mrp/{run}/requisition")
    @RequirePermission(PpDocTypes.P_MRP_RUN)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc requisition(@PathVariable("run") String run) { return mrp.requisition(run, CurrentUser.require()); }

    @PostMapping("/planorders/{number}/convert")
    @RequirePermission(PpDocTypes.P_PLAN_CONVERT)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc convert(@PathVariable("number") String number) { return mrp.convert(number, CurrentUser.require()); }

    @GetMapping("/summary")
    @RequirePermission(PpPermissions.SUMMARY_READ)
    public Map<String, Object> summary() { return mrp.summary(); }
}
