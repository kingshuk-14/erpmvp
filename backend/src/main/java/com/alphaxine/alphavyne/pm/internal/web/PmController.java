package com.alphaxine.alphavyne.pm.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.DocRequests;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.pm.api.PmPermissions;
import com.alphaxine.alphavyne.pm.internal.service.ComplianceService;
import com.alphaxine.alphavyne.pm.internal.service.InstrumentRegisterService;
import com.alphaxine.alphavyne.pm.internal.service.MaintenanceService;
import com.alphaxine.alphavyne.pm.internal.service.ReliabilityService;
import com.alphaxine.alphavyne.pm.internal.service.PmFlows;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/pm")
public class PmController {
    private final DocEngine engine;
    private final PmFlows flows;
    private final MaintenanceService service;
    private final InstrumentRegisterService instruments;
    private final ComplianceService compliance;
    private final ReliabilityService reliability;
    private final com.alphaxine.alphavyne.pm.internal.service.PredictiveService predictive;
    private final com.alphaxine.alphavyne.pm.internal.service.SparesService spares;
    private final com.alphaxine.alphavyne.pm.internal.service.DigitalTwinService twins;
    private final com.alphaxine.alphavyne.pm.internal.service.FunctionalLocationService locations;
    private final com.alphaxine.alphavyne.pm.internal.service.SensorRollupService rollup;

    public PmController(DocEngine engine, PmFlows flows, MaintenanceService service, InstrumentRegisterService instruments, ComplianceService compliance, ReliabilityService reliability, com.alphaxine.alphavyne.pm.internal.service.PredictiveService predictive, com.alphaxine.alphavyne.pm.internal.service.SparesService spares, com.alphaxine.alphavyne.pm.internal.service.DigitalTwinService twins,
            com.alphaxine.alphavyne.pm.internal.service.FunctionalLocationService locations, com.alphaxine.alphavyne.pm.internal.service.SensorRollupService rollup) {
        this.locations = locations; this.rollup = rollup; this.predictive = predictive; this.spares = spares; this.twins = twins; this.engine = engine; this.flows = flows; this.service = service; this.instruments = instruments; this.compliance = compliance; this.reliability = reliability;
    }

    private static LocalDate date(String s) {
        try { return s == null || s.isBlank() ? null : LocalDate.parse(s); } catch (DateTimeParseException e) { throw new PlatformException.Invalid("Dates look like 2026-11-30."); }
    }

    @GetMapping("/docs/{kind}")
    @RequirePermission(PmPermissions.MODULE_ACCESS)
    public List<Doc> list(@PathVariable("kind") String kind, @RequestParam(name = "company", required = false) String company, @RequestParam(name = "status", required = false) String status, @RequestParam(name = "q", required = false) String q) {
        return engine.list("pm", kind, RecordStore.Query.of(kind).company(company).status(status).text(q), CurrentUser.require());
    }

    @GetMapping("/docs/{kind}/{number}")
    @RequirePermission(PmPermissions.MODULE_ACCESS)
    public Doc get(@PathVariable("kind") String kind, @PathVariable("number") String number) { return engine.get("pm", kind, number, CurrentUser.require()); }

    @PostMapping("/docs/{kind}")
    @RequirePermission(PmPermissions.MODULE_ACCESS)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc create(@PathVariable("kind") String kind, @RequestBody DocRequests.Body body) { return engine.create("pm", kind, body.header(), body.lines(), CurrentUser.require()); }

    @PutMapping("/docs/{kind}/{number}")
    @RequirePermission(PmPermissions.MODULE_ACCESS)
    public Doc update(@PathVariable("kind") String kind, @PathVariable("number") String number, @RequestBody DocRequests.Body body) {
        return engine.update("pm", kind, number, body.header(), body.lines(), body.version(), CurrentUser.require());
    }

    @PostMapping("/docs/{kind}/{number}/actions/{action}")
    @RequirePermission(PmPermissions.MODULE_ACCESS)
    public Doc action(@PathVariable("kind") String kind, @PathVariable("number") String number, @PathVariable("action") String action, @RequestBody DocRequests.Action body) {
        return engine.transition("pm", kind, number, action, body.params(), CurrentUser.require());
    }

    public record DueRequest(String asOf, Integer horizonDays) {}

    @PostMapping("/flows/generate-due")
    @RequirePermission(PmDocTypes.P_FLOW)
    public List<String> generateDue(@RequestBody DueRequest r) {
        try { return flows.generateDue(r == null || r.asOf() == null || r.asOf().isBlank() ? LocalDate.now() : LocalDate.parse(r.asOf()), r == null ? null : r.horizonDays(), CurrentUser.require()); }
        catch (DateTimeParseException e) { throw new PlatformException.Invalid("Dates look like 2026-11-30."); }
    }

    public record OrderRequest(String storageLocation) {}

    @PostMapping("/flows/order-from-notification/{number}")
    @RequirePermission(PmDocTypes.P_FLOW)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc orderFromNotification(@PathVariable("number") String number, @RequestBody OrderRequest r) { return flows.orderFromNotification(number, r == null ? null : r.storageLocation(), CurrentUser.require()); }

    @GetMapping("/costs")
    @RequirePermission(PmPermissions.COSTS_READ)
    public Map<String, Object> costs(@RequestParam("company") String company) {
        Principal p = CurrentUser.require();
        if (!p.canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + ".");
        return service.costs(company);
    }

    @GetMapping("/calibration/schedule")
    @RequirePermission(PmDocTypes.P_CAL_READ)
    public List<com.alphaxine.alphavyne.qm.api.InstrumentRegister.Instrument> calibrationSchedule() { return instruments.instruments(); }

    @PostMapping("/flows/generate-calibration")
    @RequirePermission(PmDocTypes.P_FLOW)
    public List<String> generateCalibration(@RequestBody DueRequest r) { return flows.calibrationOrders(r == null ? LocalDate.now() : java.util.Optional.ofNullable(date(r.asOf())).orElse(LocalDate.now()), CurrentUser.require()); }

    @GetMapping("/compliance")
    @RequirePermission(PmDocTypes.P_COMPLIANCE_READ)
    public Map<String, Object> compliance(@RequestParam(name = "asOf", required = false) String asOf, @RequestParam(name = "jurisdiction", required = false) String jurisdiction, @RequestParam(name = "state", required = false) String state) {
        return compliance.report(date(asOf), jurisdiction, state);
    }

    @GetMapping("/reliability")
    @RequirePermission(PmDocTypes.P_RELIABILITY_READ)
    public Map<String, Object> reliability(@RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to, @RequestParam(name = "category", required = false) String category) {
        return reliability.report(date(from), date(to), category);
    }

    public record ReadingsRequest(List<com.alphaxine.alphavyne.pm.internal.service.PredictiveService.Reading> readings) {}

    @PostMapping("/sensors/readings")
    @RequirePermission(PmDocTypes.P_SENSOR_INGEST)
    public Map<String, Object> ingest(@RequestBody ReadingsRequest r) {
        Principal by = CurrentUser.require();
        Map<String, Object> out = new java.util.LinkedHashMap<>(predictive.ingest(r == null ? null : r.readings(), by.username()));
        @SuppressWarnings("unchecked") List<String> raised = (List<String>) out.get("notifications");
        if (raised != null && !raised.isEmpty()) out.put("autoOrders", flows.ordersFromAlerts(raised, by));
        return out;
    }

    @GetMapping("/sensors/history")
    @RequirePermission(PmDocTypes.P_PREDICTIVE_READ)
    public List<Map<String, Object>> sensorHistory(@RequestParam("equipment") String equipment, @RequestParam("measure") String measure, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        return rollup.history(equipment, measure, date(from), date(to));
    }

    @PostMapping("/sensors/rollup")
    @RequirePermission(PmDocTypes.P_SENSOR_ROLLUP)
    public Map<String, Object> sensorRollup() { return rollup.rollup(CurrentUser.require().username()); }

    @GetMapping("/locations/tree")
    @RequirePermission(PmDocTypes.P_SCHEDULE_READ)
    public Map<String, Object> locationTree(@RequestParam(name = "plant", required = false) String plant) { return locations.tree(plant); }

    @GetMapping("/schedule/preview")
    @RequirePermission(PmDocTypes.P_SCHEDULE_READ)
    public Map<String, Object> schedulePreview(@RequestParam(name = "asOf", required = false) String asOf, @RequestParam(name = "horizonDays", required = false) Integer horizonDays) {
        LocalDate d = java.util.Optional.ofNullable(date(asOf)).orElse(LocalDate.now());
        long h = horizonDays != null ? Math.max(0, horizonDays) : Math.max(30, service.planning().horizonDays());
        return Map.of("asOf", d.toString(), "horizonDays", h, "calls", service.planning().preview(d, h));
    }

    public record TemplateRequest(Map<String, Object> header) {}

    @PostMapping("/equipment/from-template/{template}")
    @RequirePermission(PmDocTypes.P_FROM_TEMPLATE)
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> fromTemplate(@PathVariable("template") String template, @RequestBody TemplateRequest r) { return flows.equipmentFromTemplate(template, r == null || r.header() == null ? Map.of() : r.header(), CurrentUser.require()); }

    @PostMapping("/spares/auto-requisition")
    @RequirePermission(PmDocTypes.P_SPARES_REORDER)
    public Map<String, String> sparesAuto() { return spares.autoRequisitions(CurrentUser.require()); }

    @GetMapping("/predictive")
    @RequirePermission(PmDocTypes.P_PREDICTIVE_READ)
    public Map<String, Object> predictiveStatus(@RequestParam(name = "equipment", required = false) String equipment) { return predictive.status(equipment); }

    @GetMapping("/spares/forecast")
    @RequirePermission(PmDocTypes.P_SPARES_READ)
    public Map<String, Object> sparesForecast(@RequestParam("plant") String plant, @RequestParam(name = "horizonDays", required = false) Integer horizonDays) { return spares.forecast(plant, horizonDays, CurrentUser.require()); }

    public record SparesRequest(String plant, String companyCode, Integer horizonDays) {}

    @PostMapping("/spares/requisition")
    @RequirePermission(PmDocTypes.P_FLOW)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc sparesRequisition(@RequestBody SparesRequest r) { return spares.requisition(r.plant(), r.companyCode(), r.horizonDays(), CurrentUser.require()); }

    @GetMapping("/twin/scope")
    @RequirePermission(PmDocTypes.P_SPARES_READ)
    public Map<String, Object> twinScope() { return twins.scope(); }

    @GetMapping("/twin/{equipment}")
    @RequirePermission(PmDocTypes.P_PREDICTIVE_READ)
    public com.alphaxine.alphavyne.pm.api.DigitalTwinProvider.TwinState twinState(@PathVariable("equipment") String equipment) { return twins.state(equipment); }
}
